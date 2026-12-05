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
    static final String API = "https://db-api.unstable.life/search";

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

    static final HashMap<String, ArrayList<Hit>> CACHE = new HashMap<>();

    static ArrayList<Hit> search(String q) throws Exception {
        synchronized (CACHE) { if (CACHE.containsKey(q)) return CACHE.get(q); }
        String url = API + "?smartSearch=" + Uri.encode(q) + "&filter=true&limit=25&fields=id,title,platform,developer,source";
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(6000);
        c.setReadTimeout(8000);
        c.setRequestProperty("Accept", "application/json");
        c.setRequestProperty("User-Agent", "FMHYPocket");
        ArrayList<Hit> out = new ArrayList<>();
        try (InputStream in = c.getInputStream()) {
            Object v = new JSONTokener(new String(Pages.readAll(in), "UTF-8")).nextValue();
            JSONArray a = v instanceof JSONArray ? (JSONArray) v : null;
            if (a == null && v instanceof JSONObject) {
                JSONObject o = (JSONObject) v;
                for (String k : new String[]{"games", "results", "data"}) if (o.optJSONArray(k) != null) { a = o.optJSONArray(k); break; }
            }
            if (a != null) for (int i = 0; i < a.length(); i++) {
                JSONObject g = a.optJSONObject(i);
                if (g == null) continue;
                Hit h = new Hit();
                h.id = g.optString("id");
                h.title = g.optString("title");
                h.platform = g.optString("platform", g.optString("platformName"));
                h.developer = g.optString("developer");
                h.source = g.optString("source");
                if (h.id.length() >= 36) out.add(h);
            }
        } finally { c.disconnect(); }
        synchronized (CACHE) { CACHE.put(q, out); }
        return out;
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
        if (Math.min(sa.length(), sb.length()) >= 5 && (sa.contains(sb) || sb.contains(sa))) return 75;
        int common = 0;
        for (String w : wa) if (wb.contains(w)) common++;
        if (common == wa.size()) return 65;
        double j = common / (double) (wa.size() + wb.size() - common);
        return j >= 0.5 ? 45 : 0;
    }

    /** Flashpoint entries that are (or may be) this game, best first: exact title or address, then close titles. */
    static ArrayList<Hit> find(String title, String... urls) {
        LinkedHashSet<String> queries = new LinkedHashSet<>();
        String t = cleanTitle(title);
        if (t.length() >= 2) {
            queries.add(t);
            String noThe = t.replaceFirst("(?i)^the\\s+", "");
            if (!noThe.equals(t)) queries.add(noThe);
            ArrayList<String> w = words(t);
            if (w.size() >= 2) queries.add(String.join(" ", w));
        }
        HashSet<String> keys = new HashSet<>();
        for (String u : urls) {
            if (u == null || u.isEmpty()) continue;
            String k = keyOf(u);
            if (k.length() > 3) keys.add(k);
            if (u.toLowerCase(Locale.ROOT).contains(".swf")) { String n = FlashLib.titleFromUrl(u); if (n.length() >= 3) queries.add(n); }
        }
        HashMap<String, Integer> best = new HashMap<>();
        LinkedHashMap<String, Hit> all = new LinkedHashMap<>();
        for (String q : queries) {
            try {
                for (Hit h : search(q)) {
                    int sc = Math.max(score(h, t, keys), score(h, q, keys));
                    if (sc <= 0) continue;
                    Integer old = best.get(h.id);
                    if (old == null || sc > old) { best.put(h.id, sc); all.put(h.id, h); }
                }
            } catch (Exception ignored) { }
        }
        ArrayList<Hit> out = new ArrayList<>(all.values());
        Collections.sort(out, (x, y) -> best.get(y.id) - best.get(x.id));
        for (Hit h : out) h.score = best.get(h.id);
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
        if (!enabled(a)) { proceed.run(); return; }
        final boolean[] done = {false};
        final AlertDialog wait = new AlertDialog.Builder(a).setMessage("Checking whether this game is in Flashpoint…")
            .setNegativeButton("Skip", (d, w) -> { if (!done[0]) { done[0] = true; proceed.run(); } }).setCancelable(false).show();
        final Handler ui = new Handler(Looper.getMainLooper());
        ui.postDelayed(() -> { if (!done[0]) { done[0] = true; try { wait.dismiss(); } catch (Exception ignored) { } proceed.run(); } }, 12000);
        new Thread(() -> {
            ArrayList<Hit> hits = find(title, urls);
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
