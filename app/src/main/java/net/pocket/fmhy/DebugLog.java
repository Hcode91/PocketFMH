package net.pocket.fmhy;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.os.Build;
import android.view.View;
import android.webkit.WebView;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.text.SimpleDateFormat;
import java.util.*;
import org.json.JSONObject;
import org.json.JSONTokener;

/**
 * Records what a page does (console messages, failed and blocked requests, page loads) so a "Debug report"
 * can be saved and shared: a text file with all of it plus the page's structure, and a screenshot.
 */
final class DebugLog {
    static final int MAX_EVENTS = 400, MAX_REQUESTS = 600;

    private final ArrayDeque<String> events = new ArrayDeque<>();
    private final ArrayDeque<String> requests = new ArrayDeque<>();
    private final LinkedHashMap<String, Integer> hosts = new LinkedHashMap<>();
    private final long start = System.currentTimeMillis();

    static String cut(String s, int n) { return s == null ? "" : s.length() > n ? s.substring(0, n) + "…" : s; }

    private String stamp() { return String.format(Locale.ROOT, "%7.1fs", (System.currentTimeMillis() - start) / 1000.0); }

    private final HashMap<String, Integer> seen = new HashMap<>();
    private String lastKey = "";
    private int lastRepeat;

    /** Adds an event. The same message over and over (like graphics warnings) is kept a few times, then only counted. */
    synchronized void add(String kind, String text) {
        String t = cut(text, 600);
        String key = kind + "|" + t.replaceAll("\\d+", "#");
        int n = seen.containsKey(key) ? seen.get(key) + 1 : 1;
        seen.put(key, n);
        if (key.equals(lastKey)) {
            lastRepeat++;
            if (!events.isEmpty()) { events.removeLast(); }
            events.addLast(stamp() + "  " + kind + "  " + t + "   (×" + (lastRepeat + 1) + ")");
            return;
        }
        lastKey = key;
        lastRepeat = 0;
        if (n > 3) return;
        events.addLast(stamp() + "  " + kind + "  " + t);
        while (events.size() > MAX_EVENTS) events.removeFirst();
    }

    synchronized void request(String url) {
        requests.addLast(stamp() + "  " + cut(url, 240));
        while (requests.size() > MAX_REQUESTS) requests.removeFirst();
        try {
            String h = Uri.parse(url).getHost();
            if (h != null) hosts.put(h, hosts.containsKey(h) ? hosts.get(h) + 1 : 1);
        } catch (Exception ignored) { }
    }

    synchronized void clearForPage(String url) {
        add("PAGE", url);
    }

    /** Page structure: frames (and inside same-site frames), game-like elements, sizes and viewport. */
    static final String SNAPSHOT = "(function(){function d(w,depth){var o={url:'',title:'',frames:[],gameElements:[]};try{var doc=w.document;o.url=w.location.href;o.title=doc.title;"
        + "o.viewport=w.innerWidth+'x'+w.innerHeight+' dpr '+w.devicePixelRatio+(w.visualViewport?' visual '+Math.round(w.visualViewport.width)+'x'+Math.round(w.visualViewport.height)+' scale '+w.visualViewport.scale.toFixed(2):'');"
        + "var m=doc.querySelector('meta[name=viewport]');o.metaViewport=m?m.content:'(none)';o.ruffleLoaded=!!w.RufflePlayer;o.fitGameActive=!!w.__pfitOn;"
        + "doc.querySelectorAll('iframe').forEach(function(f){var r=f.getBoundingClientRect(),cs=getComputedStyle(f);var e={src:f.src||'(none)',size:Math.round(r.width)+'x'+Math.round(r.height),"
        + "at:Math.round(r.left)+','+Math.round(r.top),shown:cs.display+'/'+cs.visibility+'/opacity '+cs.opacity};"
        + "try{if(depth<3&&f.contentWindow&&f.contentWindow.document)e.inside=d(f.contentWindow,depth+1)}catch(x){e.inside='(another site: not readable from here)'}o.frames.push(e)});"
        + "doc.querySelectorAll('canvas,embed,object,video,ruffle-player,ruffle-embed,ruffle-object').forEach(function(c){var r=c.getBoundingClientRect();"
        + "o.gameElements.push(c.tagName.toLowerCase()+(c.id?'#'+c.id:'')+' '+Math.round(r.width)+'x'+Math.round(r.height)+' at '+Math.round(r.left)+','+Math.round(r.top)"
        + "+((c.src||c.data)?' src='+String(c.src||c.data).slice(0,200):''))});"
        + "}catch(e){o.error=String(e)}return o}return JSON.stringify(d(window,0))})()";

    interface Extra { void add(StringBuilder sb); }

    /** Builds the report, saves it (text + screenshot) to Library › Debug reports, and opens the share sheet. */
    void report(Activity a, WebView web, Extra extra) {
        Toast.makeText(a, "Making debug report…", Toast.LENGTH_SHORT).show();
        capture(a, web, shot -> build(a, web, extra, shot));
    }

    interface ShotCb { void got(Bitmap b); }

    /** Screenshot of the web view as shown on screen, including 3D (WebGL) graphics, which draw() misses. */
    static void capture(Activity a, View v, ShotCb cb) {
        int w = Math.max(1, v.getWidth()), h = Math.max(1, v.getHeight());
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                int[] at = new int[2];
                v.getLocationInWindow(at);
                Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                android.view.PixelCopy.request(a.getWindow(), new android.graphics.Rect(at[0], at[1], at[0] + w, at[1] + h), b,
                    r -> cb.got(r == android.view.PixelCopy.SUCCESS ? b : drawn(v)), new android.os.Handler(android.os.Looper.getMainLooper()));
                return;
            } catch (Throwable ignored) { }
        }
        cb.got(drawn(v));
    }

    static Bitmap drawn(View v) {
        try {
            Bitmap b = Bitmap.createBitmap(Math.max(1, v.getWidth()), Math.max(1, v.getHeight()), Bitmap.Config.ARGB_8888);
            v.draw(new Canvas(b));
            return b;
        } catch (Throwable t) { return null; }
    }

    private void build(Activity a, WebView web, Extra extra, Bitmap shot) {
        web.evaluateJavascript(SNAPSHOT, value -> {
            StringBuilder sb = new StringBuilder();
            String when = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(new Date());
            sb.append("FMHY Pocket debug report · ").append(when).append("\n");
            sb.append("Cookies are not included. Addresses are shortened to 240 characters.\n\n");
            try {
                String ver = a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionName;
                sb.append("App: ").append(ver).append("\n");
            } catch (Exception ignored) { }
            sb.append("Phone: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL).append(", Android ").append(Build.VERSION.RELEASE).append("\n");
            try {
                android.content.pm.PackageInfo wv = androidx.webkit.WebViewCompat.getCurrentWebViewPackage(a);
                if (wv != null) sb.append("WebView: ").append(wv.packageName).append(" ").append(wv.versionName).append("\n");
            } catch (Throwable ignored) { }
            sb.append("Page: ").append(web.getUrl()).append("\n");
            sb.append("User agent: ").append(web.getSettings().getUserAgentString()).append("\n");
            if (extra != null) extra.add(sb);
            sb.append("\n== Page structure ==\n");
            try {
                Object v = new JSONTokener(value).nextValue();
                sb.append(new JSONObject(String.valueOf(v)).toString(2)).append("\n");
            } catch (Exception e) { sb.append("(could not read the page: ").append(value).append(")\n"); }
            synchronized (this) {
                sb.append("\n== Events: console, errors, blocked, pages (oldest first) ==\n");
                for (String e : events) sb.append(e).append("\n");
                ArrayList<Map.Entry<String, Integer>> rep = new ArrayList<>();
                for (Map.Entry<String, Integer> m : seen.entrySet()) if (m.getValue() > 3) rep.add(m);
                if (!rep.isEmpty()) {
                    Collections.sort(rep, (x, y) -> y.getValue() - x.getValue());
                    sb.append("\n== Repeated messages (shown only a few times above) ==\n");
                    for (Map.Entry<String, Integer> m : rep) sb.append(String.format(Locale.ROOT, "%6d×  %s\n", m.getValue(), cut(m.getKey().replace('|', ' '), 300)));
                }
                sb.append("\n== Requests by site ==\n");
                ArrayList<Map.Entry<String, Integer>> hs = new ArrayList<>(hosts.entrySet());
                Collections.sort(hs, (x, y) -> y.getValue() - x.getValue());
                for (Map.Entry<String, Integer> h : hs) sb.append(String.format(Locale.ROOT, "%5d  %s\n", h.getValue(), h.getKey()));
                sb.append("\n== Last requests ==\n");
                for (String r : requests) sb.append(r).append("\n");
            }
            try {
                File dir = Library.catDir(a, "Debug reports");
                String host = Uri.parse(String.valueOf(web.getUrl())).getHost();
                String base = "debug " + (host == null ? "page" : host) + " " + new SimpleDateFormat("yyyy-MM-dd HHmmss", Locale.ROOT).format(new Date());
                File txt = Library.unique(dir, Library.clean(base) + ".txt");
                try (Writer w = new OutputStreamWriter(new FileOutputStream(txt), "UTF-8")) { w.write(sb.toString()); }
                ArrayList<Uri> uris = new ArrayList<>();
                uris.add(Library.uri(a, txt));
                try {
                    if (shot == null) throw new IllegalStateException();
                    File jpg = Library.unique(dir, Library.clean(base) + ".jpg");
                    try (FileOutputStream o = new FileOutputStream(jpg)) { shot.compress(Bitmap.CompressFormat.JPEG, 85, o); }
                    shot.recycle();
                    uris.add(Library.uri(a, jpg));
                } catch (Throwable ignored) { }
                Intent i = new Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                    .putExtra(Intent.EXTRA_SUBJECT, "FMHY Pocket debug report").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                a.startActivity(Intent.createChooser(i, "Share debug report"));
            } catch (Exception e) {
                Toast.makeText(a, "Could not save the report: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }
}
