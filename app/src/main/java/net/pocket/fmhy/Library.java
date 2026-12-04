package net.pocket.fmhy;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.webkit.CookieManager;
import android.webkit.MimeTypeMap;
import android.webkit.URLUtil;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import java.io.*;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Files downloaded through the app, stored as Library/<category>/<file>, plus opening, thumbnails and download tracking. */
final class Library {
    static final int OTHER = 0, PDF = 1, COMIC = 2, EPUB = 3, IMAGE = 4, TEXT = 5, VIDEO = 6, AUDIO = 7, SWF = 8, ARCHIVE = 9;
    static final Set<String> VIDEO_EXT = new HashSet<>(Arrays.asList("mp4", "m4v", "mkv", "webm", "mov", "avi", "3gp", "ts", "flv", "mpg", "mpeg", "wmv", "ogv"));
    static final Set<String> AUDIO_EXT = new HashSet<>(Arrays.asList("mp3", "m4a", "aac", "flac", "ogg", "oga", "opus", "wav", "wma", "m4b"));
    static final Set<String> TEXT_EXT = new HashSet<>(Arrays.asList("txt", "md", "html", "htm", "xhtml", "log", "nfo", "srt"));
    /** Links with these endings are treated as downloads even when the site doesn't say so. */
    static final Set<String> GRAB_EXT = new HashSet<>(Arrays.asList("pdf", "epub", "cbz", "cbr", "cb7", "zip", "rar", "7z", "mobi", "azw3", "djvu",
        "mp4", "m4v", "mkv", "webm", "mov", "avi", "mp3", "m4a", "flac", "ogg", "opus", "wav", "m4b", "apk", "swf", "iso", "torrent"));

    static File root(Context c) {
        File d = c.getExternalFilesDir("Library");
        if (d == null) d = new File(c.getFilesDir(), "Library");
        d.mkdirs();
        return d;
    }

    static String folder(String cat) {
        if (cat == null || cat.trim().isEmpty()) return "Other";
        return cat.replace(" / ", " & ").replaceAll("[\\\\/:*?\"<>|]", "-").trim();
    }

    static File catDir(Context c, String cat) { File d = new File(root(c), folder(cat)); d.mkdirs(); return d; }

    static String ext(String name) {
        int d = name.lastIndexOf('.');
        return d < 0 ? "" : name.substring(d + 1).toLowerCase(Locale.ROOT);
    }

    static String base(String name) { int d = name.lastIndexOf('.'); return d <= 0 ? name : name.substring(0, d); }

    static int kind(File f) {
        String e = ext(f.getName());
        if (e.equals("pdf")) return PDF;
        if (e.equals("epub")) return EPUB;
        if (e.equals("cbz") || e.equals("cbr")) return COMIC;
        if (Pages.IMG.contains(e)) return IMAGE;
        if (VIDEO_EXT.contains(e)) return VIDEO;
        if (AUDIO_EXT.contains(e)) return AUDIO;
        if (TEXT_EXT.contains(e)) return TEXT;
        if (e.equals("swf")) return SWF;
        if (e.equals("zip") || e.equals("rar")) return ARCHIVE;
        return OTHER;
    }

    static String label(File f) {
        switch (kind(f)) {
            case PDF: return "PDF";
            case EPUB: return "Book";
            case COMIC: return "Comic";
            case IMAGE: return "Picture";
            case VIDEO: return "Video";
            case AUDIO: return "Audio";
            case TEXT: return "Text";
            case SWF: return "Flash";
            default: return ext(f.getName()).toUpperCase(Locale.ROOT);
        }
    }

    static String size(long b) {
        if (b < 1024) return b + " B";
        if (b < 1024 * 1024) return (b / 1024) + " KB";
        if (b < 1024L * 1024 * 1024) return String.format(Locale.ROOT, "%.1f MB", b / 1048576.0);
        return String.format(Locale.ROOT, "%.2f GB", b / 1073741824.0);
    }

    static boolean hidden(File f) { String n = f.getName(); return n.startsWith(".") || n.endsWith(".part") || n.endsWith(".pending") || n.contains(".pending-"); }

    /** Category folders that hold at least one file. */
    static ArrayList<String> folders(Context c) {
        ArrayList<String> out = new ArrayList<>();
        File[] ds = root(c).listFiles(File::isDirectory);
        if (ds != null) for (File d : ds) { File[] fs = d.listFiles(f -> f.isFile() && !hidden(f)); if (fs != null && fs.length > 0) out.add(d.getName()); }
        Collections.sort(out, String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    static ArrayList<File> files(Context c, String folder) {
        ArrayList<File> out = new ArrayList<>();
        File[] ds = root(c).listFiles(File::isDirectory);
        if (ds != null) for (File d : ds) {
            if (folder != null && !d.getName().equals(folder)) continue;
            File[] fs = d.listFiles(f -> f.isFile() && !hidden(f));
            if (fs != null) out.addAll(Arrays.asList(fs));
        }
        Collections.sort(out, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        return out;
    }

    static File unique(File dir, String name) {
        File f = new File(dir, name);
        String b = base(name), e = ext(name);
        for (int i = 1; f.exists(); i++) f = new File(dir, b + " (" + i + ")" + (e.isEmpty() ? "" : "." + e));
        return f;
    }

    static String clean(String name) {
        name = name.replaceAll("[\\\\/:*?\"<>|\\x00-\\x1f]", "_").trim();
        if (name.isEmpty()) name = "download";
        return name.length() > 120 ? name.substring(0, 100) + (ext(name).isEmpty() ? "" : "." + ext(name)) : name;
    }

    // ------------------------------------------------------------------ downloading

    static String[] categories() {
        String[] out = new String[Directory.PAGES.length + 1];
        for (int i = 0; i < Directory.PAGES.length; i++) out[i] = Directory.PAGES[i][1];
        out[out.length - 1] = "Other";
        return out;
    }

    static String guessName(String url, String cd, String mime) {
        String n = URLUtil.guessFileName(url, cd, mime);
        if (n.endsWith(".bin") || ext(n).isEmpty()) {
            String e = mime == null ? null : MimeTypeMap.getSingleton().getExtensionFromMimeType(mime);
            if (e != null) n = base(n) + "." + e;
        }
        return clean(n);
    }

    static boolean grabbable(String url) {
        try {
            String p = Uri.parse(url).getPath();
            return p != null && GRAB_EXT.contains(ext(p));
        } catch (Exception e) { return false; }
    }

    interface Saver { void save(String name, String cat); }

    /** Asks where a download should go: shows the name and size, defaulting to the category the link came from. */
    static void prompt(Activity a, String name, long len, String cat, Saver s) {
        final String[] chosen = {cat == null || cat.isEmpty() ? "Other" : cat};
        final EditText e = new EditText(a);
        e.setSingleLine(true);
        e.setText(name);
        FrameLayout box = new FrameLayout(a);
        int p = (int) (20 * a.getResources().getDisplayMetrics().density);
        box.setPadding(p, p / 2, p, 0);
        box.addView(e);
        final AlertDialog[] d = new AlertDialog[1];
        Runnable show = new Runnable() {
            @Override public void run() {
                d[0] = new AlertDialog.Builder(a).setTitle("Download to Library")
                    .setMessage((len > 0 ? size(len) + " · " : "") + "Folder: " + folder(chosen[0]))
                    .setView(box)
                    .setPositiveButton("Download", (x, w) -> s.save(clean(e.getText().toString()), chosen[0]))
                    .setNeutralButton("Change folder", (x, w) -> {
                        String[] cs = categories();
                        new AlertDialog.Builder(a).setTitle("Save into").setItems(cs, (y, k) -> {
                            chosen[0] = cs[k];
                            if (box.getParent() != null) ((android.view.ViewGroup) box.getParent()).removeView(box);
                            this.run();
                        }).show();
                    })
                    .setNegativeButton("Cancel", null).show();
            }
        };
        show.run();
    }

    static SharedPreferences dlPrefs(Context c) { return c.getSharedPreferences("downloads", 0); }

    /** Hands an http(s) download to Android's download manager, saving into the app's Library folder. */
    static void enqueue(Activity a, String url, String ua, String referer, String mime, String name, String cat) {
        try {
            File dir = catDir(a, cat);
            File target = unique(dir, name);
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
            String ck = CookieManager.getInstance().getCookie(url);
            if (ck != null && !ck.isEmpty()) r.addRequestHeader("Cookie", ck);
            if (ua != null && !ua.isEmpty()) r.addRequestHeader("User-Agent", ua);
            if (referer != null && referer.startsWith("http")) r.addRequestHeader("Referer", referer);
            if (mime != null && !mime.isEmpty()) r.setMimeType(mime);
            r.setTitle(target.getName());
            r.setDescription("FMHY Pocket · " + folder(cat));
            r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            r.setDestinationInExternalFilesDir(a, "Library", folder(cat) + "/" + target.getName());
            DownloadManager dm = (DownloadManager) a.getSystemService(Context.DOWNLOAD_SERVICE);
            long id = dm.enqueue(r);
            dlPrefs(a).edit().putString(String.valueOf(id), target.getName() + "\n" + folder(cat)).apply();
            Toast.makeText(a, "Downloading “" + target.getName() + "” · see the Library tab", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(a, "Could not start download: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    /** Saves a data: URL straight to the Library. */
    static boolean saveData(Activity a, String url, String name, String cat) {
        try {
            int comma = url.indexOf(',');
            String meta = url.substring(5, comma);
            byte[] b = meta.endsWith(";base64") ? Base64.decode(url.substring(comma + 1), Base64.DEFAULT) : Uri.decode(url.substring(comma + 1)).getBytes("UTF-8");
            File f = unique(catDir(a, cat), name);
            try (OutputStream o = new FileOutputStream(f)) { o.write(b); }
            Toast.makeText(a, "Saved “" + f.getName() + "” to your Library", Toast.LENGTH_LONG).show();
            return true;
        } catch (Exception e) { Toast.makeText(a, "Could not save that file", Toast.LENGTH_SHORT).show(); return false; }
    }

    static final class Dl {
        long id, done, total;
        int status;
        String name = "", folder = "", reason = "";
        boolean failed() { return status == DownloadManager.STATUS_FAILED; }
        String line() {
            if (failed()) return "Failed: " + name + (reason.isEmpty() ? "" : " (" + reason + ")") + " · tap to remove";
            String st = status == DownloadManager.STATUS_PAUSED ? "Paused" : status == DownloadManager.STATUS_PENDING ? "Waiting" : "Downloading";
            String pct = total > 0 ? " " + (done * 100 / total) + "%" : "";
            return "⬇ " + st + pct + " · " + name + (total > 0 ? " · " + size(done) + " of " + size(total) : done > 0 ? " · " + size(done) : "");
        }
    }

    /** Downloads still running (or failed); finished ones are dropped from the list. */
    static ArrayList<Dl> active(Context c) {
        ArrayList<Dl> out = new ArrayList<>();
        Map<String, ?> all = dlPrefs(c).getAll();
        if (all.isEmpty()) return out;
        DownloadManager dm = (DownloadManager) c.getSystemService(Context.DOWNLOAD_SERVICE);
        SharedPreferences.Editor ed = dlPrefs(c).edit();
        for (Map.Entry<String, ?> e : all.entrySet()) {
            long id;
            try { id = Long.parseLong(e.getKey()); } catch (Exception x) { ed.remove(e.getKey()); continue; }
            String[] v = String.valueOf(e.getValue()).split("\n", 2);
            Dl d = new Dl();
            d.id = id;
            d.name = v[0];
            d.folder = v.length > 1 ? v[1] : "";
            try (Cursor cur = dm.query(new DownloadManager.Query().setFilterById(id))) {
                if (cur == null || !cur.moveToFirst()) { ed.remove(e.getKey()); continue; }
                d.status = cur.getInt(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                d.done = cur.getLong(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                d.total = cur.getLong(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
                if (d.failed()) {
                    int rc = cur.getInt(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON));
                    d.reason = rc >= 400 && rc < 600 ? "HTTP " + rc : rc == DownloadManager.ERROR_INSUFFICIENT_SPACE ? "no space" : "error " + rc;
                }
            } catch (Exception x) { continue; }
            if (d.status == DownloadManager.STATUS_SUCCESSFUL) { ed.remove(e.getKey()); continue; }
            out.add(d);
        }
        ed.apply();
        return out;
    }

    static void cancel(Context c, long id) {
        try { ((DownloadManager) c.getSystemService(Context.DOWNLOAD_SERVICE)).remove(id); } catch (Exception ignored) { }
        dlPrefs(c).edit().remove(String.valueOf(id)).apply();
    }

    // ------------------------------------------------------------------ thumbnails

    static final ExecutorService THUMBS = Executors.newSingleThreadExecutor();
    static final Set<String> FAILED = Collections.synchronizedSet(new HashSet<>());
    static final Set<String> QUEUED = Collections.synchronizedSet(new HashSet<>());

    static File thumb(Context c, File f) {
        File d = new File(c.getCacheDir(), "thumbs");
        d.mkdirs();
        return new File(d, Integer.toHexString((f.getPath() + f.lastModified() + f.length()).hashCode()) + ".jpg");
    }

    static Bitmap decodeSmall(byte[] b) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(b, 0, b.length, o);
        int s = 1;
        while (o.outWidth / (s * 2) >= 360 && o.outHeight / (s * 2) >= 240) s *= 2;
        o = new BitmapFactory.Options();
        o.inSampleSize = s;
        return BitmapFactory.decodeByteArray(b, 0, b.length, o);
    }

    static Bitmap makeThumb(File f) {
        try {
            switch (kind(f)) {
                case PDF: case COMIC: case IMAGE: case ARCHIVE:
                    try (Pages p = Pages.open(f)) { return decodeSmall(p.page(0, 480)); }
                case EPUB:
                    try (Epub e = new Epub(f)) {
                        if (e.cover.isEmpty()) return null;
                        try (InputStream in = e.open(e.cover)) { return in == null ? null : decodeSmall(Pages.readAll(in)); }
                    }
                case VIDEO: {
                    MediaMetadataRetriever r = new MediaMetadataRetriever();
                    try { r.setDataSource(f.getPath()); Bitmap b = r.getFrameAtTime(5_000_000); return b != null ? b : r.getFrameAtTime(); }
                    finally { try { r.release(); } catch (Exception ignored) { } }
                }
                case AUDIO: {
                    MediaMetadataRetriever r = new MediaMetadataRetriever();
                    try { r.setDataSource(f.getPath()); byte[] art = r.getEmbeddedPicture(); return art == null ? null : decodeSmall(art); }
                    finally { try { r.release(); } catch (Exception ignored) { } }
                }
                default: return null;
            }
        } catch (Throwable t) { return null; }
    }

    /** Makes any missing thumbnails in the background and runs done (on the main thread) if any were made. */
    static void ensureThumbs(Context c, List<File> fs, Runnable done) {
        final Context app = c.getApplicationContext();
        final ArrayList<File> todo = new ArrayList<>();
        for (File f : fs) {
            File t = thumb(app, f);
            if (!t.exists() && !FAILED.contains(t.getName()) && QUEUED.add(t.getName())) todo.add(f);
        }
        if (todo.isEmpty()) return;
        THUMBS.execute(() -> {
            boolean any = false;
            for (File f : todo) {
                File t = thumb(app, f);
                Bitmap b = makeThumb(f);
                if (b == null) { FAILED.add(t.getName()); QUEUED.remove(t.getName()); continue; }
                float s = Math.min(1f, 480f / Math.max(b.getWidth(), b.getHeight()));
                Bitmap sc = s < 1 ? Bitmap.createScaledBitmap(b, Math.max(1, (int) (b.getWidth() * s)), Math.max(1, (int) (b.getHeight() * s)), true) : b;
                try (OutputStream o = new FileOutputStream(t)) { sc.compress(Bitmap.CompressFormat.JPEG, 82, o); any = true; } catch (IOException ignored) { }
                QUEUED.remove(t.getName());
            }
            if (any) new Handler(Looper.getMainLooper()).post(done);
        });
    }

    // ------------------------------------------------------------------ opening

    static String mime(File f) {
        String m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext(f.getName()));
        if (m == null && ext(f.getName()).equals("cbz")) m = "application/vnd.comicbook+zip";
        if (m == null && ext(f.getName()).equals("cbr")) m = "application/vnd.comicbook-rar";
        return m == null ? "application/octet-stream" : m;
    }

    static Uri uri(Context c, File f) { return FileProvider.getUriForFile(c, c.getPackageName() + ".files", f); }

    static void open(Activity a, File f) {
        int k = kind(f);
        if (k == VIDEO || k == AUDIO) { a.startActivity(new Intent(a, MediaPlayerActivity.class).putExtra("path", f.getPath())); return; }
        if (k == PDF || k == COMIC || k == IMAGE || k == EPUB || k == TEXT) { a.startActivity(new Intent(a, ReaderActivity.class).putExtra("path", f.getPath())); return; }
        if (k == ARCHIVE) {
            new Thread(() -> {
                boolean pics;
                try (Pages p = Pages.open(f)) { pics = p.count() > 0; } catch (Exception e) { pics = false; }
                final boolean fp = pics;
                a.runOnUiThread(() -> { if (fp) a.startActivity(new Intent(a, ReaderActivity.class).putExtra("path", f.getPath())); else openWith(a, f); });
            }).start();
            return;
        }
        if (k == SWF) {
            new AlertDialog.Builder(a).setTitle(f.getName()).setMessage("Add this Flash game to your Flash library?")
                .setPositiveButton("Add", (d, w) -> new Thread(() -> {
                    try {
                        FlashLib.Game g = FlashLib.importFile(a, Uri.fromFile(f));
                        a.runOnUiThread(() -> a.startActivity(FlashLib.playIntent(a, g)));
                    } catch (Exception e) { a.runOnUiThread(() -> Toast.makeText(a, "Could not add: " + e.getMessage(), Toast.LENGTH_LONG).show()); }
                }).start())
                .setNegativeButton("Cancel", null).show();
            return;
        }
        openWith(a, f);
    }

    static void openWith(Activity a, File f) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(uri(a, f), mime(f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            a.startActivity(Intent.createChooser(i, "Open with"));
        } catch (ActivityNotFoundException e) { Toast.makeText(a, "No app on this phone can open this file", Toast.LENGTH_LONG).show(); }
        catch (Exception e) { Toast.makeText(a, "Could not open: " + e.getMessage(), Toast.LENGTH_LONG).show(); }
    }

    static void share(Activity a, File f) {
        try {
            Intent i = new Intent(Intent.ACTION_SEND).setType(mime(f)).putExtra(Intent.EXTRA_STREAM, uri(a, f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            a.startActivity(Intent.createChooser(i, "Share"));
        } catch (Exception e) { Toast.makeText(a, "Could not share: " + e.getMessage(), Toast.LENGTH_LONG).show(); }
    }
}
