package net.pocket.fmhy;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

/**
 * Checks whether a game is already in the Flashpoint archive, and hands games to ARMFlash
 * (a separate Flashpoint player app) through its armflash://play/<id> link.
 */
final class Flashpoint {
    static final String PKG = "com.armsx.flasharm";
    static final String RELEASES = "https://github.com/jpolo1224/ARMFlash/releases";
    static final String FPFSS = "https://fpfss.flashpointarchive.org";

    static final class Hit {
        String id = "", title = "", platform = "", developer = "", source = "";
        int score;
        String line() {
            StringBuilder sb = new StringBuilder(title);
            String extra = (platform.isEmpty() ? "" : platform) + (developer.isEmpty() ? "" : (platform.isEmpty() ? "" : " · ") + developer);
            if (!extra.isEmpty()) sb.append("\n").append(extra);
            return sb.toString();
        }
    }

    static boolean enabled(Context c) { return c.getSharedPreferences("pocket", 0).getBoolean("fpCheck", true); }

    static boolean installed(Context c) {
        try { c.getPackageManager().getPackageInfo(PKG, 0); return true; } catch (Exception e) { return false; }
    }

    static String norm(String t) {
        if (t == null) return "";
        return t.toLowerCase(Locale.ROOT).replaceAll("^the\\s+", "").replaceAll("[^\\p{L}\\p{N}]", "");
    }

    /** Turns a page title like "Idle Frontier – Play Free Online | Kongregate" into "Idle Frontier". */
    static String cleanTitle(String t) {
        if (t == null) return "";
        String s = t.split("\\s[|·•]\\s|\\s[-–—]\\s")[0];
        s = s.replaceAll("(?i)\\b(play|free|online|unblocked|flash game|game)\\b.*$", "").trim();
        if (s.length() < 2) s = t.split("\\s[|·•]\\s")[0].trim();
        return s;
    }

    static String keyOf(String url) {
        if (url == null || url.isEmpty()) return "";
        try {
            Uri u = Uri.parse(url.startsWith("http") ? url : "https://" + url);
            String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT).replaceFirst("^www\\.", "");
            String last = u.getLastPathSegment() == null ? "" : u.getLastPathSegment().toLowerCase(Locale.ROOT).replaceAll("\\.(swf|html?|php)$", "");
            String core = host.contains(".") ? host.substring(0, host.lastIndexOf('.')) : host;
            if (core.contains(".")) core = core.substring(core.lastIndexOf('.') + 1);
            return core + "/" + last;
        } catch (Exception e) { return ""; }
    }

    static final Set<String> STOP = new HashSet<>(Arrays.asList("the", "a", "an", "of", "and", "game", "games", "flash", "online", "free", "play",
        "version", "fan", "edition", "remake", "html5", "unblocked", "full", "demo", "v1", "v2"));

    static ArrayList<String> words(String t) {
        ArrayList<String> out = new ArrayList<>();
        if (t == null) return out;
        for (String w : t.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) if ((w.length() >= 2 || (w.length() == 1 && Character.isDigit(w.charAt(0)))) && !STOP.contains(w) && !out.contains(w)) out.add(w);
        return out;
    }

    /** How sure we are that a Flashpoint entry is this game: 100 same title, 95 same address, lower for close titles, 0 no match. */
    static int score(Hit h, String title, Set<String> keys) {
        String a = norm(title), b = norm(h.title);
        if (!a.isEmpty() && a.equals(b)) return 100;
        if (!h.source.isEmpty()) for (String part : h.source.split("[\\s;,]+")) if (keys.contains(keyOf(part))) return 95;
        ArrayList<String> wa = words(title), wb = words(h.title);
        if (wa.isEmpty() || wb.isEmpty()) return 0;
        String sa = String.join("", wa), sb = String.join("", wb);
        if (sa.equals(sb)) return 90;
        if (Math.min(sa.length(), sb.length()) >= 5 && Math.min(sa.length(), sb.length()) >= 0.75 * Math.max(sa.length(), sb.length()) && (sa.contains(sb) || sb.contains(sa))) return 75;
        int common = 0;
        for (String w : wa) if (wb.contains(w)) common++;
        if (common == wa.size()) return 65;
        double j = common / (double) (wa.size() + wb.size() - common);
        return j >= 0.5 ? 45 : 0;
    }

    // ------------------------------------------------------------------ offline index

    /**
     * The game list ships in the app (assets/flashpoint/index.tsv.gz, made at build time from Flashpoint's
     * public list) as lines of: id, title, alternate titles, platform, address keys. Games added or changed
     * since then are fetched at most once a day into delta.tsv, which overrides the bundled list.
     */
    static String assetDate(Context c) {
        try (InputStream in = c.getAssets().open("flashpoint/index_date.txt")) { return new String(Pages.readAll(in), "UTF-8").trim(); }
        catch (Exception e) { return ""; }
    }

    /** The bundled game list. The build unpacks .gz assets, so it is usually index.tsv; index.tsv.gz is read if present. */
    static InputStream openIndex(Context c) throws java.io.IOException {
        try { return c.getAssets().open("flashpoint/index.tsv"); }
        catch (java.io.IOException e) { return new java.util.zip.GZIPInputStream(c.getAssets().open("flashpoint/index.tsv.gz"), 65536); }
    }

    static boolean hasIndex(Context c) { return !assetDate(c).isEmpty() || deltaFile(c).exists(); }

    static File deltaFile(Context c) { return new File(c.getFilesDir(), "flashpoint_delta.tsv"); }

    static int count(Context c) {
        int n = 0;
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(openIndex(c), "UTF-8"))) {
            while (r.readLine() != null) n++;
        } catch (Exception ignored) { }
        return n;
    }

    static LinkedHashMap<String, String> readDelta(Context c) {
        LinkedHashMap<String, String> m = new LinkedHashMap<>();
        File f = deltaFile(c);
        if (!f.exists()) return m;
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(new java.io.FileInputStream(f), "UTF-8"))) {
            String line;
            while ((line = r.readLine()) != null) { int t = line.indexOf('\t'); if (t > 0) m.put(line.substring(0, t), line); }
        } catch (Exception ignored) { }
        return m;
    }

    static final Object SYNC = new Object();

    /** Fetches games added or changed since the last update (at most once a day; a few small pages). */
    static void syncIfDue(Context c) {
        android.content.SharedPreferences sp = c.getSharedPreferences("pocket", 0);
        if (System.currentTimeMillis() - sp.getLong("fpSyncedAt", 0) < 24L * 3600 * 1000) return;
        new Thread(() -> {
            synchronized (SYNC) {
                try {
                    String after = sp.getString("fpDeltaDate", "");
                    if (after.isEmpty()) after = assetDate(c);
                    if (after.isEmpty()) return;
                    java.text.SimpleDateFormat iso = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT);
                    iso.setTimeZone(TimeZone.getTimeZone("UTC"));
                    String before = iso.format(new Date());
                    LinkedHashMap<String, String> delta = readDelta(c);
                    String afterId = "";
                    for (int page = 0; page < 40; page++) {
                        JSONObject o = getJson(FPFSS + "/api/games?after=" + Uri.encode(after) + "&before=" + Uri.encode(before) + "&afterId=" + Uri.encode(afterId));
                        JSONArray a = o.optJSONArray("games");
                        if (a == null || a.length() == 0) break;
                        for (int i = 0; i < a.length(); i++) {
                            JSONObject g = a.getJSONObject(i);
                            String id = g.optString("id");
                            if (id.isEmpty()) continue;
                            if (g.optBoolean("Deleted")) { delta.put(id, id + "\t\t\t\u0001"); continue; }
                            StringBuilder keys = new StringBuilder();
                            for (String part : g.optString("source").split("[\\s;,]+")) { String k = keyOf(part); if (k.length() > 3) keys.append(keys.length() > 0 ? " " : "").append(k); }
                            delta.put(id, id + "\t" + tsv(g.optString("title")) + "\t" + tsv(g.optString("alternate_titles")) + "\t" + tsv(g.optString("platform_name")) + "\t" + keys);
                        }
                        afterId = a.getJSONObject(a.length() - 1).optString("id");
                    }
                    File tmp = new File(c.getFilesDir(), "flashpoint_delta.tmp");
                    try (java.io.Writer w = new java.io.OutputStreamWriter(new java.io.FileOutputStream(tmp), "UTF-8")) { for (String l : delta.values()) w.write(l + "\n"); }
                    if (!tmp.renameTo(deltaFile(c))) { deltaFile(c).delete(); tmp.renameTo(deltaFile(c)); }
                    sp.edit().putLong("fpSyncedAt", System.currentTimeMillis()).putString("fpDeltaDate", before).apply();
                } catch (Exception ignored) { }
            }
        }).start();
    }

    static String tsv(String s) { return s == null ? "" : s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim(); }

    static JSONObject getJson(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(60000);
        c.setRequestProperty("User-Agent", "FMHYPocket");
        try (InputStream in = c.getInputStream()) { return new JSONObject(new String(Pages.readAll(in), "UTF-8")); }
        finally { c.disconnect(); }
    }

    static Hit hitOf(String[] f) {
        Hit h = new Hit();
        h.id = f[0];
        h.title = f.length > 1 ? f[1] : "";
        h.platform = f.length > 3 ? f[3] : "";
        return h;
    }

    /** Best score of an index line against the wanted titles and addresses. */
    static int scoreLine(String[] f, ArrayList<String> titles, Set<String> keys) {
        int best = 0;
        if (f.length > 4 && !keys.isEmpty()) for (String k : f[4].split(" ")) if (keys.contains(k)) best = 95;
        ArrayList<String> names = new ArrayList<>();
        if (f.length > 1 && !f[1].isEmpty()) names.add(f[1]);
        if (f.length > 2 && !f[2].isEmpty()) for (String alt : f[2].split(";")) if (!alt.trim().isEmpty()) names.add(alt.trim());
        for (String n : names) for (String t : titles) {
            Hit h = new Hit();
            h.title = n;
            best = Math.max(best, score(h, t, Collections.<String>emptySet()));
        }
        return best;
    }

    interface LineFn { void on(String line); }

    /** Flashpoint entries that are (or may be) this game, best first, searched offline. */
    static ArrayList<Hit> find(Context c, String title, String... urls) {
        ArrayList<String> titles = new ArrayList<>();
        String t = cleanTitle(title);
        if (t.length() >= 2) titles.add(t);
        HashSet<String> keys = new HashSet<>();
        for (String u : urls) {
            if (u == null || u.isEmpty()) continue;
            String k = keyOf(u);
            if (k.length() > 3 && !k.endsWith("/")) keys.add(k);
            if (u.toLowerCase(Locale.ROOT).contains(".swf")) { String n = FlashLib.titleFromUrl(u); if (n.length() >= 3 && !titles.contains(n)) titles.add(n); }
        }
        // Quick filter: a line is scored only if its titles contain a distinctive word, or it shares an address.
        HashSet<String> needles = new HashSet<>();
        for (String tt : titles) {
            String longest = "";
            for (String w : words(tt)) if (w.length() > longest.length()) longest = w;
            if (longest.length() >= 3) needles.add(longest);
        }
        HashSet<String> keyLasts = new HashSet<>();
        for (String k : keys) keyLasts.add(k.substring(k.indexOf('/') + 1));
        boolean scanAll = needles.isEmpty();

        LinkedHashMap<String, String> delta = readDelta(c);
        HashMap<String, Integer> best = new HashMap<>();
        HashMap<String, Hit> hits = new HashMap<>();
        LineFn consider = line -> {
            String low = line.toLowerCase(Locale.ROOT);
            boolean maybe = scanAll;
            if (!maybe) for (String n : needles) if (low.contains(n)) { maybe = true; break; }
            if (!maybe) for (String kl : keyLasts) if (!kl.isEmpty() && low.contains(kl)) { maybe = true; break; }
            if (!maybe) return;
            String[] f = line.split("\t", -1);
            if (f.length > 3 && f[3].equals("\u0001")) return;
            int sc = scoreLine(f, titles, keys);
            if (sc <= 0) return;
            Integer old = best.get(f[0]);
            if (old == null || sc > old) { best.put(f[0], sc); hits.put(f[0], hitOf(f)); }
        };
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(openIndex(c), "UTF-8"), 65536)) {
            String line;
            while ((line = r.readLine()) != null) {
                int tab = line.indexOf('\t');
                if (tab > 0 && delta.containsKey(line.substring(0, tab))) continue;
                consider.on(line);
            }
        } catch (Exception ignored) { }
        for (String line : delta.values()) consider.on(line);
        ArrayList<Hit> out = new ArrayList<>(hits.values());
        for (Hit h : out) h.score = best.get(h.id);
        Collections.sort(out, (x, y) -> y.score != x.score ? y.score - x.score : x.title.length() - y.title.length());
        // Only speak up for a strong match; then list it with others nearly as good.
        if (out.isEmpty() || out.get(0).score < 75) return new ArrayList<>();
        int floor = Math.max(45, out.get(0).score - 30);
        for (int i = out.size() - 1; i >= 0; i--) if (out.get(i).score < floor) out.remove(i);
        while (out.size() > 8) out.remove(out.size() - 1);
        return out;
    }

    static void play(Activity a, String id) {
        try { a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("armflash://play/" + id))); }
        catch (ActivityNotFoundException e) { offerInstall(a); }
    }

    static void offerInstall(Activity a) {
        new AlertDialog.Builder(a).setTitle("ARMFlash isn't installed")
            .setMessage("ARMFlash is a free app that plays the Flashpoint archive (Flash, HTML5, Shockwave, Java) on Android. Get it from its GitHub releases page, then come back.")
            .setPositiveButton("Get ARMFlash", (d, w) -> {
                try { a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(RELEASES))); } catch (Exception ignored) { }
            }).setNegativeButton("Close", null).show();
    }

    /** Sends a saved .swf to ARMFlash, which adds it to its own My Games. */
    static void sendSwf(Activity a, File swf, String title) {
        if (!installed(a)) { offerInstall(a); return; }
        try {
            File named = new File(a.getCacheDir(), "share");
            named.mkdirs();
            File copy = new File(named, Library.clean(title) + ".swf");
            try (InputStream in = new java.io.FileInputStream(swf); java.io.OutputStream o = new java.io.FileOutputStream(copy)) {
                byte[] b = new byte[16384]; int n; while ((n = in.read(b)) != -1) o.write(b, 0, n);
            }
            Uri u = androidx.core.content.FileProvider.getUriForFile(a, a.getPackageName() + ".files", copy);
            Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(u, "application/x-shockwave-flash").setPackage(PKG).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            a.startActivity(i);
        } catch (Exception e) { android.widget.Toast.makeText(a, "Could not open in ARMFlash: " + e.getMessage(), android.widget.Toast.LENGTH_LONG).show(); }
    }

    /**
     * Before saving a game, looks it up in Flashpoint. If it's there, offers to play it in ARMFlash
     * instead; otherwise (or if the lookup fails, or the check is off) just carries on with proceed.
     */
    static void check(Activity a, String title, String[] urls, Runnable proceed) {
        if (!enabled(a) || !hasIndex(a)) { proceed.run(); return; }
        syncIfDue(a);
        final boolean[] done = {false};
        final AlertDialog wait = new AlertDialog.Builder(a).setMessage("Checking whether this game is in Flashpoint…")
            .setNegativeButton("Skip", (d, w) -> { if (!done[0]) { done[0] = true; proceed.run(); } }).setCancelable(false).show();
        final Handler ui = new Handler(Looper.getMainLooper());
        ui.postDelayed(() -> { if (!done[0]) { done[0] = true; try { wait.dismiss(); } catch (Exception ignored) { } proceed.run(); } }, 12000);
        new Thread(() -> {
            ArrayList<Hit> hits = find(a, title, urls);
            ui.post(() -> {
                if (done[0] || a.isFinishing()) return;
                done[0] = true;
                try { wait.dismiss(); } catch (Exception ignored) { }
                if (hits.isEmpty()) { proceed.run(); return; }
                offer(a, hits, proceed);
            });
        }).start();
    }

    static void offer(Activity a, ArrayList<Hit> hits, Runnable proceed) {
        boolean has = installed(a);
        Hit h = hits.get(0);
        boolean sure = h.score >= 90;
        if (sure && hits.size() == 1) {
            String msg = "“" + h.title + "”" + (h.platform.isEmpty() ? "" : " (" + h.platform + ")")
                + " is in the Flashpoint archive. ARMFlash plays it with all its files, which usually works better than saving the game here."
                + (has ? "" : "\n\nARMFlash isn't installed yet.");
            AlertDialog.Builder b = new AlertDialog.Builder(a).setTitle("Already in Flashpoint").setMessage(msg)
                .setNeutralButton("Save here anyway", (d, w) -> proceed.run())
                .setNegativeButton("Cancel", null);
            if (has) b.setPositiveButton("Play in ARMFlash", (d, w) -> play(a, h.id));
            else b.setPositiveButton("Get ARMFlash", (d, w) -> offerInstall(a));
            b.show();
            return;
        }
        String[] lines = new String[hits.size()];
        for (int i = 0; i < lines.length; i++) lines[i] = hits.get(i).line();
        new AlertDialog.Builder(a).setTitle(sure ? "In Flashpoint · tap one to play in ARMFlash" : "Possibly in Flashpoint · tap one to play in ARMFlash")
            .setItems(lines, (d, k) -> { if (has) play(a, hits.get(k).id); else offerInstall(a); })
            .setNeutralButton("Save here anyway", (d, w) -> proceed.run())
            .setNegativeButton("Cancel", null).show();
    }
}
