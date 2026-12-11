package net.pocket.fmhy;

import android.app.Activity;
import android.app.AlertDialog;
import android.util.Base64;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * "Save page images as a comic": finds every page image of the comic being read (assets/comic_finder.js runs in
 * the page), downloads them with the browser's cookies, and packs them into a .cbz in the Library.
 */
final class ComicSaver {
    private final Activity a;
    private final WebView web;
    private final DebugLog dbg;
    private AlertDialog finding;
    private TextView findingText;
    private volatile boolean busy, stop;

    ComicSaver(Activity a, WebView web, DebugLog dbg) { this.a = a; this.web = web; this.dbg = dbg; }

    private static String asset(Activity a) {
        try (InputStream in = a.getAssets().open("comic_finder.js")) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            int n;
            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
            return bo.toString("UTF-8");
        } catch (Exception e) { return ""; }
    }

    /** Menu entry point. */
    void start(String defaultCat) {
        if (busy) { Toast.makeText(a, "Already saving a comic", Toast.LENGTH_SHORT).show(); return; }
        String js = asset(a);
        if (js.isEmpty()) { Toast.makeText(a, "Couldn't start", Toast.LENGTH_SHORT).show(); return; }
        busy = true;
        stop = false;
        this.cat = defaultCat;
        findingText = new TextView(a);
        int p = (int) (20 * a.getResources().getDisplayMetrics().density);
        findingText.setPadding(p, p, p, p / 2);
        findingText.setText("Looking for the pages…");
        finding = new AlertDialog.Builder(a).setTitle("Save as comic").setView(findingText)
            .setNegativeButton("Cancel", (d, w) -> { stop = true; busy = false; }).setCancelable(false).show();
        web.evaluateJavascript(js, null);
    }

    private String cat = "Other";

    // ------------------------------------------------------------------ called from the page

    @JavascriptInterface public void progress(int done, int total) {
        a.runOnUiThread(() -> {
            if (finding != null && finding.isShowing() && findingText != null)
                findingText.setText(total > 0 ? "Reading page " + done + " of " + total + "…" : "Found " + done + " pages so far…");
        });
    }

    @JavascriptInterface public void result(String json) {
        a.runOnUiThread(() -> {
            if (finding != null) { try { finding.dismiss(); } catch (Exception ignored) { } finding = null; }
            if (stop) { busy = false; return; }
            try {
                JSONObject o = new JSONObject(json);
                JSONArray arr = o.getJSONArray("pages");
                final ArrayList<String> pages = new ArrayList<>();
                for (int i = 0; i < arr.length(); i++) pages.add(arr.getString(i));
                final String pageUrl = o.optString("url", web.getUrl());
                dbg.add("COMIC", "found " + pages.size() + " pages (" + o.optString("how") + ")" + (pages.isEmpty() ? "" : "  first: " + pages.get(0)));
                if (pages.isEmpty()) {
                    busy = false;
                    new AlertDialog.Builder(a).setTitle("No comic pages found")
                        .setMessage("Open a chapter or issue so its pages show, then try again. If it still fails, send a debug report.")
                        .setPositiveButton("OK", null).show();
                    return;
                }
                String title = o.optString("title", "").replaceAll("(?i)\\s*[-|–—]\\s*(read|online|free|comics?\\b).*$", "").trim();
                if (title.isEmpty()) title = "Comic";
                Toast.makeText(a, "Found " + pages.size() + " pages", Toast.LENGTH_SHORT).show();
                final String c = cat == null || cat.equals("Other") ? "Books / Comics / Manga" : cat;
                Library.prompt(a, Library.clean(title), -1, c, (n, folder) -> download(pages, n, folder, pageUrl));
                busy = false;
            } catch (Exception e) {
                busy = false;
                Toast.makeText(a, "Couldn't read the page list: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }

    // ------------------------------------------------------------------ download and pack

    private static String extOf(byte[] b, int n) {
        if (n >= 3 && (b[0] & 0xff) == 0xff && (b[1] & 0xff) == 0xd8) return "jpg";
        if (n >= 4 && (b[0] & 0xff) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return "png";
        if (n >= 4 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F') return "gif";
        if (n >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') return "webp";
        if (n >= 12 && b[4] == 'f' && b[5] == 't' && b[6] == 'y' && b[7] == 'p') return "avif";
        if (n >= 2 && b[0] == 'B' && b[1] == 'M') return "bmp";
        return null;
    }

    /** Fetches one page into a file; returns its extension, or null on failure. */
    private String fetch(String u, String page, String ua, File out) {
        for (int attempt = 0; attempt < 3 && !stop; attempt++) {
            HttpURLConnection c = null;
            try {
                InputStream in;
                if (u.startsWith("data:")) {
                    int comma = u.indexOf(',');
                    byte[] d = u.substring(0, comma).contains(";base64") ? Base64.decode(u.substring(comma + 1), Base64.DEFAULT) : java.net.URLDecoder.decode(u.substring(comma + 1), "ISO-8859-1").getBytes("ISO-8859-1");
                    in = new ByteArrayInputStream(d);
                } else {
                    c = (HttpURLConnection) new URL(u).openConnection();
                    c.setConnectTimeout(15000);
                    c.setReadTimeout(30000);
                    c.setInstanceFollowRedirects(true);
                    c.setRequestProperty("User-Agent", ua);
                    c.setRequestProperty("Accept", "image/avif,image/webp,image/*,*/*;q=0.8");
                    if (page != null && page.startsWith("http")) c.setRequestProperty("Referer", page);
                    String ck = CookieManager.getInstance().getCookie(u);
                    if (ck != null && !ck.isEmpty()) c.setRequestProperty("Cookie", ck);
                    if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
                    in = c.getInputStream();
                }
                String ext = null;
                long total = 0;
                try (OutputStream os = new FileOutputStream(out)) {
                    byte[] buf = new byte[32768];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        if (ext == null) { ext = extOf(buf, n); if (ext == null) throw new IOException("not an image"); }
                        os.write(buf, 0, n);
                        total += n;
                        if (total > 60L * 1024 * 1024) throw new IOException("too large");
                    }
                }
                in.close();
                if (ext != null) return ext;
            } catch (Exception e) {
                dbg.add("COMIC", "page failed (" + e.getMessage() + ")  " + (u.length() > 200 ? u.substring(0, 200) : u));
            } finally { if (c != null) c.disconnect(); }
        }
        return null;
    }

    private void download(ArrayList<String> pages, String name, String folder, String page) {
        busy = true;
        stop = false;
        final int total = pages.size();
        final String ua = web.getSettings().getUserAgentString();
        final File tmp = new File(a.getCacheDir(), "comic_" + System.nanoTime());
        tmp.mkdirs();

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (20 * a.getResources().getDisplayMetrics().density);
        box.setPadding(p, p, p, p / 2);
        final TextView tv = new TextView(a);
        tv.setText("Downloading page 0 of " + total);
        final ProgressBar pb = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(total);
        box.addView(tv);
        box.addView(pb);
        final AlertDialog dlg = new AlertDialog.Builder(a).setTitle("Saving comic").setView(box).setCancelable(false)
            .setNegativeButton("Stop", (d, w) -> stop = true)
            .setNeutralButton("Hide", null).show();

        final AtomicInteger done = new AtomicInteger(), failed = new AtomicInteger();
        final String[] exts = new String[total];
        new Thread(() -> {
            ExecutorService pool = Executors.newFixedThreadPool(4);
            for (int i = 0; i < total; i++) {
                final int k = i;
                pool.execute(() -> {
                    if (stop) return;
                    String e = fetch(pages.get(k), page, ua, new File(tmp, k + ".bin"));
                    exts[k] = e;
                    if (e == null) failed.incrementAndGet();
                    final int d = done.incrementAndGet();
                    a.runOnUiThread(() -> { tv.setText("Downloading page " + d + " of " + total); pb.setProgress(d); });
                });
            }
            pool.shutdown();
            try { pool.awaitTermination(2, TimeUnit.HOURS); } catch (InterruptedException ignored) { }

            String msg;
            File dest = null;
            try {
                int ok = total - failed.get();
                if (stop) msg = "Stopped. Nothing was saved.";
                else if (ok <= 0) msg = "None of the pages could be downloaded. The site may block downloads.";
                else {
                    String n = Library.ext(name).equals("cbz") ? name : name + ".cbz";
                    File dir = Library.catDir(a, folder);
                    File part = Library.unique(dir, n + ".pending");
                    int digits = Math.max(3, String.valueOf(total).length());
                    int written = 0;
                    try (ZipOutputStream z = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(part)))) {
                        z.setLevel(0);
                        byte[] buf = new byte[32768];
                        for (int i = 0; i < total; i++) {
                            if (exts[i] == null) continue;
                            z.putNextEntry(new ZipEntry(String.format(java.util.Locale.ROOT, "%0" + digits + "d.%s", i + 1, exts[i])));
                            try (InputStream in = new FileInputStream(new File(tmp, i + ".bin"))) {
                                int r;
                                while ((r = in.read(buf)) > 0) z.write(buf, 0, r);
                            }
                            z.closeEntry();
                            written++;
                        }
                    }
                    dest = Library.unique(dir, n);
                    if (!part.renameTo(dest)) throw new IOException("couldn't finish the file");
                    msg = "Saved “" + dest.getName() + "” (" + written + " pages) to your Library"
                        + (failed.get() > 0 ? ". " + failed.get() + " pages couldn't be downloaded." : "");
                }
            } catch (Exception e) {
                msg = "Couldn't save the comic: " + e.getMessage();
            }
            deleteAll(tmp);
            final String fin = msg;
            busy = false;
            dbg.add("COMIC", fin);
            a.runOnUiThread(() -> {
                try { dlg.dismiss(); } catch (Exception ignored) { }
                Toast.makeText(a, fin, Toast.LENGTH_LONG).show();
            });
        }, "comic-save").start();
    }

    private static void deleteAll(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteAll(k);
        f.delete();
    }
}
