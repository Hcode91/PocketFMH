package net.pocket.fmhy;

import android.util.Xml;
import java.io.*;
import java.net.URLDecoder;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.xmlpull.v1.XmlPullParser;

/** Reads an EPUB: reading order (spine), chapter titles and cover, with files served straight from the zip. */
final class Epub implements Closeable {
    final ZipFile zip;
    String title = "", cover = "";
    final ArrayList<String> chapters = new ArrayList<>();
    final HashMap<String, String> labels = new HashMap<>();

    Epub(File f) throws IOException {
        zip = new ZipFile(f);
        try {
            String opf = "";
            XmlPullParser p = parser("META-INF/container.xml");
            for (int e = p.getEventType(); e != XmlPullParser.END_DOCUMENT; e = p.next())
                if (e == XmlPullParser.START_TAG && "rootfile".equals(p.getName())) { opf = attr(p, "full-path"); break; }
            if (opf.isEmpty()) throw new IOException("Not a valid EPUB");
            String base = opf.contains("/") ? opf.substring(0, opf.lastIndexOf('/') + 1) : "";
            HashMap<String, String[]> items = new HashMap<>();
            ArrayList<String> spine = new ArrayList<>();
            String coverId = "", tocId = "", navHref = "";
            p = parser(opf);
            boolean inTitle = false;
            for (int e = p.getEventType(); e != XmlPullParser.END_DOCUMENT; e = p.next()) {
                if (e == XmlPullParser.START_TAG) {
                    String n = p.getName();
                    if ("title".equals(n) && title.isEmpty()) inTitle = true;
                    else if ("item".equals(n)) {
                        String id = attr(p, "id"), href = attr(p, "href"), props = attr(p, "properties");
                        items.put(id, new String[]{base + decode(href), attr(p, "media-type")});
                        if (props.contains("cover-image")) cover = base + decode(href);
                        if (props.contains("nav")) navHref = base + decode(href);
                    } else if ("itemref".equals(n)) spine.add(attr(p, "idref"));
                    else if ("meta".equals(n) && "cover".equals(attr(p, "name"))) coverId = attr(p, "content");
                    else if ("spine".equals(n)) tocId = attr(p, "toc");
                } else if (e == XmlPullParser.TEXT && inTitle) { title = p.getText().trim(); inTitle = false; }
                else if (e == XmlPullParser.END_TAG) inTitle = false;
            }
            for (String id : spine) { String[] it = items.get(id); if (it != null) chapters.add(it[0]); }
            if (cover.isEmpty() && items.containsKey(coverId)) cover = items.get(coverId)[0];
            if (cover.isEmpty()) for (String[] it : items.values()) if (it[1].startsWith("image/") && it[0].toLowerCase(Locale.ROOT).contains("cover")) { cover = it[0]; break; }
            try { if (items.containsKey(tocId)) readNcx(items.get(tocId)[0]); else if (!navHref.isEmpty()) readNav(navHref); } catch (Exception ignored) { }
        } catch (IOException e) { zip.close(); throw e; }
        catch (Exception e) { zip.close(); throw new IOException("Could not read this EPUB"); }
        if (chapters.isEmpty()) { zip.close(); throw new IOException("This EPUB has no chapters"); }
    }

    static String decode(String s) { try { return URLDecoder.decode(s.replace("+", "%2B"), "UTF-8"); } catch (Exception e) { return s; } }
    static String attr(XmlPullParser p, String n) { for (int i = 0; i < p.getAttributeCount(); i++) if (n.equals(p.getAttributeName(i))) return p.getAttributeValue(i); return ""; }

    XmlPullParser parser(String path) throws Exception {
        ZipEntry e = zip.getEntry(path);
        if (e == null) throw new IOException("Missing " + path);
        XmlPullParser p = Xml.newPullParser();
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
        p.setInput(new ByteArrayInputStream(Pages.readAll(zip.getInputStream(e))), null);
        return p;
    }

    static String dir(String path) { return path.contains("/") ? path.substring(0, path.lastIndexOf('/') + 1) : ""; }
    static String strip(String h) { int i = h.indexOf('#'); return i >= 0 ? h.substring(0, i) : h; }

    void readNcx(String path) throws Exception {
        String d = dir(path), label = null;
        XmlPullParser p = parser(path);
        boolean inText = false;
        for (int e = p.getEventType(); e != XmlPullParser.END_DOCUMENT; e = p.next()) {
            if (e == XmlPullParser.START_TAG && "text".equals(p.getName())) inText = true;
            else if (e == XmlPullParser.TEXT && inText) { label = p.getText().trim(); inText = false; }
            else if (e == XmlPullParser.START_TAG && "content".equals(p.getName()) && label != null) {
                String src = d + decode(strip(attr(p, "src")));
                if (!labels.containsKey(src)) labels.put(src, label);
                label = null;
            } else if (e == XmlPullParser.END_TAG) inText = false;
        }
    }

    void readNav(String path) throws Exception {
        String d = dir(path), href = null;
        XmlPullParser p = parser(path);
        StringBuilder t = null;
        for (int e = p.getEventType(); e != XmlPullParser.END_DOCUMENT; e = p.next()) {
            if (e == XmlPullParser.START_TAG && "a".equals(p.getName())) { href = attr(p, "href"); t = new StringBuilder(); }
            else if (e == XmlPullParser.TEXT && t != null) t.append(p.getText());
            else if (e == XmlPullParser.END_TAG && "a".equals(p.getName()) && t != null) {
                String src = d + decode(strip(href));
                if (!labels.containsKey(src) && t.toString().trim().length() > 0) labels.put(src, t.toString().trim());
                t = null;
            }
        }
    }

    String label(int i) {
        String l = labels.get(chapters.get(i));
        if (l != null) return l;
        String n = chapters.get(i);
        return n.substring(n.lastIndexOf('/') + 1).replaceAll("\\.x?html?$", "");
    }

    InputStream open(String path) throws IOException {
        ZipEntry e = zip.getEntry(path);
        return e == null ? null : zip.getInputStream(e);
    }

    public void close() { try { zip.close(); } catch (Exception ignored) { } }
}
