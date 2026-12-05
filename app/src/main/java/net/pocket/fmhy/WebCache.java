package net.pocket.fmhy;

import android.content.Context;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Offline copy of an HTML5 game: every file the page loads is stored on disk, and later requests for the
 * same address are answered from those copies. Used both while recording (fetch and keep) and when playing.
 */
final class WebCache {
    static final long MAX_TOTAL = 500L * 1024 * 1024, MAX_FILE = 150L * 1024 * 1024;

    static final class Meta {
        String url = "", mime = "application/octet-stream", enc = "", file = "";
        long size;
        boolean html;
    }

    final File dir;
    private final HashMap<String, Meta> byUrl = new HashMap<>();
    private final HashMap<String, Meta> byPath = new HashMap<>();
    long bytes;
    int mainFrameHtml;
    final ArrayList<String> htmlDocs = new ArrayList<>();
    Runnable onChange;

    static File dir(Context c, String id) { return new File(new File(c.getFilesDir(), "web"), id); }

    static void deleteTree(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        f.delete();
    }

    WebCache(File dir) {
        this.dir = dir;
        dir.mkdirs();
        File idx = new File(dir, "index.json");
        if (!idx.exists()) return;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(idx), "UTF-8"))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
            JSONArray a = new JSONArray(sb.toString());
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Meta m = new Meta();
                m.url = o.optString("u");
                m.mime = o.optString("m", m.mime);
                m.enc = o.optString("e");
                m.file = o.optString("f");
                m.size = o.optLong("s");
                m.html = o.optBoolean("h");
                if (new File(dir, m.file).exists()) index(m);
            }
        } catch (Exception ignored) { }
    }

    private void index(Meta m) {
        byUrl.put(key(m.url), m);
        byPath.put(pathKey(m.url), m);
        bytes += m.size;
        if (m.html && !htmlDocs.contains(m.url)) htmlDocs.add(m.url);
    }

    static String key(String url) {
        int h = url.indexOf('#');
        return h >= 0 ? url.substring(0, h) : url;
    }

    static String pathKey(String url) {
        String k = key(url);
        int q = k.indexOf('?');
        return q >= 0 ? k.substring(0, q) : k;
    }

    synchronized int count() { return byUrl.size(); }

    synchronized Meta find(String url) {
        Meta m = byUrl.get(key(url));
        return m != null ? m : byPath.get(pathKey(url));
    }

    synchronized void put(Meta m) {
        Meta old = byUrl.get(key(m.url));
        if (old != null) bytes -= old.size;
        index(m);
    }

    synchronized void save() {
        try {
            JSONArray a = new JSONArray();
            for (Meta m : byUrl.values()) {
                JSONObject o = new JSONObject();
                o.put("u", m.url); o.put("m", m.mime); o.put("e", m.enc); o.put("f", m.file); o.put("s", m.size); o.put("h", m.html);
                a.put(o);
            }
            File tmp = new File(dir, "index.json.tmp");
            try (Writer w = new OutputStreamWriter(new FileOutputStream(tmp), "UTF-8")) { w.write(a.toString()); }
            File idx = new File(dir, "index.json");
            if (!tmp.renameTo(idx)) { idx.delete(); tmp.renameTo(idx); }
        } catch (Exception ignored) { }
    }

    /** Host with the most stored files: where the game itself most likely lives. */
    synchronized String busiestHost() {
        HashMap<String, Integer> n = new HashMap<>();
        for (Meta m : byUrl.values()) {
            try { String h = new URL(m.url).getHost(); n.put(h, n.containsKey(h) ? n.get(h) + 1 : 1); } catch (Exception ignored) { }
        }
        String best = "";
        int top = 0;
        for (Map.Entry<String, Integer> e : n.entrySet()) if (e.getValue() > top) { top = e.getValue(); best = e.getKey(); }
        return best;
    }

    private WebResourceResponse respond(Meta m, WebResourceRequest r) {
        try {
            HashMap<String, String> h = new HashMap<>();
            String origin = r.getRequestHeaders() == null ? null : r.getRequestHeaders().get("Origin");
            h.put("Access-Control-Allow-Origin", origin != null ? origin : "*");
            if (origin != null) h.put("Access-Control-Allow-Credentials", "true");
            h.put("Cross-Origin-Resource-Policy", "cross-origin");
            h.put("Cache-Control", "no-cache");
            return new WebResourceResponse(m.mime, m.enc.isEmpty() ? null : m.enc, 200, "OK", h, new FileInputStream(new File(dir, m.file)));
        } catch (IOException e) { return null; }
    }

    /** Answers from the stored copy, or (when allowed) fetches, stores and answers. Null means "let the network handle it". */
    WebResourceResponse handle(WebResourceRequest r, String ua, boolean fetch) {
        String url = r.getUrl().toString();
        if (!url.startsWith("http") || !"GET".equals(r.getMethod())) return null;
        Meta have = find(url);
        if (have != null) return respond(have, r);
        if (!fetch || bytes > MAX_TOTAL) return null;
        Meta m = fetch(url, r.getRequestHeaders(), ua, null);
        if (m == null) return null;
        if (m.html && r.isForMainFrame()) mainFrameHtml++;
        return respond(m, r);
    }

    interface Progress { void bytes(long done, long total); }

    /**
     * Downloads one address into the store and returns its entry (or null on failure). Compressed answers
     * (Brotli, as Unity builds are often served, gzip, deflate) are unpacked, because a page reading the
     * stored copy later can't unpack them itself.
     */
    Meta fetch(String url, Map<String, String> headers, String ua, Progress progress) {
        try {
            String cur = url;
            HttpURLConnection c = null;
            int code = 0;
            for (int hop = 0; hop < 6; hop++) {
                c = (HttpURLConnection) new URL(cur).openConnection();
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(15000);
                c.setReadTimeout(60000);
                c.setRequestProperty("User-Agent", ua);
                if (headers != null) for (Map.Entry<String, String> e : headers.entrySet()) {
                    String k = e.getKey();
                    if (k.equalsIgnoreCase("Range") || k.equalsIgnoreCase("Host") || k.equalsIgnoreCase("Accept-Encoding") || k.equalsIgnoreCase("Cookie")
                        || k.equalsIgnoreCase("If-None-Match") || k.equalsIgnoreCase("If-Modified-Since") || k.equalsIgnoreCase("User-Agent")
                        || k.equalsIgnoreCase("Connection") || k.toLowerCase(Locale.ROOT).startsWith("sec-ch-ua")) continue;
                    if (e.getValue() != null && !e.getValue().isEmpty()) c.setRequestProperty(k, e.getValue());
                }
                String ck = CookieManager.getInstance().getCookie(cur);
                if (ck != null && !ck.isEmpty()) c.setRequestProperty("Cookie", ck);
                code = c.getResponseCode();
                List<String> sc = c.getHeaderFields().get("Set-Cookie");
                if (sc != null) for (String s : sc) CookieManager.getInstance().setCookie(cur, s);
                String loc = c.getHeaderField("Location");
                if (code >= 300 && code < 400 && loc != null) { cur = new URL(new URL(cur), loc).toString(); c.disconnect(); continue; }
                break;
            }
            if (c == null || code != 200) { if (c != null) c.disconnect(); return null; }
            String ct = c.getContentType() == null ? "application/octet-stream" : c.getContentType();
            String mime = ct.split(";")[0].trim().toLowerCase(Locale.ROOT);
            String enc = "";
            java.util.regex.Matcher cm = java.util.regex.Pattern.compile("charset=([\\w-]+)", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(ct);
            if (cm.find()) enc = cm.group(1);
            String ce = c.getHeaderField("Content-Encoding");
            ce = ce == null ? "" : ce.trim().toLowerCase(Locale.ROOT);
            long declared = c.getContentLengthLong();
            String name = sha1(key(url));
            File f = new File(dir, name);
            long total = 0, raw = 0;
            try (InputStream rawIn = c.getInputStream()) {
                final long[] counted = {0};
                InputStream counting = new java.io.FilterInputStream(rawIn) {
                    @Override public int read(byte[] b, int off, int len) throws IOException { int n = super.read(b, off, len); if (n > 0) counted[0] += n; return n; }
                    @Override public int read() throws IOException { int v = super.read(); if (v >= 0) counted[0]++; return v; }
                };
                InputStream in = ce.contains("br") ? new org.brotli.dec.BrotliInputStream(counting)
                    : ce.contains("gzip") ? new java.util.zip.GZIPInputStream(counting)
                    : ce.contains("deflate") ? new java.util.zip.InflaterInputStream(counting) : counting;
                try (OutputStream out = new FileOutputStream(f)) {
                    byte[] buf = new byte[65536];
                    int n;
                    long lastTick = 0;
                    while ((n = in.read(buf)) != -1) {
                        out.write(buf, 0, n);
                        total += n;
                        if (total > MAX_FILE) throw new IOException("too big");
                        if (progress != null && counted[0] - lastTick > 256 * 1024) { lastTick = counted[0]; progress.bytes(counted[0], declared); }
                    }
                }
                raw = counted[0];
            } catch (IOException e) { f.delete(); c.disconnect(); return null; }
            c.disconnect();
            if (progress != null) progress.bytes(raw, declared);
            Meta m = new Meta();
            m.url = url; m.mime = mime; m.enc = enc; m.file = name; m.size = total;
            m.html = mime.equals("text/html") || mime.equals("application/xhtml+xml");
            put(m);
            if (!cur.equals(url)) {
                Meta m2 = new Meta();
                m2.url = cur; m2.mime = mime; m2.enc = enc; m2.file = name; m2.size = 0; m2.html = m.html;
                put(m2);
            }
            if (onChange != null) onChange.run();
            return m;
        } catch (Exception e) { return null; }
    }

    static String sha1(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) { return Integer.toHexString(s.hashCode()); }
    }
}
