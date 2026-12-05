package net.pocket.fmhy;

import android.app.Activity;
import android.app.AlertDialog;
import android.webkit.WebView;
import android.widget.TextView;
import java.net.URL;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.json.JSONArray;

/**
 * "Download the whole game": asks the running game for its own list of content files and saves every one
 * not yet in the offline copy, so parts of the game you haven't reached yet also work offline.
 *
 * Content lists it understands:
 *  - CleverApps games (Fairyland and the other CrazyGames titles built on their engine): the bundle manifest
 *    in the game script, read from the live page through the game's own address rules.
 *  - Construct 3 games: offline.json next to the game page.
 *  - Always: the page's own scripts and stylesheets.
 */
final class WholeGame {
    /**
     * Runs in the game page (assets/wholegame_finder.js). It reads the content manifest out of the page's own
     * scripts as text (CleverApps games keep it in a private scope the page can't reach), applies the engine's
     * address rules, and leaves a JSON result in window.__pocketList.
     */
    static String finder(Activity a) {
        try (java.io.InputStream in = a.getAssets().open("wholegame_finder.js")) {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[16384];
            int n;
            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
            return bo.toString("UTF-8");
        } catch (Exception e) { return "window.__pocketList='{}'"; }
    }

    interface Result { void got(String json); }

    /** Starts the finder and polls for its answer (fetching a big game script can take a few seconds). */
    static void find(Activity a, WebView web, Result r) {
        web.evaluateJavascript(finder(a), null);
        final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        final long until = System.currentTimeMillis() + 60000;
        h.postDelayed(new Runnable() { @Override public void run() {
            if (a.isFinishing()) return;
            web.evaluateJavascript("window.__pocketList", res -> {
                if (res != null && !res.equals("null") && !res.equals("undefined")) r.got(res);
                else if (System.currentTimeMillis() > until) r.got(null);
                else h.postDelayed(this, 500);
            });
        } }, 500);
    }

    interface Done { void run(); }

    static void start(Activity a, WebView web, WebCache cache, String pageUrl, String ua, Done done) {
        TextView msg = new TextView(a);
        int p = (int) (20 * a.getResources().getDisplayMetrics().density);
        msg.setPadding(p, p, p, p);
        msg.setText("Looking for the game's content list…");
        AlertDialog look = new AlertDialog.Builder(a).setTitle("Download whole game").setView(msg).setCancelable(true).show();
        find(a, web, res -> {
            final LinkedHashSet<String> urls = new LinkedHashSet<>();
            String engine = "";
            boolean lists = false;
            try {
                String s = res;
                if (s != null && s.startsWith("\"")) s = new JSONArray("[" + s + "]").getString(0);
                org.json.JSONObject o = new org.json.JSONObject(s);
                engine = o.optString("engine");
                lists = o.optBoolean("lists");
                JSONArray arr = o.optJSONArray("urls");
                if (arr != null) for (int i = 0; i < arr.length(); i++) urls.add(arr.getString(i));
            } catch (Exception ignored) { }
            final String eng = engine;
            final boolean hadList = lists;
            new Thread(() -> {
                // Construct 3 keeps a full file list in offline.json beside the page.
                boolean construct = false;
                if (!hadList) {
                    try {
                        URL base = new URL(pageUrl);
                        String off = new URL(base, "offline.json").toString();
                        WebCache.Meta m = cache.fetch(off, refHeaders(pageUrl), ua, null);
                        if (m != null) {
                            String txt = readAll(new java.io.File(cache.dir, m.file));
                            JSONArray list = new org.json.JSONObject(txt).optJSONArray("fileList");
                            if (list != null) { construct = true; for (int i = 0; i < list.length(); i++) urls.add(new URL(base, list.getString(i)).toString()); }
                        }
                    } catch (Exception ignored) { }
                }
                int missing = 0;
                for (String u : urls) if (cache.find(u) == null) missing++;
                final int miss = missing;
                final String kind = construct ? "Construct" : eng;
                final boolean found = hadList || construct;
                a.runOnUiThread(() -> {
                    look.dismiss();
                    if (!found && miss == 0) {
                        new AlertDialog.Builder(a).setTitle("No content list found")
                            .setMessage("This game doesn't publish a list of its files that the app understands yet. "
                                + "Use \"Add missing files while I play\" instead, and send a debug report so support can be added.")
                            .setPositiveButton("OK", null).show();
                        return;
                    }
                    if (miss == 0) {
                        new AlertDialog.Builder(a).setTitle("Already complete")
                            .setMessage("All " + urls.size() + " files in the game's content list are already saved.").setPositiveButton("OK", null).show();
                        return;
                    }
                    new AlertDialog.Builder(a).setTitle("Download whole game")
                        .setMessage((found ? "" : "No full content list was found, only the page's own scripts. ") + (kind.isEmpty() ? "" : kind + " game. ") + "The list has " + urls.size() + " files; "
                            + (urls.size() - miss) + " are already saved.\n\nDownload the other " + miss
                            + " now? This needs internet and can take a few hundred MB. You can keep playing meanwhile.")
                        .setPositiveButton("Download", (d, w) -> download(a, cache, new ArrayList<>(urls), pageUrl, ua, done))
                        .setNegativeButton("Cancel", null).show();
                });
            }).start();
        });
    }

    static Map<String, String> refHeaders(String pageUrl) {
        HashMap<String, String> h = new HashMap<>();
        h.put("Referer", pageUrl);
        try { URL u = new URL(pageUrl); h.put("Origin", u.getProtocol() + "://" + u.getHost()); } catch (Exception ignored) { }
        return h;
    }

    static String readAll(java.io.File f) throws java.io.IOException {
        try (java.io.InputStream in = new java.io.FileInputStream(f)) {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[65536];
            int n;
            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
            return bo.toString("UTF-8");
        }
    }

    static void download(Activity a, WebCache cache, List<String> all, String pageUrl, String ua, Done done) {
        ArrayList<String> todo = new ArrayList<>();
        for (String u : all) if (cache.find(u) == null) todo.add(u);
        TextView msg = new TextView(a);
        int p = (int) (20 * a.getResources().getDisplayMetrics().density);
        msg.setPadding(p, p, p, p);
        msg.setText("Starting…");
        ExecutorService pool = Executors.newFixedThreadPool(4);
        AtomicInteger ok = new AtomicInteger(), failed = new AtomicInteger(), finished = new AtomicInteger();
        AtomicLong got = new AtomicLong();
        final boolean[] stop = {false};
        AlertDialog dlg = new AlertDialog.Builder(a).setTitle("Downloading whole game").setView(msg).setCancelable(false)
            .setNegativeButton("Stop", (d, w) -> { stop[0] = true; pool.shutdownNow(); })
            .setNeutralButton("Hide", null).show();
        Map<String, String> headers = refHeaders(pageUrl);
        Runnable tick = () -> a.runOnUiThread(() -> msg.setText(finished.get() + " of " + todo.size() + " files\n"
            + (got.get() / 1048576) + " MB saved" + (failed.get() > 0 ? "\n" + failed.get() + " couldn't be downloaded" : "")));
        for (String u : todo) pool.execute(() -> {
            if (stop[0]) return;
            if (cache.dir.getUsableSpace() < 300L * 1024 * 1024) { stop[0] = true; failed.incrementAndGet(); }
            else {
                WebCache.Meta m = cache.find(u) != null ? null : cache.fetch(u, headers, ua, null);
                if (m != null) { ok.incrementAndGet(); got.addAndGet(m.size); } else if (cache.find(u) == null) failed.incrementAndGet();
            }
            int n = finished.incrementAndGet();
            if (n % 25 == 0) cache.save();
            tick.run();
        });
        pool.shutdown();
        new Thread(() -> {
            try { pool.awaitTermination(6, TimeUnit.HOURS); } catch (InterruptedException ignored) { }
            cache.save();
            boolean lowSpace = cache.dir.getUsableSpace() < 300L * 1024 * 1024;
            a.runOnUiThread(() -> {
                try { dlg.dismiss(); } catch (Exception ignored) { }
                if (a.isFinishing()) return;
                new AlertDialog.Builder(a).setTitle(stop[0] && !lowSpace ? "Stopped" : "Done")
                    .setMessage(ok.get() + " files saved (" + (got.get() / 1048576) + " MB)."
                        + (failed.get() > 0 ? "\n" + failed.get() + " couldn't be downloaded" + (lowSpace ? " — the phone is low on space." : "; run it again later to retry.") : "")
                        + "\n\nThe saved copy now holds " + cache.count() + " files (" + (cache.bytes / 1048576) + " MB).")
                    .setPositiveButton("OK", null).show();
                if (done != null) done.run();
            });
        }).start();
    }
}
