package net.pocket.fmhy;

import android.content.Context;
import java.io.*;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;

/** Cached game lists scraped from multi-game sites, one file per site. */
final class FlashCatalog {
    static final class Entry {
        String url = "", title = "", thumb = "", site = "";
    }

    static String norm(String t) {
        return t == null ? "" : t.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }

    static String normUrl(String u) {
        if (u == null) return "";
        int h = u.indexOf('#');
        if (h >= 0) u = u.substring(0, h);
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u.toLowerCase(Locale.ROOT).replaceFirst("^https?://(www\\.)?", "");
    }

    static File file(Context c, String site) {
        return new File(FlashLib.dir(c), "cat_" + Integer.toHexString(normUrl(site).hashCode()) + ".json");
    }

    static ArrayList<Entry> load(Context c, String site) { return read(file(c, site)); }

    static int count(Context c, String site) { return file(c, site).exists() ? load(c, site).size() : 0; }

    private static ArrayList<Entry> read(File f) {
        ArrayList<Entry> out = new ArrayList<>();
        if (!f.exists()) return out;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
            JSONObject o = new JSONObject(sb.toString());
            String site = o.optString("site");
            JSONArray a = o.optJSONArray("games");
            if (a != null) for (int i = 0; i < a.length(); i++) {
                JSONObject g = a.getJSONObject(i);
                Entry e = new Entry();
                e.url = g.optString("u");
                e.title = g.optString("t");
                e.thumb = g.optString("i");
                e.site = site;
                out.add(e);
            }
        } catch (Exception ignored) { }
        return out;
    }

    static void save(Context c, String site, ArrayList<Entry> list) {
        try {
            JSONObject o = new JSONObject();
            o.put("site", site);
            o.put("ts", System.currentTimeMillis());
            JSONArray a = new JSONArray();
            for (Entry e : list) {
                JSONObject g = new JSONObject();
                g.put("u", e.url);
                g.put("t", e.title);
                g.put("i", e.thumb);
                a.put(g);
            }
            o.put("games", a);
            try (OutputStream out = new FileOutputStream(file(c, site))) { out.write(o.toString().getBytes("UTF-8")); }
        } catch (Exception ignored) { }
    }

    /** Every cached site merged into one list with duplicate titles removed. */
    static ArrayList<Entry> loadAll(Context c, int[] siteCount) {
        ArrayList<Entry> out = new ArrayList<>();
        HashMap<String, Entry> byTitle = new HashMap<>();
        File[] fs = FlashLib.dir(c).listFiles((d, n) -> n.startsWith("cat_") && n.endsWith(".json"));
        int sites = 0;
        if (fs != null) for (File f : fs) {
            ArrayList<Entry> l = read(f);
            if (l.isEmpty()) continue;
            sites++;
            for (Entry e : l) {
                String k = norm(e.title);
                Entry have = k.isEmpty() ? null : byTitle.get(k);
                if (have == null) { out.add(e); if (!k.isEmpty()) byTitle.put(k, e); }
                else if (have.thumb.isEmpty() && !e.thumb.isEmpty()) have.thumb = e.thumb;
            }
        }
        if (siteCount != null && siteCount.length > 0) siteCount[0] = sites;
        Collections.sort(out, (a, b) -> a.title.compareToIgnoreCase(b.title));
        return out;
    }
}
