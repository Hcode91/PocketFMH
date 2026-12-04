package net.pocket.fmhy;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.webkit.CookieManager;
import android.provider.OpenableColumns;
import android.database.Cursor;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;

/** The saved Flash games: files on disk plus a small JSON index. */
final class FlashLib {
    static final long MAX_SWF = 80L * 1024 * 1024;

    static final class Game {
        String id = "", title = "", pageUrl = "", swfUrl = "", layout = "arrows", vars = "", kind = "", startUrl = "";
        boolean web() { return "web".equals(kind); }
        long added, played;
    }

    private static final Object LOCK = new Object();

    static File dir(Context c) { File d = new File(c.getFilesDir(), "flash"); d.mkdirs(); return d; }
    static File swf(Context c, String id) { return new File(dir(c), id + ".swf"); }
    static File thumb(Context c, String id) { return new File(dir(c), id + ".jpg"); }
    private static File index(Context c) { return new File(dir(c), "library.json"); }

    static ArrayList<Game> load(Context c) {
        ArrayList<Game> out = new ArrayList<>();
        synchronized (LOCK) {
            File f = index(c);
            if (!f.exists()) return out;
            try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
                JSONArray a = new JSONArray(sb.toString());
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.getJSONObject(i);
                    Game g = new Game();
                    g.id = o.optString("id");
                    g.title = o.optString("title");
                    g.pageUrl = o.optString("page");
                    g.swfUrl = o.optString("swf");
                    g.layout = o.optString("layout", "arrows");
                    g.vars = o.optString("vars");
                    g.added = o.optLong("added");
                    g.played = o.optLong("played");
                    g.kind = o.optString("kind");
                    g.startUrl = o.optString("start");
                    if (!g.id.isEmpty() && (g.web() ? WebCache.dir(c, g.id).exists() : swf(c, g.id).exists())) out.add(g);
                }
            } catch (Exception ignored) { }
        }
        return out;
    }

    static void save(Context c, List<Game> list) {
        synchronized (LOCK) {
            try {
                JSONArray a = new JSONArray();
                for (Game g : list) {
                    JSONObject o = new JSONObject();
                    o.put("id", g.id); o.put("title", g.title); o.put("page", g.pageUrl); o.put("swf", g.swfUrl);
                    o.put("layout", g.layout); o.put("vars", g.vars); o.put("added", g.added); o.put("played", g.played); o.put("kind", g.kind); o.put("start", g.startUrl);
                    a.put(o);
                }
                File tmp = new File(index(c).getPath() + ".tmp");
                try (Writer w = new OutputStreamWriter(new FileOutputStream(tmp), "UTF-8")) { w.write(a.toString()); }
                if (!tmp.renameTo(index(c))) { index(c).delete(); tmp.renameTo(index(c)); }
            } catch (Exception ignored) { }
        }
    }

    static void update(Context c, Game g) {
        ArrayList<Game> list = load(c);
        for (int i = 0; i < list.size(); i++) if (list.get(i).id.equals(g.id)) list.set(i, g);
        save(c, list);
    }

    static void delete(Context c, Game g) {
        swf(c, g.id).delete();
        thumb(c, g.id).delete();
        WebCache.deleteTree(WebCache.dir(c, g.id));
        ArrayList<Game> list = load(c);
        for (Iterator<Game> it = list.iterator(); it.hasNext(); ) if (it.next().id.equals(g.id)) it.remove();
        save(c, list);
    }

    static Game find(Context c, String id) {
        for (Game g : load(c)) if (g.id.equals(id)) return g;
        return null;
    }

    static android.content.Intent playIntent(Context c, Game g) {
        return new android.content.Intent(c, g.web() ? WebGamePlayerActivity.class : FlashPlayerActivity.class).putExtra("id", g.id);
    }

    static String newId() { return Long.toString(System.currentTimeMillis(), 36) + Integer.toString(new Random().nextInt(1296), 36); }

    static boolean looksLikeSwf(File f) {
        try (InputStream in = new FileInputStream(f)) {
            byte[] b = new byte[3];
            if (in.read(b) < 3) return false;
            return (b[0] == 'F' || b[0] == 'C' || b[0] == 'Z') && b[1] == 'W' && b[2] == 'S';
        } catch (IOException e) { return false; }
    }

    static String titleFromUrl(String url) {
        String p = Uri.parse(url).getLastPathSegment();
        if (p == null || p.isEmpty()) return "Flash game";
        return cleanTitle(p.replaceAll("(?i)\\.swf$", "").replace('_', ' ').replace('-', ' '));
    }

    static String cleanTitle(String t) {
        if (t == null) return "Flash game";
        t = t.replaceAll("(?i)\\s*[|\\u2013\\u2014-]\\s*(play|free|online|games?|flash).*$", "").replaceAll("\\s+", " ").trim();
        if (t.isEmpty()) return "Flash game";
        return t.length() > 60 ? t.substring(0, 60) : t;
    }

    /** Downloads a SWF the way the page did (referer, cookies, user agent), checks it really is a SWF and adds it to the library. */
    static Game saveDownloaded(Context c, String swfUrl, String pageUrl, String title, String vars, String ua, String cookie, String thumbUrl, Bitmap shot) throws IOException {
        return saveDownloaded(c, swfUrl, pageUrl, title, vars, ua, cookie, thumbUrl, shot, null);
    }

    private static String origin(String u) {
        try { URL x = new URL(u); return x.getProtocol() + "://" + x.getHost() + (x.getPort() > 0 ? ":" + x.getPort() : ""); } catch (Exception e) { return ""; }
    }

    /** Tries the headers the page's own request used first, then common fallbacks, since many sites block hotlinking. */
    private static void fetchSwf(String swfUrl, String pageUrl, String ua, Map<String, String> seen, File tmp) throws IOException {
        ArrayList<Map<String, String>> tries = new ArrayList<>();
        if (seen != null && !seen.isEmpty()) tries.add(seen);
        if (pageUrl != null && !pageUrl.isEmpty()) {
            Map<String, String> m = new HashMap<>(); m.put("Referer", pageUrl); m.put("Origin", origin(pageUrl)); tries.add(m);
        }
        Map<String, String> own = new HashMap<>(); own.put("Referer", origin(swfUrl) + "/"); tries.add(own);
        tries.add(new HashMap<String, String>());
        IOException last = null;
        for (Map<String, String> hdrs : tries) {
            try { fetchOnce(swfUrl, hdrs, ua, tmp); return; }
            catch (IOException e) { last = e; if (tmp.exists()) tmp.delete(); }
        }
        throw last == null ? new IOException("Download failed") : last;
    }

    private static void fetchOnce(String swfUrl, Map<String, String> hdrs, String ua, File tmp) throws IOException {
        String url = swfUrl;
        for (int hop = 0; hop < 6; hop++) {
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setRequestProperty("User-Agent", ua == null || ua.isEmpty() ? "Mozilla/5.0 (Linux; Android 14) Mobile Safari/537.36" : ua);
            conn.setRequestProperty("Accept", "*/*");
            conn.setRequestProperty("Accept-Language", "en-GB,en;q=0.9");
            for (Map.Entry<String, String> e : hdrs.entrySet())
                if (e.getValue() != null && !e.getValue().isEmpty() && !e.getKey().equalsIgnoreCase("Cookie") && !e.getKey().equalsIgnoreCase("Host")
                    && !e.getKey().equalsIgnoreCase("Accept-Encoding") && !e.getKey().equalsIgnoreCase("Range") && !e.getKey().equalsIgnoreCase("User-Agent"))
                    conn.setRequestProperty(e.getKey(), e.getValue());
            try {
                String ck = CookieManager.getInstance().getCookie(url);
                if (ck != null && !ck.isEmpty()) conn.setRequestProperty("Cookie", ck);
            } catch (Throwable ignored) { }
            int code = conn.getResponseCode();
            if (code >= 300 && code < 400 && conn.getHeaderField("Location") != null) {
                url = new URL(new URL(url), conn.getHeaderField("Location")).toString();
                conn.disconnect();
                continue;
            }
            if (code != 200) { conn.disconnect(); throw new IOException("HTTP " + code); }
            try (InputStream in = conn.getInputStream(); OutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[16384];
                long total = 0;
                int n;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                    total += n;
                    if (total > MAX_SWF) throw new IOException("File too large");
                }
            } finally { conn.disconnect(); }
            if (!looksLikeSwf(tmp)) throw new IOException("That link is not a Flash file");
            return;
        }
        throw new IOException("Too many redirects");
    }

    static Game saveDownloaded(Context c, String swfUrl, String pageUrl, String title, String vars, String ua, String cookie, String thumbUrl, Bitmap shot, Map<String, String> seen) throws IOException {
        String id = newId();
        File tmp = new File(dir(c), id + ".part");
        try {
            fetchSwf(swfUrl, pageUrl, ua, seen, tmp);
            if (!tmp.exists() || !looksLikeSwf(tmp)) throw new IOException("That link is not a Flash file");
            if (!tmp.renameTo(swf(c, id))) throw new IOException("Could not save file");
        } finally {
            if (tmp.exists()) tmp.delete();
        }
        Game g = new Game();
        g.id = id;
        g.title = title == null || title.isEmpty() ? titleFromUrl(swfUrl) : cleanTitle(title);
        g.pageUrl = pageUrl == null ? "" : pageUrl;
        g.swfUrl = swfUrl;
        g.vars = vars == null ? "" : vars;
        g.added = System.currentTimeMillis();
        saveThumb(c, id, thumbUrl, ua, shot);
        ArrayList<Game> list = load(c);
        list.add(g);
        save(c, list);
        return g;
    }

    static void saveThumb(Context c, String id, String thumbUrl, String ua, Bitmap shot) {
        Bitmap bmp = null;
        if (thumbUrl != null && thumbUrl.startsWith("http")) {
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(thumbUrl).openConnection();
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                if (ua != null) conn.setRequestProperty("User-Agent", ua);
                try (InputStream in = conn.getInputStream()) {
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) != -1) { bo.write(buf, 0, n); if (bo.size() > 3000000) throw new IOException("big"); }
                    bmp = BitmapFactory.decodeByteArray(bo.toByteArray(), 0, bo.size());
                } finally { conn.disconnect(); }
            } catch (Exception ignored) { }
        }
        if (bmp == null) bmp = shot;
        if (bmp == null) return;
        try {
            int w = 360, h = Math.max(1, bmp.getHeight() * w / Math.max(1, bmp.getWidth()));
            Bitmap s = Bitmap.createScaledBitmap(bmp, w, h, true);
            try (OutputStream out = new FileOutputStream(thumb(c, id))) { s.compress(Bitmap.CompressFormat.JPEG, 82, out); }
        } catch (Exception ignored) { }
    }

    /** Copies a .swf the user picked with the file picker into the library. */
    static Game importFile(Context c, Uri uri) throws IOException {
        String id = newId();
        String name = "Flash game";
        try (Cursor cur = c.getContentResolver().query(uri, null, null, null, null)) {
            if (cur != null && cur.moveToFirst()) {
                int k = cur.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (k >= 0 && cur.getString(k) != null) name = cur.getString(k);
            }
        } catch (Exception ignored) { }
        File dest = swf(c, id);
        try (InputStream in = c.getContentResolver().openInputStream(uri); OutputStream out = new FileOutputStream(dest)) {
            if (in == null) throw new IOException("Could not read file");
            byte[] buf = new byte[16384];
            long total = 0;
            int n;
            while ((n = in.read(buf)) != -1) { out.write(buf, 0, n); total += n; if (total > MAX_SWF) throw new IOException("File too large"); }
        }
        if (!looksLikeSwf(dest)) { dest.delete(); throw new IOException("That file is not a Flash (.swf) file"); }
        Game g = new Game();
        g.id = id;
        g.title = titleFromUrl(name);
        g.added = System.currentTimeMillis();
        ArrayList<Game> list = load(c);
        list.add(g);
        save(c, list);
        return g;
    }
}
