package net.pocket.fmhy;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import com.github.junrar.Archive;
import com.github.junrar.rarfile.FileHeader;
import java.io.*;
import java.nio.charset.Charset;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** A page-based document (PDF, comic archive or single picture) handed out one page image at a time. */
abstract class Pages implements Closeable {
    abstract int count();
    abstract byte[] page(int i, int width) throws IOException;
    String mime(int i) { return "image/jpeg"; }
    @Override public abstract void close();

    static final Set<String> IMG = new HashSet<>(Arrays.asList("jpg", "jpeg", "png", "gif", "webp", "bmp", "avif", "heic", "heif"));

    static boolean isImage(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        int d = n.lastIndexOf('.');
        if (d < 0 || n.contains("__macosx/") || n.substring(n.lastIndexOf('/') + 1).startsWith(".")) return false;
        return IMG.contains(n.substring(d + 1));
    }

    static String imageMime(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".gif")) return "image/gif";
        if (n.endsWith(".webp")) return "image/webp";
        if (n.endsWith(".bmp")) return "image/bmp";
        if (n.endsWith(".avif")) return "image/avif";
        return "image/jpeg";
    }

    /** Sorts "page2" before "page10". */
    static final Comparator<String> NATURAL = (a, b) -> {
        int i = 0, j = 0, la = a.length(), lb = b.length();
        while (i < la && j < lb) {
            char ca = a.charAt(i), cb = b.charAt(j);
            if (Character.isDigit(ca) && Character.isDigit(cb)) {
                int si = i, sj = j;
                while (i < la && Character.isDigit(a.charAt(i))) i++;
                while (j < lb && Character.isDigit(b.charAt(j))) j++;
                String na = a.substring(si, i).replaceFirst("^0+(?=.)", ""), nb = b.substring(sj, j).replaceFirst("^0+(?=.)", "");
                if (na.length() != nb.length()) return na.length() - nb.length();
                int c = na.compareTo(nb);
                if (c != 0) return c;
            } else {
                int c = Character.toLowerCase(ca) - Character.toLowerCase(cb);
                if (c != 0) return c;
                i++; j++;
            }
        }
        return (la - i) - (lb - j);
    };

    static String magic(File f) {
        try (InputStream in = new FileInputStream(f)) {
            byte[] b = new byte[8];
            int n = in.read(b);
            if (n >= 4 && b[0] == 'P' && b[1] == 'K') return "zip";
            if (n >= 4 && b[0] == 'R' && b[1] == 'a' && b[2] == 'r' && b[3] == '!') return "rar";
            if (n >= 2 && b[0] == '7' && b[1] == 'z') return "7z";
            if (n >= 4 && b[0] == '%' && b[1] == 'P' && b[2] == 'D' && b[3] == 'F') return "pdf";
        } catch (IOException ignored) { }
        return "";
    }

    /** Opens any supported page document, choosing by file contents rather than the name. */
    static Pages open(File f) throws IOException {
        String m = magic(f);
        if (m.equals("pdf")) return new Pdf(f);
        if (m.equals("zip")) return new Zip(f);
        if (m.equals("rar")) return new Rar(f);
        if (m.equals("7z")) throw new IOException("7z comic archives aren't supported yet");
        if (isImage(f.getName())) return new Single(f);
        throw new IOException("Unknown document type");
    }

    static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) != -1) bo.write(buf, 0, n);
        return bo.toByteArray();
    }

    static final class Pdf extends Pages {
        final ParcelFileDescriptor fd;
        final PdfRenderer r;
        Pdf(File f) throws IOException {
            fd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
            r = new PdfRenderer(fd);
        }
        int count() { return r.getPageCount(); }
        synchronized byte[] page(int i, int width) throws IOException {
            PdfRenderer.Page p = r.openPage(i);
            try {
                int w = Math.max(200, width), h = Math.max(1, Math.round(w * (float) p.getHeight() / p.getWidth()));
                if ((long) w * h > 12_000_000L) { float s = (float) Math.sqrt(12_000_000.0 / ((long) w * h)); w = (int) (w * s); h = (int) (h * s); }
                Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                b.eraseColor(Color.WHITE);
                p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                b.compress(Bitmap.CompressFormat.JPEG, 88, bo);
                b.recycle();
                return bo.toByteArray();
            } finally { p.close(); }
        }
        public void close() { try { r.close(); fd.close(); } catch (Exception ignored) { } }
    }

    static final class Zip extends Pages {
        final ZipFile z;
        final ArrayList<String> names = new ArrayList<>();
        Zip(File f) throws IOException {
            ZipFile zf;
            try { zf = new ZipFile(f); Collections.list(zf.entries()); }
            catch (Exception e) { zf = new ZipFile(f, Charset.forName("ISO-8859-1")); }
            z = zf;
            for (ZipEntry e : Collections.list(z.entries())) if (!e.isDirectory() && isImage(e.getName())) names.add(e.getName());
            Collections.sort(names, NATURAL);
            if (names.isEmpty()) { z.close(); throw new IOException("No pictures inside this archive"); }
        }
        int count() { return names.size(); }
        String mime(int i) { return imageMime(names.get(i)); }
        byte[] page(int i, int width) throws IOException { try (InputStream in = z.getInputStream(z.getEntry(names.get(i)))) { return readAll(in); } }
        public void close() { try { z.close(); } catch (Exception ignored) { } }
    }

    static final class Rar extends Pages {
        final Archive a;
        final ArrayList<FileHeader> heads = new ArrayList<>();
        Rar(File f) throws IOException {
            try { a = new Archive(f); }
            catch (Exception e) { throw new IOException("This RAR archive can't be read (RAR5 isn't supported)"); }
            for (FileHeader h : a.getFileHeaders()) if (!h.isDirectory() && isImage(h.getFileName())) heads.add(h);
            Collections.sort(heads, (x, y) -> NATURAL.compare(x.getFileName(), y.getFileName()));
            if (heads.isEmpty()) { close(); throw new IOException("No pictures inside this archive"); }
        }
        int count() { return heads.size(); }
        String mime(int i) { return imageMime(heads.get(i).getFileName()); }
        synchronized byte[] page(int i, int width) throws IOException {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            try { a.extractFile(heads.get(i), bo); } catch (Exception e) { throw new IOException("Could not unpack page"); }
            return bo.toByteArray();
        }
        public void close() { try { a.close(); } catch (Exception ignored) { } }
    }

    static final class Single extends Pages {
        final File f;
        Single(File f) { this.f = f; }
        int count() { return 1; }
        String mime(int i) { return imageMime(f.getName()); }
        byte[] page(int i, int width) throws IOException { try (InputStream in = new FileInputStream(f)) { return readAll(in); } }
        public void close() { }
    }
}
