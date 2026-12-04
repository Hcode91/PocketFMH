package net.pocket.fmhy;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;

/** Fetches the FMHY wiki pages, parses them into Category > Section > links, and caches them as plain text. */
final class Directory {
    static final String BASE = "https://raw.githubusercontent.com/fmhy/edit/main/docs/";

    /** {file name, title shown on fmhy.net, sidebar group}. Order matches the fmhy.net sidebar. */
    static final String[][] PAGES = {
        {"privacy", "Adblocking / Privacy", "Wiki"},
        {"ai", "Artificial Intelligence", "Wiki"},
        {"video", "Movies / TV / Anime", "Wiki"},
        {"audio", "Music / Podcasts / Radio", "Wiki"},
        {"gaming", "Gaming / Emulation", "Wiki"},
        {"reading", "Books / Comics / Manga", "Wiki"},
        {"downloading", "Downloading", "Wiki"},
        {"torrenting", "Torrenting", "Wiki"},
        {"educational", "Educational", "Wiki"},
        {"mobile", "Android / iOS", "Wiki"},
        {"linux-macos", "Linux / macOS", "Wiki"},
        {"non-english", "Non-English", "Wiki"},
        {"misc", "Miscellaneous", "Wiki"},
        {"system-tools", "System Tools", "Tools"},
        {"file-tools", "File Tools", "Tools"},
        {"internet-tools", "Internet Tools", "Tools"},
        {"social-media-tools", "Social Media Tools", "Tools"},
        {"text-tools", "Text Tools", "Tools"},
        {"gaming-tools", "Gaming Tools", "Tools"},
        {"image-tools", "Image Tools", "Tools"},
        {"video-tools", "Video Tools", "Tools"},
        {"developer-tools", "Developer Tools", "Tools"},
        {"storage", "Storage", "More"},
    };

    static final class Link {
        final String label, url;
        Link(String label, String url) { this.label = label; this.url = url; }
    }

    static final class Item {
        String name = "", desc = "", group = "", catName = "", secName = "";
        boolean starred, note, isNew;
        int warn;               // 0 none, 1 listed as unsafe, 2 listed as not recommended
        String warnReason = "";
        ArrayList<Link> links = new ArrayList<>();
        private String blob;
        String url() { return links.isEmpty() ? "" : links.get(0).url; }
        String blob() {
            if (blob == null) blob = (name + " " + desc + " " + group + " " + secName + " " + catName + " " + url()).toLowerCase(Locale.ROOT);
            return blob;
        }
    }

    static final class Sec {
        final String name;
        final ArrayList<Item> items = new ArrayList<>();
        int count;
        Sec(String name) { this.name = name; }
    }

    static final class Cat {
        final String name, kind;
        final ArrayList<Sec> secs = new ArrayList<>();
        Cat(String name, String kind) { this.name = name; this.kind = kind; }
        int count() { int n = 0; for (Sec s : secs) n += s.count; return n; }
    }

    private static final HashMap<String, String> ICONS = new HashMap<>();
    static {
        String[][] a = {{"Adblocking / Privacy", "\uD83D\uDEE1\uFE0F"}, {"Artificial Intelligence", "\uD83E\uDD16"}, {"Movies / TV / Anime", "\uD83C\uDFAC"},
            {"Music / Podcasts / Radio", "\uD83C\uDFB5"}, {"Gaming / Emulation", "\uD83C\uDFAE"}, {"Books / Comics / Manga", "\uD83D\uDCDA"},
            {"Downloading", "\u2B07\uFE0F"}, {"Torrenting", "\uD83E\uDDF2"}, {"Educational", "\uD83C\uDF93"}, {"Android / iOS", "\uD83D\uDCF1"},
            {"Linux / macOS", "\uD83D\uDC27"}, {"Non-English", "\uD83C\uDF0D"}, {"Miscellaneous", "\u2728"}, {"System Tools", "\uD83D\uDDA5\uFE0F"},
            {"File Tools", "\uD83D\uDCC1"}, {"Internet Tools", "\uD83C\uDF10"}, {"Social Media Tools", "\uD83D\uDCAC"}, {"Text Tools", "\uD83D\uDCDD"},
            {"Gaming Tools", "\uD83D\uDD79\uFE0F"}, {"Image Tools", "\uD83D\uDDBC\uFE0F"}, {"Video Tools", "\uD83D\uDCF9"}, {"Developer Tools", "\uD83D\uDEE0\uFE0F"},
            {"Storage", "\uD83D\uDCBE"}};
        for (String[] x : a) ICONS.put(x[0], x[1]);
    }
    static String icon(String catName) { String i = ICONS.get(catName); return i == null ? "\uD83D\uDD17" : i; }

    static HashSet<String> urls(List<Cat> cats) {
        HashSet<String> h = new HashSet<>();
        for (Cat c : cats) for (Sec s : c.secs) for (Item i : s.items) if (!i.note) h.add(i.url());
        return h;
    }

    static int total(List<Cat> cats) { int n = 0; for (Cat c : cats) n += c.count(); return n; }

    static Item simple(String name, String url, String desc) {
        Item i = new Item();
        i.name = name; i.desc = desc;
        i.links.add(new Link(name, url));
        return i;
    }

    // ---------------------------------------------------------------- parsing

    private static final Pattern LINK = Pattern.compile("\\[([^\\]]*)\\]\\((https?://[^\\s()]+(?:\\([^\\s()]*\\)[^\\s()]*)*)\\)");
    private static final Pattern NOTE = Pattern.compile("^\\*\\*(Note|Warning|Tip|Important|Info)\\b.*", Pattern.CASE_INSENSITIVE);

    static String clean(String s) {
        return s.replaceAll("[⁠​‍﻿]", "").replace("**", "").replace("`", "")
                .replace("&amp;", "&").replaceAll("\\s+", " ").trim();
    }

    /** Heading text without the leading arrow marker, markdown links or emphasis. */
    static String heading(String h) {
        Matcher m = LINK.matcher(h);
        StringBuilder sb = new StringBuilder();
        int last = 0;
        while (m.find()) { sb.append(h, last, m.start()).append(m.group(1)); last = m.end(); }
        sb.append(h.substring(last));
        return clean(sb.toString().replaceAll("^[►▷▶▸\\s]+", ""));
    }

    private static String plain(String s) {
        Matcher m = LINK.matcher(s);
        StringBuilder sb = new StringBuilder();
        int last = 0;
        while (m.find()) { sb.append(s, last, m.start()).append(m.group(1)); last = m.end(); }
        sb.append(s.substring(last));
        return clean(sb.toString());
    }

    /** Parses one bullet (text after "* "). Returns null for cross-references that only point to another wiki section. */
    static Item bullet(String body) {
        String b = body.trim();
        if (b.startsWith("↪")) return null;
        boolean star = false;
        for (boolean again = true; again; ) {
            again = false;
            if (b.startsWith("⭐")) { star = true; again = true; b = b.substring(1); }
            else if (b.startsWith("🌐")) { again = true; b = b.substring(2); }
            else if (b.startsWith("️") || b.startsWith("‍")) { again = true; b = b.substring(1); }
            b = b.trim();
        }
        Item it = new Item();
        it.starred = star;
        Matcher m = LINK.matcher(b);
        if (NOTE.matcher(b).matches() || !m.find()) {
            it.note = true;
            it.name = plain(b);
            return it.name.isEmpty() ? null : it;
        }
        int firstEnd = m.end();
        m.reset();
        HashSet<String> seen = new HashSet<>();
        while (m.find()) {
            String url = m.group(2);
            boolean wiki = url.contains("reddit.com/r/FREEMEDIAHECKYEAH/wiki");
            if (!seen.add(url) || (wiki && !it.links.isEmpty())) continue;
            it.links.add(new Link(clean(m.group(1)), url));
        }
        it.name = it.links.get(0).label;
        if (it.name.isEmpty()) {
            try { it.name = new URL(it.links.get(0).url).getHost().replaceFirst("^www\\.", ""); } catch (Exception e) { it.name = it.links.get(0).url; }
        }
        String rest = b.substring(firstEnd);
        Matcher r = LINK.matcher(rest);
        StringBuilder sb = new StringBuilder();
        int last = 0;
        while (r.find()) { sb.append(rest, last, r.start()).append(r.group(1).replace(" - ", " – ")); last = r.end(); }
        sb.append(rest.substring(last));
        String t = sb.toString();
        int k = t.indexOf(" - ");
        if (k >= 0) {
            String d = clean(t.substring(k + 3));
            it.desc = d.length() > 240 ? d.substring(0, 240) : d;
        }
        return it;
    }

    static void parsePage(String md, Cat cat) {
        Sec sec = null;
        String h2 = "", group = "";
        boolean seenH1 = false;
        for (String line : md.split("\n")) {
            if (line.startsWith("# ")) {
                seenH1 = true;
                sec = new Sec(heading(line.substring(2)));
                cat.secs.add(sec);
                h2 = ""; group = "";
            } else if (line.startsWith("## ")) {
                h2 = heading(line.substring(3));
                group = h2;
                if (!seenH1) { sec = new Sec(h2); cat.secs.add(sec); }
            } else if (line.startsWith("### ")) {
                String h3 = heading(line.substring(4));
                group = h2.isEmpty() ? h3 : h2 + " › " + h3;
                if (sec == null) { sec = new Sec(h3); cat.secs.add(sec); }
            } else if (sec != null && (line.startsWith("* ") || line.startsWith("- "))) {
                Item it = bullet(line.substring(2));
                if (it == null) continue;
                it.group = group.equals(sec.name) ? "" : group;
                it.catName = cat.name;
                it.secName = sec.name;
                sec.items.add(it);
            }
        }
        for (Iterator<Sec> i = cat.secs.iterator(); i.hasNext(); ) {
            Sec s = i.next();
            int n = 0;
            for (Item it : s.items) if (!it.note) n++;
            s.count = n;
            if (n == 0) i.remove();
        }
    }

    // ---------------------------------------------------------------- network

    static String download(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setRequestProperty("User-Agent", "FMHY-Pocket/0.2");
        try {
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                    if (out.size() > 8000000) throw new IOException("Response too large");
                }
            }
            return out.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }

    /** Downloads every page (a few at a time) and parses them in sidebar order. Pages that fail are skipped. */
    static ArrayList<Cat> fetch() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            ArrayList<Callable<String>> jobs = new ArrayList<>();
            for (String[] p : PAGES) {
                final String file = p[0];
                jobs.add(() -> {
                    try { return download(BASE + file + ".md"); }
                    catch (IOException first) { return download(BASE + file + ".md"); }
                });
            }
            ArrayList<Cat> cats = new ArrayList<>();
            List<Future<String>> res = pool.invokeAll(jobs);
            for (int i = 0; i < PAGES.length; i++) {
                String md;
                try { md = res.get(i).get(); } catch (ExecutionException e) { continue; }
                Cat c = new Cat(PAGES[i][1], PAGES[i][2]);
                parsePage(md, c);
                if (!c.secs.isEmpty()) cats.add(c);
            }
            if (cats.size() < 5 || total(cats) < 500) throw new IOException("Unrecognised directory format");
            return cats;
        } finally {
            pool.shutdownNow();
        }
    }

    // ---------------------------------------------------------------- cache

    private static String f(String s) { return s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' '); }

    static void write(List<Cat> cats, File file) throws IOException {
        File tmp = new File(file.getPath() + ".tmp");
        try (Writer w = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(tmp), "UTF-8"), 65536)) {
            for (Cat c : cats) {
                w.write("C\t" + f(c.name) + "\t" + f(c.kind) + "\n");
                for (Sec s : c.secs) {
                    w.write("S\t" + f(s.name) + "\n");
                    for (Item i : s.items) {
                        StringBuilder sb = new StringBuilder("I\t").append(f(i.group)).append('\t').append(i.note ? "n" : i.starred ? "s" : "-")
                                .append('\t').append(f(i.name)).append('\t').append(f(i.desc));
                        for (Link l : i.links) sb.append('\t').append(f(l.label)).append('\t').append(f(l.url));
                        w.write(sb.append('\n').toString());
                    }
                }
            }
        }
        if (!tmp.renameTo(file)) {
            file.delete();
            if (!tmp.renameTo(file)) throw new IOException("Could not save cache");
        }
    }

    static ArrayList<Cat> read(File file) throws IOException {
        ArrayList<Cat> cats = new ArrayList<>();
        Cat cat = null;
        Sec sec = null;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(file), "UTF-8"), 65536)) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.split("\t", -1);
                if (p[0].equals("C") && p.length >= 3) { cat = new Cat(p[1], p[2]); cats.add(cat); sec = null; }
                else if (p[0].equals("S") && cat != null) { sec = new Sec(p[1]); cat.secs.add(sec); }
                else if (p[0].equals("I") && sec != null && p.length >= 5) {
                    Item i = new Item();
                    i.group = p[1];
                    i.note = p[2].equals("n");
                    i.starred = p[2].equals("s");
                    i.name = p[3];
                    i.desc = p[4];
                    for (int k = 5; k + 1 < p.length; k += 2) i.links.add(new Link(p[k], p[k + 1]));
                    i.catName = cat.name;
                    i.secName = sec.name;
                    sec.items.add(i);
                    if (!i.note) sec.count++;
                }
            }
        }
        return cats;
    }

    // ---------------------------------------------------------------- unsafe list

    static String norm(String s) { return s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", ""); }

    static String hostCore(String url) {
        try {
            String h = new URL(url).getHost().toLowerCase(Locale.ROOT);
            if (h.startsWith("www.")) h = h.substring(4);
            String[] p = h.split("\\.");
            if (p.length < 2) return norm(h);
            String sld = p[p.length - 2];
            if (p.length >= 3 && p[p.length - 1].length() == 2 && (sld.equals("co") || sld.equals("com") || sld.equals("org") || sld.equals("net") || sld.equals("ac") || sld.equals("gov")))
                sld = p[p.length - 3];
            return norm(sld);
        } catch (Exception e) { return ""; }
    }

    /** Parses FMHY's Unsafe Sites page into name-key -> {level, reason, display name}. */
    static LinkedHashMap<String, String[]> fetchUnsafe() throws IOException {
        String md = download(BASE + "unsafe.md");
        LinkedHashMap<String, String[]> map = new LinkedHashMap<>();
        int level = 1;
        for (String line : md.split("\n")) {
            if (line.startsWith("### ")) { level = line.toLowerCase(Locale.ROOT).contains("not recommended") ? 2 : 1; continue; }
            if (!line.startsWith("* ")) continue;
            String b = line.substring(2).trim().replaceFirst("^(?:\uD83C\uDF10|[\u2B50\uFE0F\\s])+", "");
            if (NOTE.matcher(b).matches()) continue;
            int k = b.indexOf(" - ");
            String namePart = k < 0 ? b : b.substring(0, k);
            if (LINK.matcher(namePart).find()) continue;
            String reason = k < 0 ? "" : plain(b.substring(k + 3));
            if (reason.length() > 160) reason = reason.substring(0, 160);
            namePart = clean(namePart).replaceAll("\\s*\\([^)]*\\)", "");
            for (String n : namePart.split(" / ")) {
                String key = norm(n);
                if (key.length() >= 3 && !map.containsKey(key)) map.put(key, new String[]{String.valueOf(level), reason, n.trim()});
            }
        }
        if (map.size() < 10) throw new IOException("Unrecognised unsafe list");
        return map;
    }

    static void writeUnsafe(Map<String, String[]> map, File file) throws IOException {
        try (Writer w = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(file), "UTF-8"))) {
            for (Map.Entry<String, String[]> e : map.entrySet())
                w.write(f(e.getKey()) + "\t" + e.getValue()[0] + "\t" + f(e.getValue()[1]) + "\t" + f(e.getValue()[2]) + "\n");
        }
    }

    static LinkedHashMap<String, String[]> readUnsafe(File file) {
        LinkedHashMap<String, String[]> map = new LinkedHashMap<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(file), "UTF-8"))) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.split("\t", -1);
                if (p.length >= 4) map.put(p[0], new String[]{p[1], p[2], p[3]});
            }
        } catch (Exception ignored) { }
        return map;
    }

    /** Flags items whose name (or site name) is on FMHY's unsafe / not-recommended list. */
    static void applyUnsafe(List<Cat> cats, Map<String, String[]> map) {
        for (Cat c : cats) for (Sec s : c.secs) for (Item i : s.items) {
            i.warn = 0; i.warnReason = "";
            if (i.note || map.isEmpty()) continue;
            String[] w = map.get(norm(i.name));
            if (w == null && !i.links.isEmpty()) w = map.get(hostCore(i.url()));
            if (w != null) { i.warn = Integer.parseInt(w[0]); i.warnReason = w[2] + (w[1].isEmpty() ? "" : " - " + w[1]); }
        }
    }

    // ---------------------------------------------------------------- link check

    /** Returns "ok", "blocked" (site refuses bots, probably fine), "dead", "error" (server error) or "skip". */
    static String check(String url) {
        if (!url.startsWith("https://")) return "skip";
        String result = "dead";
        for (String method : new String[]{"HEAD", "GET"}) {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(url).openConnection();
                c.setRequestMethod(method);
                c.setInstanceFollowRedirects(true);
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) FMHY-Pocket/0.3");
                c.setRequestProperty("Accept", "*/*");
                int code = c.getResponseCode();
                if (code >= 200 && code < 400) return "ok";
                if (code == 401 || code == 403 || code == 429) result = "blocked";
                else if (code == 404 || code == 410) result = "dead";
                else if (code >= 500) result = "error";
                else result = "dead";
                if (method.equals("HEAD") && (code == 403 || code == 404 || code == 405 || code == 501)) continue;
                return result;
            } catch (IOException e) {
                result = "dead";
                break;
            } finally {
                if (c != null) c.disconnect();
            }
        }
        return result;
    }
}
