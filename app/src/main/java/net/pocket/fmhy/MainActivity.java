package net.pocket.fmhy;

import static net.pocket.fmhy.Rows.*;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import androidx.browser.customtabs.CustomTabColorSchemeParams;
import androidx.browser.customtabs.CustomTabsIntent;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.io.File;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import net.pocket.fmhy.Directory.*;

public class MainActivity extends Activity {
    Ui ui;
    Ui.Theme th;
    String themeName = "Neon", tab = "Home", query = "", status = "Starter directory", checkProgress = "";
    int curCat = -1, curSec = -1, chipsX = 0;
    Item detail;
    boolean picksOnly, hideUnsafe, focusSearch, syncing;
    ArrayList<Cat> cats = new ArrayList<>();
    Set<String> saved = new HashSet<>(), newUrls = new HashSet<>();
    LinkedHashMap<String, String[]> unsafe = new LinkedHashMap<>();
    SharedPreferences prefs, checks;
    File cacheFile, unsafeFile;
    LinearLayout root;
    RecyclerView rv;
    LinearLayoutManager lm;
    Rows.Adapter adapter;
    EditText searchField;
    HorizontalScrollView chipScroll;
    Parcelable listState, pendingRestore;

    // ------------------------------------------------------------------ lifecycle & data

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("pocket", 0);
        checks = getSharedPreferences("checks", 0);
        cacheFile = new File(getFilesDir(), "index2.txt");
        unsafeFile = new File(getFilesDir(), "unsafe.txt");
        themeName = prefs.getString("theme", "Neon");
        saved = new HashSet<>(prefs.getStringSet("saved", new HashSet<>()));
        newUrls = new HashSet<>(prefs.getStringSet("newUrls", new HashSet<>()));
        seed();
        boolean cached = load();
        unsafe = Directory.readUnsafe(unsafeFile);
        applyFlags();
        String wantTab = getIntent().getStringExtra("tab");
        if (wantTab != null) tab = wantTab;
        render();
        boolean stale = cacheFile.exists() && System.currentTimeMillis() - cacheFile.lastModified() > 7L * 24 * 3600 * 1000;
        if (!cached || !unsafeFile.exists() || stale) sync();
    }

    boolean isSeed() { return cats.size() == 1 && cats.get(0).name.equals("Starter picks"); }

    void seed() {
        Cat c = new Cat("Starter picks", "");
        Sec s = new Sec("Starter");
        String[][] d = {
            {"Blender", "https://www.blender.org", "3D creation suite"},
            {"RetroArch", "https://www.retroarch.com", "Emulator frontend"},
            {"F-Droid", "https://f-droid.org", "Open source Android applications"},
            {"Audacity", "https://www.audacityteam.org", "Audio editor"},
            {"Krita", "https://krita.org", "Digital painting"},
            {"Hugging Face", "https://huggingface.co", "AI models and tools"},
            {"FMHY", "https://fmhy.net", "Official resource directory"}};
        for (String[] x : d) {
            Item i = Directory.simple(x[0], x[1], x[2]);
            i.catName = c.name; i.secName = s.name;
            s.items.add(i);
        }
        s.count = s.items.size();
        c.secs.add(s);
        cats = new ArrayList<>(Collections.singletonList(c));
    }

    boolean load() {
        try {
            if (!cacheFile.exists()) return false;
            ArrayList<Cat> list = Directory.read(cacheFile);
            if (list.isEmpty()) return false;
            cats = list;
            status = "Cached directory";
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    void applyFlags() {
        Directory.applyUnsafe(cats, unsafe);
        for (Cat c : cats) for (Sec s : c.secs) for (Item i : s.items) i.isNew = !i.note && newUrls.contains(i.url());
    }

    void sync() {
        if (syncing) return;
        syncing = true;
        status = "Updating directory…";
        rebuildIfReady();
        final ArrayList<Cat> old = cats;
        final boolean oldReal = !isSeed();
        new Thread(() -> {
            try {
                ArrayList<Cat> list = Directory.fetch();
                Directory.write(list, cacheFile);
                LinkedHashMap<String, String[]> u = null;
                try { u = Directory.fetchUnsafe(); Directory.writeUnsafe(u, unsafeFile); } catch (Exception ignored) { }
                LinkedHashSet<String> added = new LinkedHashSet<>();
                if (oldReal) {
                    HashSet<String> before = Directory.urls(old);
                    for (Cat c : list) for (Sec s : c.secs) for (Item i : s.items)
                        if (!i.note && !before.contains(i.url()) && added.size() < 300) added.add(i.url());
                }
                final LinkedHashMap<String, String[]> fu = u;
                runOnUiThread(() -> {
                    cats = list;
                    if (fu != null) unsafe = fu;
                    long now = System.currentTimeMillis();
                    if (!added.isEmpty()) {
                        newUrls = new HashSet<>(added);
                        prefs.edit().putStringSet("newUrls", new HashSet<>(added)).putLong("newTs", now).apply();
                    } else if (now - prefs.getLong("newTs", 0) > 14L * 24 * 3600 * 1000) {
                        newUrls = new HashSet<>();
                        prefs.edit().remove("newUrls").apply();
                    }
                    applyFlags();
                    curCat = -1; curSec = -1; detail = null;
                    syncing = false;
                    status = "Updated just now";
                    prefs.edit().remove("data").apply();
                    render();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    syncing = false;
                    status = "Update failed • using saved directory";
                    rebuildIfReady();
                });
            }
        }).start();
    }

    // ------------------------------------------------------------------ navigation

    Cat catObj() { return tab.equals("Discover") && curCat >= 0 && curCat < cats.size() ? cats.get(curCat) : null; }
    Sec secObj() { Cat c = catObj(); return c != null && curSec >= 0 && curSec < c.secs.size() ? c.secs.get(curSec) : null; }

    void go(int cat, int sec) {
        curCat = cat; curSec = sec; query = ""; tab = "Discover"; detail = null;
        render();
    }

    void backOne() {
        if (!query.isEmpty()) query = "";
        else if (curSec >= 0) curSec = -1;
        else curCat = -1;
        render();
    }

    void openDetail(Item i) {
        if (detail == null && lm != null) listState = lm.onSaveInstanceState();
        detail = i;
        render();
    }

    void closeDetail() {
        detail = null;
        pendingRestore = listState;
        listState = null;
        render();
    }

    @Override public void onBackPressed() {
        if (detail != null) closeDetail();
        else if (tab.equals("Discover") && (!query.isEmpty() || curCat >= 0)) backOne();
        else super.onBackPressed();
    }

    // ------------------------------------------------------------------ chrome

    ImageView iconButton(int res, int color, Runnable r) {
        ImageView v = ui.icon(res, color, 24);
        v.setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8));
        v.setLayoutParams(new LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)));
        v.setOnClickListener(x -> r.run());
        return v;
    }

    LinearLayout.LayoutParams lp(int w, int h, float weight, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h, weight);
        p.setMargins(ui.dp(l), ui.dp(t), ui.dp(r), ui.dp(b));
        return p;
    }

    TextView chip(String s, boolean on, Runnable r) {
        TextView v = ui.text(s, 13, on ? th.accent : th.fg, true);
        v.setPadding(ui.dp(14), ui.dp(8), ui.dp(14), ui.dp(8));
        v.setBackground(on ? ui.shape(Ui.alpha(th.accent, 0x26), th.accent, 18, 1) : ui.shape(th.panel2, th.stroke, 18, 1));
        v.setOnClickListener(x -> r.run());
        return v;
    }

    void render() {
        th = Ui.theme(themeName);
        ui = new Ui(this, th);
        getWindow().setStatusBarColor(th.bg0);
        getWindow().setNavigationBarColor(th.bg1);
        searchField = null;
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(ui.background());
        setContentView(root);
        if (detail != null) detailBar();
        else if (tab.equals("Home")) homeHeader();
        else if (tab.equals("Discover") || tab.equals("Saved")) topArea();
        else if (tab.equals("Library")) libHeader();
        else { View pad = new View(this); root.addView(pad, new LinearLayout.LayoutParams(1, ui.dp(12))); }
        rv = new RecyclerView(this);
        lm = new LinearLayoutManager(this);
        rv.setLayoutManager(lm);
        rv.setClipToPadding(false);
        rv.setPadding(ui.dp(16), ui.dp(6), ui.dp(16), ui.dp(16));
        adapter = new Rows.Adapter(ui);
        rv.setAdapter(adapter);
        root.addView(rv, new LinearLayout.LayoutParams(-1, 0, 1));
        rebuild();
        if (pendingRestore != null) { lm.onRestoreInstanceState(pendingRestore); pendingRestore = null; }
        nav();
        if (focusSearch && searchField != null) {
            focusSearch = false;
            final EditText e = searchField;
            e.requestFocus();
            e.post(() -> { InputMethodManager m = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE); if (m != null) m.showSoftInput(e, 0); });
        }
    }

    void homeHeader() {
        LinearLayout h = new LinearLayout(this);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(ui.dp(16), ui.dp(14), ui.dp(8), ui.dp(4));
        LinearLayout logo = new LinearLayout(this);
        logo.setGravity(Gravity.CENTER);
        logo.setBackground(ui.shape(th.panel2, th.accent, 12, 1.5f));
        ImageView l = ui.icon(R.drawable.ic_link, th.accent, 22);
        l.setRotation(-45);
        logo.addView(l);
        h.addView(logo, lp(ui.dp(40), ui.dp(40), 0, 0, 0, 12, 0));
        h.addView(ui.text("FMHY Pocket", 20, th.fg, true), lp(0, -2, 1, 0, 0, 0, 0));
        h.addView(iconButton(R.drawable.ic_refresh, th.muted, () -> sync()));
        root.addView(h);
    }

    void detailBar() {
        LinearLayout h = new LinearLayout(this);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(ui.dp(8), ui.dp(10), ui.dp(8), ui.dp(4));
        h.addView(iconButton(R.drawable.ic_arrow_back, th.fg, () -> closeDetail()));
        h.addView(new View(this), lp(0, 1, 1, 0, 0, 0, 0));
        h.addView(iconButton(R.drawable.ic_share, th.fg, () -> shareItem(detail)));
        root.addView(h);
    }

    void topArea() {
        boolean disc = tab.equals("Discover");
        Cat c = catObj();
        Sec s = secObj();
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.VERTICAL);
        top.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(4));
        LinearLayout tr = new LinearLayout(this);
        tr.setGravity(Gravity.CENTER_VERTICAL);
        if (disc && c != null) tr.addView(iconButton(R.drawable.ic_arrow_back, th.fg, () -> backOne()), lp(ui.dp(40), ui.dp(40), 0, -8, 0, 4, 0));
        LinearLayout tc = new LinearLayout(this);
        tc.setOrientation(LinearLayout.VERTICAL);
        String title = !disc ? "Saved" : s != null ? s.name : c != null ? c.name : "Discover";
        String sub = !disc ? "Your bookmarked resources." : s != null ? c.name : c != null ? c.secs.size() + " sections" : "Explore resources by category, filter and find exactly what you need.";
        tc.addView(ui.text(title, 26, th.fg, true));
        tc.addView(ui.text(sub, 13, th.muted, false));
        tr.addView(tc, lp(0, -2, 1, 0, 0, 0, 0));
        top.addView(tr);

        LinearLayout pill = new LinearLayout(this);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setBackground(ui.shape(th.panel, Ui.alpha(th.accent, 0x99), 26, 1.2f));
        pill.setPadding(ui.dp(16), 0, ui.dp(6), 0);
        pill.addView(ui.icon(R.drawable.ic_search, th.accent, 20));
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setTextSize(15);
        e.setTextColor(th.fg);
        e.setHintTextColor(th.muted);
        e.setBackground(null);
        e.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        e.setHint(!disc ? "Search saved…" : s != null ? "Search in " + s.name + "…" : c != null ? "Search in " + c.name + "…" : "Search the free internet");
        e.setText(query);
        e.setSelection(query.length());
        pill.addView(e, lp(0, ui.dp(50), 1, 10, 0, 0, 0));
        ImageView clear = iconButton(R.drawable.ic_close, th.muted, () -> e.setText(""));
        clear.setVisibility(query.isEmpty() ? View.GONE : View.VISIBLE);
        pill.addView(clear);
        e.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence x, int a, int b, int d) { }
            public void onTextChanged(CharSequence x, int a, int b, int d) {
                query = x.toString();
                clear.setVisibility(query.isEmpty() ? View.GONE : View.VISIBLE);
                rebuild();
                if (rv != null) rv.scrollToPosition(0);
            }
            public void afterTextChanged(Editable x) { }
        });
        searchField = e;
        top.addView(pill, lp(-1, -2, 0, 0, 12, 0, 0));

        if (disc) {
            chipScroll = new HorizontalScrollView(this);
            chipScroll.setHorizontalScrollBarEnabled(false);
            LinearLayout cl = new LinearLayout(this);
            chipScroll.addView(cl);
            final View[] sel = new View[1];
            TextView all = chip("All", curCat < 0, () -> { chipsX = chipScroll.getScrollX(); go(-1, -1); });
            cl.addView(all, lp(-2, -2, 0, 0, 0, 8, 0));
            if (curCat < 0) sel[0] = all;
            for (int i = 0; i < cats.size(); i++) {
                final int idx = i;
                TextView ch = chip(shortName(cats.get(i).name), curCat == i, () -> { chipsX = chipScroll.getScrollX(); go(idx, -1); });
                cl.addView(ch, lp(-2, -2, 0, 0, 0, 8, 0));
                if (curCat == i) sel[0] = ch;
            }
            final HorizontalScrollView hs = chipScroll;
            hs.post(() -> {
                hs.scrollTo(chipsX, 0);
                View v = sel[0];
                if (v != null && (v.getLeft() < chipsX || v.getRight() > chipsX + hs.getWidth())) hs.scrollTo(Math.max(0, v.getLeft() - ui.dp(24)), 0);
            });
            top.addView(chipScroll, lp(-1, -2, 0, 0, 12, 0, 0));
            LinearLayout f = new LinearLayout(this);
            f.addView(chip("⭐ Picks only", picksOnly, () -> { picksOnly = !picksOnly; render(); }), lp(-2, -2, 0, 0, 0, 8, 0));
            f.addView(chip("Hide flagged", hideUnsafe, () -> { hideUnsafe = !hideUnsafe; render(); }));
            top.addView(f, lp(-1, -2, 0, 0, 8, 0, 0));
        }
        root.addView(top);
    }

    void nav() {
        LinearLayout nav = new LinearLayout(this);
        nav.setBackground(ui.shape(th.panel, 0, 0, 0));
        String[] names = {"Home", "Discover", "Flash", "Library", "Saved", "Settings"};
        int[] icons = {R.drawable.ic_home, R.drawable.ic_search, R.drawable.ic_bolt, R.drawable.ic_folder, R.drawable.ic_bookmark, R.drawable.ic_settings};
        for (int k = 0; k < names.length; k++) {
            final String n = names[k];
            boolean on = n.equals(tab);
            int c = on ? th.accent : th.muted;
            LinearLayout t = new LinearLayout(this);
            t.setOrientation(LinearLayout.VERTICAL);
            t.setGravity(Gravity.CENTER_HORIZONTAL);
            t.setPadding(0, ui.dp(10), 0, ui.dp(10));
            ImageView ic = ui.icon(icons[k], c, 24);
            t.addView(ic);
            t.addView(ui.text(n, 11, c, on), lp(-2, -2, 0, 0, 2, 0, 0));
            nav.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
            t.setOnClickListener(v -> { tab = n; curCat = -1; curSec = -1; query = ""; detail = null; listState = null; render(); });
        }
        root.addView(nav);
    }

    // ------------------------------------------------------------------ rows

    void rebuild() { if (adapter != null) adapter.set(buildRows()); }
    void rebuildIfReady() { if (adapter != null) rebuild(); }

    Row row(int type) { return new Row(type); }
    Row text(String s) { Row r = row(TEXT); r.s1 = s; return r; }

    ArrayList<Row> buildRows() {
        if (detail != null) return detailRows();
        if (tab.equals("Home")) return homeRows();
        if (tab.equals("Settings")) return settingsRows();
        if (tab.equals("Flash")) return flashRows();
        if (tab.equals("Library")) return libraryRows();
        return listRows();
    }

    static String shortName(String n) {
        if (n.equals("Artificial Intelligence")) return "AI";
        if (n.equals("Android / iOS") || n.equals("Linux / macOS")) return n;
        int k = n.indexOf(" / ");
        return k > 0 ? n.substring(0, k) : n;
    }

    int indexOfCat(String name) {
        for (int i = 0; i < cats.size(); i++) if (cats.get(i).name.equals(name)) return i;
        return -1;
    }

    Row catKid(int i, String label) {
        final int idx = i;
        Cat c = cats.get(i);
        Row k = row(CAT);
        k.s1 = label == null ? c.name : label;
        k.s2 = c.count() + " links";
        k.s3 = Directory.icon(c.name);
        k.click = () -> go(idx, -1);
        return k;
    }

    ArrayList<Row> homeRows() {
        ArrayList<Row> out = new ArrayList<>();
        out.add(row(HEADLINE));
        Row sub = text("A curated directory of useful, free and open internet resources.");
        sub.n = 15;
        out.add(sub);
        Row sb = row(SEARCHBAR);
        sb.s1 = "Search the free internet";
        sb.click = () -> { focusSearch = true; go(-1, -1); };
        out.add(sb);
        Row hero = row(HERO);
        hero.s1 = "Explore the Directory";
        hero.s2 = Directory.total(cats) + " links across " + cats.size() + " categories • " + status;
        hero.click = () -> go(-1, -1);
        out.add(hero);
        Row pair = row(CATPAIR);
        pair.kids = new ArrayList<>();
        for (String n : new String[]{"Artificial Intelligence", "Gaming / Emulation"}) {
            int i = indexOfCat(n);
            if (i >= 0) pair.kids.add(catKid(i, null));
        }
        if (pair.kids.isEmpty()) for (int i = 0; i < Math.min(2, cats.size()); i++) pair.kids.add(catKid(i, null));
        if (!pair.kids.isEmpty()) out.add(pair);
        Row head = row(HEAD);
        head.s1 = "Browse by Category";
        head.s2 = "See All →";
        head.click = () -> go(-1, -1);
        out.add(head);
        Row tiles = row(TILES);
        tiles.kids = new ArrayList<>();
        String[][] t = {{"Android / iOS", "Apps"}, {"Artificial Intelligence", "AI"}, {"Gaming / Emulation", "Games"}, {"Movies / TV / Anime", "Media"}, {"Developer Tools", "Tools"}};
        for (String[] x : t) { int i = indexOfCat(x[0]); if (i >= 0) tiles.kids.add(catKid(i, x[1])); }
        if (!tiles.kids.isEmpty()) out.add(tiles);
        ArrayList<Item> fresh = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        for (Cat c : cats) for (Sec s : c.secs) for (Item i : s.items) if (i.isNew && seen.add(i.url()) && fresh.size() < 5) fresh.add(i);
        if (!fresh.isEmpty()) {
            Row rh = row(HEAD);
            rh.s1 = "Recently Added";
            out.add(rh);
            for (Item i : fresh) out.add(itemRow(i, true));
        }
        return out;
    }

    ArrayList<Row> listRows() {
        boolean disc = tab.equals("Discover");
        Cat c = catObj();
        Sec s = secObj();
        if (disc && query.trim().isEmpty()) {
            if (c == null) return catRows();
            if (s == null) return secRows(c);
            return sectionRows(s);
        }
        return flatRows(disc, c, s);
    }

    ArrayList<Row> catRows() {
        ArrayList<Row> out = new ArrayList<>();
        String kind = null;
        for (int i = 0; i < cats.size(); i++) {
            Cat c = cats.get(i);
            if (!c.kind.isEmpty() && !c.kind.equals(kind)) { Row k = row(KICKER); k.s1 = c.kind.toUpperCase(Locale.ROOT); out.add(k); }
            kind = c.kind;
            Row r = catKid(i, null);
            r.s2 = c.secs.size() + " sections • " + c.count() + " links";
            out.add(r);
        }
        return out;
    }

    ArrayList<Row> secRows(Cat c) {
        ArrayList<Row> out = new ArrayList<>();
        out.add(text(c.count() + " resources in " + c.name));
        for (int i = 0; i < c.secs.size(); i++) {
            final int idx = i;
            Sec s = c.secs.get(i);
            Row r = row(CAT);
            r.s1 = s.name;
            r.s2 = s.count + " links";
            r.s3 = Directory.icon(c.name);
            r.click = () -> go(curCat, idx);
            out.add(r);
        }
        return out;
    }

    boolean visible(Item i) { return !(picksOnly && !i.starred) && !(hideUnsafe && (i.warn > 0 || "dead".equals(checkState(i.url())))); }

    ArrayList<Row> sectionRows(Sec s) {
        ArrayList<Row> out = new ArrayList<>();
        ArrayList<Row> body = new ArrayList<>();
        String group = null;
        int n = 0;
        for (Item i : s.items) {
            if (i.note ? picksOnly : !visible(i)) continue;
            if (!i.group.equals(group)) {
                group = i.group;
                if (!group.isEmpty()) { Row g = row(GROUP); g.s1 = group; body.add(g); }
            }
            if (i.note) { Row r = row(NOTE); r.s1 = i.name; body.add(r); }
            else { body.add(itemRow(i, false)); n++; }
        }
        out.add(text(n + " resources in " + s.name));
        out.addAll(body);
        return out;
    }

    ArrayList<Row> flatRows(boolean disc, Cat c, Sec s) {
        ArrayList<Row> out = new ArrayList<>();
        if (!disc) {
            Row a = row(ACTION);
            a.s1 = "Check saved links for dead sites";
            a.click = () -> checkSaved();
            out.add(a);
            if (!checkProgress.isEmpty()) out.add(text(checkProgress));
        }
        String[] words = query.toLowerCase(Locale.ROOT).trim().split("\\s+");
        ArrayList<Item> matches = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        for (Cat cc : cats) {
            if (c != null && cc != c) continue;
            for (Sec ss : cc.secs) {
                if (s != null && ss != s) continue;
                for (Item i : ss.items) {
                    if (i.note || !visible(i)) continue;
                    if (!disc && !saved.contains(i.url())) continue;
                    boolean ok = true;
                    for (String w : words) if (!i.blob().contains(w)) { ok = false; break; }
                    if (ok && seen.add(i.url())) matches.add(i);
                }
            }
        }
        String where = s != null ? s.name : c != null ? c.name : disc ? "all categories" : "Saved";
        out.add(text(matches.size() + (disc ? " resources in " + where : " saved resources")));
        if (!disc && matches.isEmpty() && query.trim().isEmpty()) out.add(text("Nothing saved yet. Tap the bookmark on any resource to keep it here."));
        int limit = Math.min(1000, matches.size());
        for (int i = 0; i < limit; i++) out.add(itemRow(matches.get(i), true));
        if (matches.size() > limit) out.add(text("Showing the first 1000. Refine your search to see more."));
        return out;
    }

    ArrayList<String[]> pillsFor(Item i) {
        ArrayList<String[]> p = new ArrayList<>();
        if (i.isNew) p.add(new String[]{"New", "new"});
        if (i.warn == 1) p.add(new String[]{"⚠ Unsafe", "warn"});
        else if (i.warn == 2) p.add(new String[]{"⚠ Not recommended", "warn"});
        String cs = checkState(i.url());
        if ("dead".equals(cs)) p.add(new String[]{"✗ Dead link", "bad"});
        else if ("error".equals(cs)) p.add(new String[]{"Server error", "bad"});
        if (!i.group.isEmpty() && p.size() < 3) {
            String g = i.group.substring(i.group.lastIndexOf('›') + 1).trim();
            p.add(new String[]{g.length() > 28 ? g.substring(0, 28) : g, "tag"});
        }
        return p;
    }

    Row itemRow(Item i, boolean showPath) {
        Row r = row(ITEM);
        r.item = i;
        r.s1 = i.name;
        r.s2 = i.desc;
        r.s3 = showPath ? i.catName + " › " + i.secName : "";
        r.b = i.starred;
        r.b2 = saved.contains(i.url());
        r.kv = pillsFor(i);
        r.click = () -> openDetail(i);
        r.click2 = () -> { toggle(i); rebuild(); };
        return r;
    }

    ArrayList<Row> settingsRows() {
        ArrayList<Row> out = new ArrayList<>();
        Row t = row(TITLE);
        t.s1 = "Settings";
        t.n = 26;
        out.add(t);
        Row k = row(KICKER);
        k.s1 = "APPEARANCE";
        out.add(k);
        for (String n : new String[]{"Neon", "Light", "Terminal"}) {
            Row a = row(ACTION);
            a.s1 = (themeName.equals(n) ? "●  " : "○  ") + n;
            a.click = () -> { themeName = n; prefs.edit().putString("theme", n).apply(); render(); };
            out.add(a);
        }
        Row kl = row(KICKER);
        kl.s1 = "OPENING LINKS";
        out.add(kl);
        String lm = prefs.getString("linkMode", "app");
        for (String[] m : new String[][]{{"app", "In-app browser (catches downloads into your Library)"}, {"chrome", "Chrome Custom Tab"}}) {
            Row a = row(ACTION);
            a.s1 = (lm.equals(m[0]) ? "●  " : "○  ") + m[1];
            a.click = () -> { prefs.edit().putString("linkMode", m[0]).apply(); rebuild(); };
            out.add(a);
        }
        out.add(text("Library folder: " + Library.root(this).getPath()));
        Row kf = row(KICKER);
        kf.s1 = "FLASHPOINT";
        out.add(kf);
        Row fp = row(ACTION);
        boolean fpOn = Flashpoint.enabled(this);
        fp.s1 = (fpOn ? "●  " : "○  ") + "Check Flashpoint before saving a game";
        fp.click = () -> { prefs.edit().putBoolean("fpCheck", !Flashpoint.enabled(this)).apply(); rebuild(); };
        out.add(fp);
        Row arm = row(ACTION);
        arm.s1 = Flashpoint.installed(this) ? "ARMFlash is installed · open it" : "Get ARMFlash (plays the Flashpoint archive)";
        arm.click = () -> {
            if (!Flashpoint.installed(this)) { Flashpoint.offerInstall(this); return; }
            Intent li = getPackageManager().getLaunchIntentForPackage(Flashpoint.PKG);
            if (li != null) startActivity(li);
        };
        out.add(arm);
        Row k2 = row(KICKER);
        k2.s1 = "DIRECTORY";
        out.add(k2);
        int flagged = 0;
        for (Cat c : cats) for (Sec s : c.secs) for (Item i : s.items) if (i.warn > 0) flagged++;
        out.add(text(status + " • " + Directory.total(cats) + " links • " + flagged + " flagged from FMHY's unsafe list"));
        Row r = row(ACTION);
        r.s1 = "Refresh FMHY index";
        r.click = () -> sync();
        out.add(r);
        out.add(text("Unofficial companion • v0.3\nNo account or analytics. Resource index cached locally. Flags come from the FMHY Unsafe Sites page and your own link checks; they are hints, not guarantees. External websites have their own privacy policies."));
        return out;
    }

    ArrayList<Row> detailRows() {
        Item i = detail;
        ArrayList<Row> out = new ArrayList<>();
        Row hero = row(DHERO);
        hero.s1 = i.name;
        out.add(hero);
        Row gap = row(SPACE);
        gap.n = 12;
        out.add(gap);
        Row t = row(DTITLE);
        t.s1 = i.name;
        t.b = i.starred;
        t.s2 = i.catName + " › " + i.secName + (i.group.isEmpty() ? "" : " › " + i.group);
        t.kv = pillsFor(i);
        out.add(t);
        if (!i.desc.isEmpty()) { Row d = text(i.desc); d.n = 15; d.b = true; out.add(d); }
        if (i.warn > 0) {
            Row w = row(WARN);
            w.s1 = "FMHY lists this as " + (i.warn == 1 ? "unsafe" : "not recommended") + ": " + i.warnReason;
            out.add(w);
        }
        Row bt = row(BUTTONS);
        bt.b2 = saved.contains(i.url());
        bt.click = () -> openGuard(i, i.url());
        bt.click2 = () -> { toggle(i); rebuild(); };
        out.add(bt);
        Row info = row(INFO);
        info.kv = new ArrayList<>();
        String host = Uri.parse(i.url()).getHost();
        info.kv.add(new String[]{"Website", host == null ? i.url() : host});
        info.kv.add(new String[]{"Category", i.catName});
        info.kv.add(new String[]{"Section", i.secName});
        if (!i.group.isEmpty()) info.kv.add(new String[]{"Group", i.group});
        info.kv.add(new String[]{"FMHY pick", i.starred ? "Yes" : "No"});
        info.kv.add(new String[]{"Link status", linkStatus(i.url())});
        info.kv.add(new String[]{"Safety", i.warn == 1 ? "⚠ Listed as unsafe" : i.warn == 2 ? "⚠ Not recommended" : "Not on FMHY's unsafe list"});
        out.add(info);
        Row ck = row(ACTION);
        ck.s1 = "Check if link works";
        ck.click = () -> checkLink(i);
        out.add(ck);
        Row ext = row(ACTION);
        ext.s1 = "Open in browser app";
        ext.click = () -> openExternal(i.url());
        out.add(ext);
        Row cp = row(ACTION);
        cp.s1 = "Copy link";
        cp.click = () -> copy(i.url());
        out.add(cp);
        if (i.links.size() > 1) {
            Row h = row(HEAD);
            h.s1 = "More links";
            out.add(h);
            for (int k = 1; k < i.links.size(); k++) {
                Link l = i.links.get(k);
                Row r = row(LINKROW);
                r.s1 = l.label.isEmpty() ? l.url : l.label.matches("\\d+") ? i.name + " (" + l.label + ")" : l.label;
                r.s2 = l.url;
                r.click = () -> openGuard(i, l.url);
                out.add(r);
            }
        }
        ArrayList<Item> rel = related(i);
        if (!rel.isEmpty()) {
            Row h = row(HEAD);
            h.s1 = "Related Resources";
            out.add(h);
            for (Item x : rel) {
                Row r = itemRow(x, false);
                r.click = () -> openDetail(x);
                out.add(r);
            }
        }
        return out;
    }

    ArrayList<Item> related(Item i) {
        ArrayList<Item> out = new ArrayList<>();
        for (Cat c : cats) {
            if (!c.name.equals(i.catName)) continue;
            for (Sec s : c.secs) {
                if (!s.name.equals(i.secName)) continue;
                int at = s.items.indexOf(i);
                int n = s.items.size();
                for (int k = 1; k < n && out.size() < 4; k++) {
                    Item x = s.items.get((Math.max(at, 0) + k) % n);
                    if (!x.note && x != i && !x.url().equals(i.url()) && x.group.equals(i.group)) out.add(x);
                }
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ flash library

    static final int REQ_SWF = 7;

    /** Every site in Gaming > Browser Games > Multi-Game Sites. */
    ArrayList<Item> flashSites() {
        ArrayList<Item> out = new ArrayList<>();
        int ci = indexOfCat("Gaming / Emulation");
        if (ci < 0) return out;
        for (Sec s : cats.get(ci).secs) {
            if (!s.name.equals("Browser Games")) continue;
            for (Item i : s.items) {
                if (i.note || !"Multi-Game Sites".equals(i.group) || !i.url().startsWith("http")) continue;
                String u = i.url();
                if (u.contains("rentry.co") || u.contains("github.com")) continue;
                if (i.name.equals("Flash Tools")) continue;
                out.add(i);
            }
        }
        Collections.sort(out, (x, y) -> Boolean.compare(!y.name.toLowerCase().contains("flash"), !x.name.toLowerCase().contains("flash")));
        return out;
    }

    Row gameKid(FlashLib.Game g) {
        Row k = row(CAT);
        k.s1 = g.title;
        k.s2 = (g.web() ? "Web · " : "") + (g.played == 0 ? "New" : "Played " + ago(g.played));
        File t = FlashLib.thumb(this, g.id);
        k.s3 = t.exists() ? t.getPath() : "";
        k.click = () -> play(g);
        k.click2 = () -> gameMenu(g);
        return k;
    }

    ArrayList<Row> flashRows() {
        ArrayList<Row> out = new ArrayList<>();
        Row t = row(TITLE);
        t.s1 = "Flash Library";
        t.n = 26;
        out.add(t);
        out.add(text("Games you saved from Flash sites, played offline with on-screen keys."));
        Row imp = row(ACTION);
        imp.s1 = "Import a .swf file";
        imp.click = () -> pickSwf();
        out.add(imp);
        Row lnk = row(ACTION);
        lnk.s1 = "Add from a .swf link";
        lnk.click = () -> addFromLink();
        out.add(lnk);
        Row adr = row(ACTION);
        adr.s1 = "Open a Flash site by address";
        adr.click = () -> openAddress();
        out.add(adr);
        ArrayList<FlashLib.Game> games = FlashLib.load(this);
        Collections.sort(games, (a, b) -> Long.compare(Math.max(b.played, b.added), Math.max(a.played, a.added)));
        if (games.isEmpty()) {
            out.add(text("No games yet. Open a site below, then tap a game to save it."));
        } else {
            Row h = row(HEAD);
            h.s1 = "My games (" + games.size() + ")";
            out.add(h);
            for (int i = 0; i < games.size(); i += 2) {
                Row r = row(GAMES);
                r.kids = new ArrayList<>();
                r.kids.add(gameKid(games.get(i)));
                if (i + 1 < games.size()) r.kids.add(gameKid(games.get(i + 1)));
                out.add(r);
            }
        }
        ArrayList<Item> sites = flashSites();
        if (!sites.isEmpty()) {
            Row h = row(HEAD);
            h.s1 = "Multi-game sites (" + sites.size() + ")";
            out.add(h);
            out.add(text("Open a site and scroll. Game links are collected as you go; tap the Games pill to see them, then tap a game to fetch it into your library."));
            Row all = row(ACTION);
            all.s1 = "Browse every collected list";
            all.click = () -> startActivity(new Intent(this, FlashCatalogActivity.class));
            out.add(all);
            for (Item i : sites) {
                Row r = row(LINKROW);
                r.s1 = i.name;
                int n = FlashCatalog.count(this, i.url());
                r.s2 = n > 0 ? n + " games collected so far" : (i.desc.isEmpty() ? i.url() : i.desc);
                r.click = () -> startActivity(new Intent(this, FlashBrowserActivity.class).putExtra("url", i.url()));
                out.add(r);
            }
        }
        return out;
    }

    void openFlashSite(String url) { startActivity(new Intent(this, FlashBrowserActivity.class).putExtra("url", url)); }
    void play(FlashLib.Game g) { startActivity(FlashLib.playIntent(this, g)); }

    interface TextCb { void got(String s); }

    void input(String title, String hint, String initial, String ok, TextCb cb) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setHint(hint);
        e.setText(initial);
        e.setSelection(initial.length());
        FrameLayout box = new FrameLayout(this);
        box.setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0);
        box.addView(e);
        new AlertDialog.Builder(this).setTitle(title).setView(box)
            .setPositiveButton(ok, (d, w) -> cb.got(e.getText().toString().trim()))
            .setNegativeButton("Cancel", null).show();
    }

    void openAddress() {
        input("Open a Flash site", "https://…", "https://", "Open", s -> {
            String u = Urls.clean(s);
            if (u.isEmpty()) return;
            openFlashSite(u);
        });
    }

    void addFromLink() {
        input("Add from a .swf link", "https://…/game.swf", "", "Download", raw -> {
            String s = Urls.clean(raw);
            if (!s.startsWith("http")) { Toast.makeText(this, "Enter a full http(s) link", Toast.LENGTH_SHORT).show(); return; }
            Flashpoint.check(this, FlashLib.titleFromUrl(s), new String[]{s}, () -> downloadSwfLink(s));
        });
    }

    void downloadSwfLink(String s) {
        {
            Toast.makeText(this, "Downloading…", Toast.LENGTH_SHORT).show();
            new Thread(() -> {
                try {
                    FlashLib.Game g = FlashLib.saveDownloaded(this, s, "", null, "", "", "", "", null);
                    runOnUiThread(() -> { Toast.makeText(this, "Saved “" + g.title + "”", Toast.LENGTH_LONG).show(); rebuildIfReady(); });
                } catch (Exception e) {
                    runOnUiThread(() -> Toast.makeText(this, "Could not save: " + e.getMessage(), Toast.LENGTH_LONG).show());
                }
            }).start();
        }
    }

    void pickSwf() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        startActivityForResult(i, REQ_SWF);
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_SWF || res != RESULT_OK || data == null || data.getData() == null) return;
        final Uri u = data.getData();
        new Thread(() -> {
            try {
                FlashLib.Game g = FlashLib.importFile(this, u);
                runOnUiThread(() -> { Toast.makeText(this, "Imported “" + g.title + "”", Toast.LENGTH_LONG).show(); rebuildIfReady(); });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Could not import: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    @Override protected void onResume() {
        super.onResume();
        if (adapter != null && (tab.equals("Flash") || tab.equals("Library")) && detail == null) { if (tab.equals("Library")) render(); else rebuild(); }
    }

    void gameMenu(FlashLib.Game g) {
        boolean hasPage = g.pageUrl != null && g.pageUrl.startsWith("http");
        ArrayList<String> items = new ArrayList<>(Arrays.asList("Play", "Rename", "On-screen keys…"));
        if (hasPage) items.add("Open source page");
        if (!g.web()) items.add("Open in ARMFlash");
        items.add("Delete");
        new AlertDialog.Builder(this).setTitle(g.title).setItems(items.toArray(new String[0]), (d, w) -> {
            String it = items.get(w);
            if (it.equals("Play")) play(g);
            else if (it.equals("Rename")) input("Rename game", "Name", g.title, "Save", s -> { if (!s.isEmpty()) { g.title = s; FlashLib.update(this, g); rebuildIfReady(); } });
            else if (it.equals("On-screen keys…")) new AlertDialog.Builder(this).setTitle("On-screen keys")
                .setSingleChoiceItems(KeyPad.NAMES, KeyPad.index(g.layout), (dd, k) -> { g.layout = KeyPad.IDS[k]; FlashLib.update(this, g); dd.dismiss(); }).show();
            else if (it.equals("Open source page")) openFlashSite(g.pageUrl);
            else if (it.equals("Open in ARMFlash")) Flashpoint.sendSwf(this, FlashLib.swf(this, g.id), g.title);
            else new AlertDialog.Builder(this).setTitle("Delete “" + g.title + "”?").setMessage("This removes the saved game from your phone.")
                .setPositiveButton("Delete", (dd, k) -> { FlashLib.delete(this, g); rebuildIfReady(); }).setNegativeButton("Cancel", null).show();
        }).show();
    }

    // ------------------------------------------------------------------ library

    String libFolder = null;
    final Handler dlTick = new Handler(Looper.getMainLooper());
    String dlSig = "";

    final Runnable dlPoll = new Runnable() {
        @Override public void run() {
            if (!tab.equals("Library") || detail != null || isFinishing()) return;
            ArrayList<Library.Dl> a = Library.active(MainActivity.this);
            StringBuilder sig = new StringBuilder();
            for (Library.Dl d : a) sig.append(d.id).append(':').append(d.status).append(':').append(d.done).append(';');
            if (!sig.toString().equals(dlSig)) { dlSig = sig.toString(); rebuild(); }
            if (!a.isEmpty()) dlTick.postDelayed(this, 1000);
        }
    };

    void libHeader() {
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.VERTICAL);
        top.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(4));
        top.addView(ui.text("Library", 26, th.fg, true));
        top.addView(ui.text("Files you download in the app, sorted by where they came from.", 13, th.muted, false));
        ArrayList<String> fs = Library.folders(this);
        if (libFolder != null && !fs.contains(libFolder)) libFolder = null;
        if (fs.size() > 1) {
            HorizontalScrollView hs = new HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            LinearLayout cl = new LinearLayout(this);
            hs.addView(cl);
            cl.addView(chip("All", libFolder == null, () -> { libFolder = null; render(); }), lp(-2, -2, 0, 0, 0, 8, 0));
            for (String f : fs) cl.addView(chip(f, f.equals(libFolder), () -> { libFolder = f; render(); }), lp(-2, -2, 0, 0, 0, 8, 0));
            top.addView(hs, lp(-1, -2, 0, 0, 12, 0, 0));
        }
        root.addView(top);
    }

    Row fileKid(File f) {
        Row k = row(CAT);
        k.s1 = Library.base(f.getName());
        k.s2 = Library.label(f) + " · " + Library.size(f.length()) + (libFolder == null ? " · " + f.getParentFile().getName() : "");
        File t = Library.thumb(this, f);
        k.s3 = t.exists() ? t.getPath() : "";
        k.click = () -> Library.open(this, f);
        k.click2 = () -> fileMenu(f);
        return k;
    }

    ArrayList<Row> libraryRows() {
        ArrayList<Row> out = new ArrayList<>();
        ArrayList<Library.Dl> dls = Library.active(this);
        if (!dls.isEmpty()) {
            Row h = row(HEAD);
            h.s1 = "Downloading";
            out.add(h);
            for (Library.Dl d : dls) {
                Row r = row(ACTION);
                r.s1 = d.line();
                r.click = () -> {
                    if (d.failed()) { Library.cancel(this, d.id); rebuild(); return; }
                    new AlertDialog.Builder(this).setTitle(d.name).setMessage("Cancel this download?")
                        .setPositiveButton("Cancel download", (x, w) -> { Library.cancel(this, d.id); rebuild(); })
                        .setNegativeButton("Keep going", null).show();
                };
                out.add(r);
            }
            dlTick.removeCallbacks(dlPoll);
            dlTick.postDelayed(dlPoll, 1000);
        }
        ArrayList<File> files = Library.files(this, libFolder);
        if (files.isEmpty()) {
            out.add(text(dls.isEmpty()
                ? "Nothing here yet. Open any link from the directory, download a book, comic, video or song, and it's saved here under that link's category. Tap a file to read or play it right in the app."
                : "Finished downloads will appear here."));
            return out;
        }
        Row h = row(HEAD);
        h.s1 = (libFolder == null ? "All files" : libFolder) + " (" + files.size() + ")";
        out.add(h);
        for (int i = 0; i < files.size(); i += 2) {
            Row r = row(GAMES);
            r.kids = new ArrayList<>();
            r.kids.add(fileKid(files.get(i)));
            if (i + 1 < files.size()) r.kids.add(fileKid(files.get(i + 1)));
            out.add(r);
        }
        Library.ensureThumbs(this, files, () -> { if (tab.equals("Library") && detail == null) rebuildIfReady(); });
        return out;
    }

    void fileMenu(File f) {
        String[] items = {"Open", "Open with another app", "Share", "Rename", "Move to another folder", "Delete"};
        new AlertDialog.Builder(this).setTitle(f.getName()).setItems(items, (d, w) -> {
            switch (w) {
                case 0: Library.open(this, f); break;
                case 1: Library.openWith(this, f); break;
                case 2: Library.share(this, f); break;
                case 3:
                    input("Rename", "Name", Library.base(f.getName()), "Save", s -> {
                        if (s.isEmpty()) return;
                        String e = Library.ext(f.getName());
                        File to = Library.unique(f.getParentFile(), Library.clean(s) + (e.isEmpty() ? "" : "." + e));
                        if (!f.renameTo(to)) Toast.makeText(this, "Could not rename", Toast.LENGTH_SHORT).show();
                        render();
                    });
                    break;
                case 4: {
                    String[] cs = Library.categories();
                    new AlertDialog.Builder(this).setTitle("Move to").setItems(cs, (x, k) -> {
                        File to = Library.unique(Library.catDir(this, cs[k]), f.getName());
                        if (!f.renameTo(to)) Toast.makeText(this, "Could not move", Toast.LENGTH_SHORT).show();
                        render();
                    }).show();
                    break;
                }
                default:
                    new AlertDialog.Builder(this).setTitle("Delete “" + f.getName() + "”?").setMessage("This removes the file from your phone.")
                        .setPositiveButton("Delete", (x, k) -> { f.delete(); Library.thumb(this, f).delete(); render(); })
                        .setNegativeButton("Cancel", null).show();
            }
        }).show();
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        String t = i.getStringExtra("tab");
        if (t != null) { tab = t; curCat = -1; curSec = -1; query = ""; detail = null; render(); }
    }

    // ------------------------------------------------------------------ actions

    void toggle(Item i) {
        if (!saved.add(i.url())) saved.remove(i.url());
        prefs.edit().putStringSet("saved", new HashSet<>(saved)).apply();
    }

    void openGuard(Item i, String url) {
        if (i.warn > 0) {
            new AlertDialog.Builder(this)
                .setTitle("FMHY flags this site")
                .setMessage(i.warnReason + "\n\nOpen it anyway?")
                .setPositiveButton("Open anyway", (d, w) -> open(url, i.catName))
                .setNegativeButton("Cancel", null)
                .show();
        } else open(url, i.catName);
    }

    /** Opens a link in the app's own browser (which catches downloads into the Library) or, if chosen in Settings, a Chrome Custom Tab. */
    void open(String url, String cat) {
        if (!prefs.getString("linkMode", "app").equals("chrome")) {
            startActivity(new Intent(this, BrowserActivity.class).putExtra("url", url).putExtra("cat", cat));
            return;
        }
        openTab(url);
    }

    void openTab(String url) {
        try {
            CustomTabsIntent.Builder b = new CustomTabsIntent.Builder();
            b.setShowTitle(true);
            b.setDefaultColorSchemeParams(new CustomTabColorSchemeParams.Builder().setToolbarColor(th.bg0).build());
            b.setColorScheme(th.dark ? CustomTabsIntent.COLOR_SCHEME_DARK : CustomTabsIntent.COLOR_SCHEME_LIGHT);
            b.build().launchUrl(this, Uri.parse(url));
        } catch (Exception e) {
            openExternal(url);
        }
    }

    void openExternal(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
        catch (Exception e) { Toast.makeText(this, "No browser available", Toast.LENGTH_SHORT).show(); }
    }

    void copy(String url) {
        ClipboardManager m = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (m != null) m.setPrimaryClip(ClipData.newPlainText("link", url));
        Toast.makeText(this, "Link copied", Toast.LENGTH_SHORT).show();
    }

    void shareItem(Item i) {
        if (i == null) return;
        Intent s = new Intent(Intent.ACTION_SEND);
        s.setType("text/plain");
        s.putExtra(Intent.EXTRA_TEXT, i.name + "\n" + i.url());
        startActivity(Intent.createChooser(s, "Share link"));
    }

    String checkState(String url) {
        String v = checks.getString(url, null);
        return v == null ? null : v.split("\\|")[0];
    }

    static String ago(long ts) {
        long m = (System.currentTimeMillis() - ts) / 60000;
        if (m < 1) return "just now";
        if (m < 60) return m + " min ago";
        if (m < 1440) return (m / 60) + " h ago";
        return (m / 1440) + " d ago";
    }

    String linkStatus(String url) {
        String v = checks.getString(url, null);
        if (v == null) return "Not checked";
        String[] p = v.split("\\|");
        String when = p.length > 1 ? " (" + ago(Long.parseLong(p[1])) + ")" : "";
        switch (p[0]) {
            case "ok": return "✓ Online" + when;
            case "blocked": return "Up, blocks checks" + when;
            case "dead": return "✗ Dead / unreachable" + when;
            case "error": return "Server error" + when;
            default: return "Can't check (not https)";
        }
    }

    String checkMessage(String s) {
        switch (s) {
            case "ok": return "✓ Link is online";
            case "blocked": return "The site is up but blocks automatic checks, so it is probably fine";
            case "dead": return "✗ Link looks dead or unreachable";
            case "error": return "The site returned a server error. Try again later";
            default: return "Only https links can be checked";
        }
    }

    void checkLink(Item i) {
        final String url = i.url();
        Toast.makeText(this, "Checking link…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String res = Directory.check(url);
            checks.edit().putString(url, res + "|" + System.currentTimeMillis()).apply();
            runOnUiThread(() -> { Toast.makeText(this, checkMessage(res), Toast.LENGTH_LONG).show(); rebuildIfReady(); });
        }).start();
    }

    void checkSaved() {
        LinkedHashMap<String, Item> list = new LinkedHashMap<>();
        for (Cat c : cats) for (Sec s : c.secs) for (Item i : s.items) if (!i.note && saved.contains(i.url()) && !list.containsKey(i.url())) list.put(i.url(), i);
        final int n = list.size();
        if (n == 0) { Toast.makeText(this, "Nothing saved to check", Toast.LENGTH_SHORT).show(); return; }
        checkProgress = "Checking 0/" + n + "…";
        rebuildIfReady();
        final AtomicInteger done = new AtomicInteger();
        ExecutorService ex = Executors.newFixedThreadPool(6);
        for (String url : list.keySet()) {
            ex.submit(() -> {
                String res = Directory.check(url);
                checks.edit().putString(url, res + "|" + System.currentTimeMillis()).apply();
                int d = done.incrementAndGet();
                runOnUiThread(() -> {
                    checkProgress = d == n ? "Checked " + n + " saved links" : "Checking " + d + "/" + n + "…";
                    if (tab.equals("Saved") && detail == null) rebuildIfReady();
                });
            });
        }
        ex.shutdown();
    }
}
