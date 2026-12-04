package net.pocket.fmhy;

import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.*;
import net.pocket.fmhy.Directory.*;

public class MainActivity extends Activity {
    static final int PAGE = 80;

    int bg, panel, fg, muted, accent;
    String theme = "Neon", tab = "Home", query = "", status = "Starter directory";
    int curCat = -1, curSec = -1, shown = PAGE;
    LinearLayout root, body, results;
    SharedPreferences prefs;
    ArrayList<Cat> cats = new ArrayList<>();
    Set<String> saved = new HashSet<>();
    boolean syncing = false;
    File cacheFile;

    int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + .5f); }
    int color(String c) { return Color.parseColor(c); }

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("pocket", 0);
        cacheFile = new File(getFilesDir(), "index2.txt");
        theme = prefs.getString("theme", "Neon");
        saved = new HashSet<>(prefs.getStringSet("saved", new HashSet<>()));
        seed();
        boolean cached = load();
        render();
        if (!cached) sync();
    }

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

    void sync() {
        if (syncing) return;
        syncing = true;
        status = "Updating directory…";
        render();
        new Thread(() -> {
            try {
                ArrayList<Cat> list = Directory.fetch();
                Directory.write(list, cacheFile);
                prefs.edit().remove("data").apply();
                runOnUiThread(() -> {
                    cats = list;
                    curCat = -1; curSec = -1; shown = PAGE;
                    syncing = false;
                    status = "Updated just now";
                    render();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    syncing = false;
                    status = "Update failed • using saved directory";
                    render();
                });
            }
        }).start();
    }

    // ------------------------------------------------------------------ ui helpers

    void palette() {
        boolean light = theme.equals("Light");
        bg = color(light ? "#F1F5F9" : "#10131C");
        panel = color(light ? "#FFFFFF" : "#202433");
        fg = color(light ? "#172136" : "#F5F6FF");
        muted = color(light ? "#526174" : "#ADB5CA");
        accent = color(light ? "#087E65" : theme.equals("Terminal") ? "#65FF88" : "#35E8DA");
    }

    GradientDrawable shape(int c, int r) { GradientDrawable d = new GradientDrawable(); d.setColor(c); d.setCornerRadius(dp(r)); return d; }
    LinearLayout col() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    LinearLayout row() { LinearLayout l = new LinearLayout(this); l.setGravity(Gravity.CENTER_VERTICAL); return l; }
    TextView text(String s, int size, int c) { TextView t = new TextView(this); t.setText(s); t.setTextSize(size); t.setTextColor(c); return t; }
    TextView title(String s, int size) { TextView t = text(s, size, fg); t.setTypeface(null, Typeface.BOLD); return t; }
    void pad(View v, int p) { v.setPadding(dp(p), dp(p), dp(p), dp(p)); }
    void space(LinearLayout l, int n) { l.addView(new View(this), new LinearLayout.LayoutParams(1, dp(n))); }
    void card(LinearLayout l, View v) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.bottomMargin = dp(10);
        l.addView(v, p);
        v.setBackground(shape(panel, 16));
        pad(v, 14);
    }
    TextView action(String s, Runnable r) { TextView t = text(s, 15, accent); pad(t, 12); t.setOnClickListener(v -> r.run()); return t; }
    TextView heading(LinearLayout l, String s, int c) {
        TextView t = text(s, 13, c);
        t.setTypeface(null, Typeface.BOLD);
        t.setPadding(dp(2), dp(8), 0, dp(8));
        l.addView(t);
        return t;
    }

    // ------------------------------------------------------------------ navigation

    void go(int cat, int sec) {
        curCat = cat; curSec = sec; query = ""; shown = PAGE;
        tab = "Discover";
        render();
    }

    @Override public void onBackPressed() {
        if (tab.equals("Discover") && (!query.isEmpty() || curCat >= 0)) {
            if (!query.isEmpty()) query = "";
            else if (curSec >= 0) curSec = -1;
            else curCat = -1;
            shown = PAGE;
            render();
        } else super.onBackPressed();
    }

    // ------------------------------------------------------------------ screens

    void render() {
        palette();
        getWindow().setStatusBarColor(bg);
        getWindow().setNavigationBarColor(bg);
        root = col();
        root.setBackgroundColor(bg);
        setContentView(root);
        LinearLayout header = row();
        pad(header, 16);
        header.addView(title("◈  FMHY Pocket", 22), new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(action("↻", () -> sync()));
        root.addView(header);
        ScrollView scroll = new ScrollView(this);
        body = col();
        pad(body, 16);
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        if (tab.equals("Home")) home();
        else if (tab.equals("Settings")) settings();
        else browse();
        LinearLayout nav = row();
        nav.setBackground(shape(panel, 0));
        for (String n : new String[]{"Home", "Discover", "Saved", "Settings"}) {
            TextView t = text(n, 13, n.equals(tab) ? accent : muted);
            t.setGravity(Gravity.CENTER);
            pad(t, 14);
            nav.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
            t.setOnClickListener(v -> { tab = n; curCat = -1; curSec = -1; query = ""; shown = PAGE; render(); });
        }
        root.addView(nav);
    }

    void home() {
        body.addView(title("The free internet,\nin your pocket.", 30));
        space(body, 8);
        body.addView(text("Discover useful resources. Save your favourites.", 15, muted));
        space(body, 16);
        card(body, action("⌕   Search the free internet", () -> go(-1, -1)));
        LinearLayout hero = col();
        hero.addView(title("Explore the directory", 23));
        hero.addView(text(Directory.total(cats) + " indexed resources • " + status, 14, muted));
        hero.setOnClickListener(v -> go(-1, -1));
        card(body, hero);
        body.addView(title("Browse by category", 19));
        space(body, 10);
        listCategories(body);
    }

    void listCategories(LinearLayout parent) {
        String kind = null;
        for (int i = 0; i < cats.size(); i++) {
            final int idx = i;
            Cat c = cats.get(i);
            if (!c.kind.isEmpty() && !c.kind.equals(kind)) heading(parent, c.kind.toUpperCase(Locale.ROOT), muted);
            kind = c.kind;
            LinearLayout r = col();
            r.addView(title(c.name, 17));
            r.addView(text(c.secs.size() + " sections • " + c.count() + " links", 13, muted));
            r.setOnClickListener(v -> go(idx, -1));
            card(parent, r);
        }
    }

    void listSections(LinearLayout parent, Cat c) {
        for (int i = 0; i < c.secs.size(); i++) {
            final int idx = i;
            Sec s = c.secs.get(i);
            LinearLayout r = col();
            r.addView(title(s.name, 17));
            r.addView(text(s.count + " links", 13, muted));
            r.setOnClickListener(v -> go(curCat, idx));
            card(parent, r);
        }
    }

    void listSection(LinearLayout parent, Sec s) {
        String group = null;
        int limit = Math.min(shown, s.items.size());
        for (int i = 0; i < limit; i++) {
            Item it = s.items.get(i);
            if (!it.group.equals(group)) {
                group = it.group;
                if (!group.isEmpty()) heading(parent, group, accent);
            }
            if (it.note) {
                TextView n = text(it.name, 13, muted);
                n.setPadding(dp(2), 0, dp(2), dp(10));
                parent.addView(n);
            } else item(parent, it, false);
        }
        if (s.items.size() > limit) {
            parent.addView(action("Show more (" + (s.items.size() - limit) + " left)", () -> { shown += PAGE; refresh(); }));
        }
    }

    void browse() {
        boolean discover = tab.equals("Discover");
        Cat c = discover && curCat >= 0 && curCat < cats.size() ? cats.get(curCat) : null;
        Sec s = c != null && curSec >= 0 && curSec < c.secs.size() ? c.secs.get(curSec) : null;
        if (c != null) {
            final boolean inSec = s != null;
            body.addView(action("‹  " + (inSec ? c.name : "All categories"), () -> {
                if (inSec) curSec = -1; else curCat = -1;
                query = ""; shown = PAGE;
                render();
            }));
        }
        body.addView(title(!discover ? tab : s != null ? s.name : c != null ? c.name : "Discover", 26));
        space(body, 10);
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setTextColor(fg);
        e.setHintTextColor(muted);
        e.setHint(!discover ? "Search saved…" : s != null ? "Search in " + s.name + "…" : c != null ? "Search in " + c.name + "…" : "Search all resources…");
        e.setText(query);
        e.setBackground(shape(panel, 14));
        pad(e, 12);
        body.addView(e);
        space(body, 10);
        results = col();
        body.addView(results);
        refresh();
        e.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence x, int a, int b, int d) {}
            public void onTextChanged(CharSequence x, int a, int b, int d) { query = x.toString(); shown = PAGE; refresh(); }
            public void afterTextChanged(Editable x) {}
        });
    }

    void refresh() {
        results.removeAllViews();
        boolean discover = tab.equals("Discover");
        boolean searching = !query.trim().isEmpty() || !discover;
        Cat c = discover && curCat >= 0 && curCat < cats.size() ? cats.get(curCat) : null;
        Sec s = c != null && curSec >= 0 && curSec < c.secs.size() ? c.secs.get(curSec) : null;
        if (!searching) {
            if (c == null) listCategories(results);
            else if (s == null) listSections(results, c);
            else listSection(results, s);
            return;
        }
        String[] words = query.toLowerCase(Locale.ROOT).trim().split("\\s+");
        ArrayList<Item> matches = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        for (Cat cc : cats) {
            if (c != null && cc != c) continue;
            for (Sec ss : cc.secs) {
                if (s != null && ss != s) continue;
                for (Item i : ss.items) {
                    if (i.note) continue;
                    if (!discover && !saved.contains(i.url())) continue;
                    boolean ok = true;
                    for (String w : words) if (!i.blob().contains(w)) { ok = false; break; }
                    if (ok && seen.add(i.url())) matches.add(i);
                }
            }
        }
        results.addView(text(matches.size() + " results", 13, muted));
        space(results, 8);
        int limit = Math.min(shown, matches.size());
        for (int i = 0; i < limit; i++) item(results, matches.get(i), true);
        if (matches.size() > limit) {
            results.addView(action("Show more (" + (matches.size() - limit) + " left)", () -> { shown += PAGE; refresh(); }));
        }
    }

    void item(LinearLayout parent, Item i, boolean showPath) {
        LinearLayout r = row(), details = col();
        details.addView(title((i.starred ? "⭐ " : "") + i.name, 17));
        if (!i.desc.isEmpty()) details.addView(text(i.desc, 13, muted));
        if (showPath || i.desc.isEmpty()) details.addView(text(i.catName + " › " + i.secName, 12, muted));
        details.setOnClickListener(v -> detail(i));
        r.addView(details, new LinearLayout.LayoutParams(0, -2, 1));
        r.addView(action(saved.contains(i.url()) ? "★" : "☆", () -> { toggle(i); afterToggle(); }));
        card(parent, r);
    }

    void afterToggle() { if (tab.equals("Home")) render(); else refresh(); }

    void toggle(Item i) {
        if (!saved.add(i.url())) saved.remove(i.url());
        prefs.edit().putStringSet("saved", new HashSet<>(saved)).apply();
    }

    void open(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
        catch (Exception e) { Toast.makeText(this, "No browser available", Toast.LENGTH_SHORT).show(); }
    }

    void detail(Item i) {
        String path = i.catName + " › " + i.secName + (i.group.isEmpty() ? "" : " › " + i.group);
        AlertDialog.Builder d = new AlertDialog.Builder(this)
            .setTitle(i.name)
            .setMessage(path + "\n\n" + (i.desc.isEmpty() ? "" : i.desc + "\n\n") + i.url() + "\n\nExternal links are not verified for safety.")
            .setPositiveButton("Open site", (x, w) -> open(i.url()))
            .setNeutralButton(saved.contains(i.url()) ? "Remove bookmark" : "Save", (x, w) -> { toggle(i); afterToggle(); });
        if (i.links.size() > 1) d.setNegativeButton("More links (" + (i.links.size() - 1) + ")", (x, w) -> moreLinks(i));
        else d.setNegativeButton("Close", null);
        d.show();
    }

    void moreLinks(Item i) {
        String[] labels = new String[i.links.size()];
        for (int k = 0; k < labels.length; k++) {
            String l = i.links.get(k).label;
            labels[k] = k == 0 ? i.name : l.matches("\\d+") ? i.name + " (" + l + ")" : l.isEmpty() ? i.links.get(k).url : l;
        }
        new AlertDialog.Builder(this).setTitle(i.name).setItems(labels, (x, w) -> open(i.links.get(w).url)).show();
    }

    void settings() {
        body.addView(title("Appearance", 24));
        for (String t : new String[]{"Neon", "Light", "Terminal"})
            card(body, action((theme.equals(t) ? "●  " : "○  ") + t, () -> { theme = t; prefs.edit().putString("theme", t).apply(); render(); }));
        body.addView(title("Directory", 24));
        body.addView(text(status, 14, muted));
        card(body, action("Refresh FMHY index", () -> sync()));
        body.addView(text("Unofficial companion • v0.2\nNo account or analytics. Resource index cached locally. External websites have their own privacy policies.", 14, muted));
    }
}
