package net.pocket.fmhy;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.recyclerview.widget.RecyclerView;
import java.util.*;

/** Row models and the RecyclerView adapter that draws every screen. */
final class Rows {
    static final int TITLE = 0, TEXT = 1, KICKER = 2, GROUP = 3, NOTE = 4, HEAD = 5, HEADLINE = 6, SEARCHBAR = 7, HERO = 8, CATPAIR = 9,
        TILES = 10, CAT = 11, ITEM = 12, ACTION = 13, DHERO = 14, DTITLE = 15, WARN = 16, BUTTONS = 17, INFO = 18, LINKROW = 19, SPACE = 20, GAMES = 21;

    static final class Row {
        final int type;
        String s1 = "", s2 = "", s3 = "";
        int n;
        boolean b, b2;
        Directory.Item item;
        Runnable click, click2;
        ArrayList<Row> kids;
        ArrayList<String[]> kv;      // INFO rows, or pills {text, kind} for ITEM / DTITLE
        Row(int type) { this.type = type; }
    }

    static final class H extends RecyclerView.ViewHolder {
        final View[] v = new View[16];
        H(View root) { super(root); }
    }

    static final class Adapter extends RecyclerView.Adapter<H> {
        final Ui ui;
        ArrayList<Row> rows = new ArrayList<>();

        Adapter(Ui ui) { this.ui = ui; }

        void set(List<Row> r) { rows = new ArrayList<>(r); notifyDataSetChanged(); }

        @Override public int getItemCount() { return rows.size(); }
        @Override public int getItemViewType(int i) { return rows.get(i).type; }

        LinearLayout card(int fill, int stroke, float strokeDp, float radius, boolean horizontal) {
            LinearLayout l = new LinearLayout(ui.cx);
            l.setOrientation(horizontal ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
            if (horizontal) l.setGravity(Gravity.CENTER_VERTICAL);
            l.setBackground(ui.shape(fill, stroke, radius, strokeDp));
            l.setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14));
            return l;
        }

        LinearLayout.LayoutParams lp(int w, int h, float weight, int l, int t, int r, int b) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h, weight);
            p.setMargins(ui.dp(l), ui.dp(t), ui.dp(r), ui.dp(b));
            return p;
        }

        @Override public H onCreateViewHolder(ViewGroup parent, int type) {
            Ui u = ui;
            Ui.Theme t = u.t;
            View root;
            H h;
            int gap = 10;
            switch (type) {
                case TITLE: { TextView v = u.text("", 24, t.fg, true); v.setPadding(0, u.dp(4), 0, u.dp(6)); root = v; h = new H(root); h.v[0] = v; gap = 0; break; }
                case TEXT: { TextView v = u.text("", 14, t.muted, false); v.setPadding(u.dp(2), 0, u.dp(2), u.dp(8)); root = v; h = new H(root); h.v[0] = v; gap = 0; break; }
                case KICKER: { TextView v = u.text("", 12, t.muted, true); v.setPadding(u.dp(2), u.dp(10), 0, u.dp(8)); root = v; h = new H(root); h.v[0] = v; gap = 0; break; }
                case GROUP: { TextView v = u.text("", 14, t.accent, true); v.setPadding(u.dp(2), u.dp(10), 0, u.dp(8)); root = v; h = new H(root); h.v[0] = v; gap = 0; break; }
                case NOTE: { TextView v = u.text("", 13, t.muted, false); v.setPadding(u.dp(2), 0, u.dp(2), u.dp(10)); root = v; h = new H(root); h.v[0] = v; gap = 0; break; }
                case HEAD: {
                    LinearLayout l = new LinearLayout(u.cx);
                    l.setGravity(Gravity.CENTER_VERTICAL);
                    l.setPadding(u.dp(2), u.dp(10), u.dp(2), u.dp(8));
                    TextView a = u.text("", 19, t.fg, true), b = u.text("", 13, t.accent, true);
                    b.setPadding(u.dp(8), u.dp(4), 0, u.dp(4));
                    l.addView(a, lp(0, -2, 1, 0, 0, 0, 0));
                    l.addView(b);
                    root = l; h = new H(root); h.v[0] = a; h.v[1] = b; gap = 0; break;
                }
                case HEADLINE: { TextView v = u.text("", 30, t.fg, true); v.setPadding(0, u.dp(6), 0, u.dp(6)); root = v; h = new H(root); h.v[0] = v; gap = 0; break; }
                case SEARCHBAR: {
                    LinearLayout l = card(t.panel, t.accent, 1.5f, 28, true);
                    l.setMinimumHeight(u.dp(54));
                    l.setPadding(u.dp(16), u.dp(8), u.dp(16), u.dp(8));
                    l.addView(u.icon(R.drawable.ic_search, t.accent, 20));
                    TextView hint = u.text("", 15, t.muted, false);
                    l.addView(hint, lp(0, -2, 1, 12, 0, 8, 0));
                    l.addView(u.text("✦", 18, t.accent2, true));
                    root = l; h = new H(root); h.v[0] = hint; break;
                }
                case HERO: {
                    FrameLayout f = new FrameLayout(u.cx);
                    f.setBackground(new Ui.Hero(t.heroA, t.heroB, u.dp(20)));
                    f.setMinimumHeight(u.dp(150));
                    LinearLayout col = new LinearLayout(u.cx);
                    col.setOrientation(LinearLayout.VERTICAL);
                    col.setPadding(u.dp(18), u.dp(18), u.dp(64), u.dp(18));
                    TextView a = u.text("", 21, 0xFFFFFFFF, true), b = u.text("", 13, 0xDDFFFFFF, false);
                    col.addView(a);
                    col.addView(b, lp(-2, -2, 0, 0, 4, 0, 0));
                    FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-1, u.dp(150), Gravity.BOTTOM);
                    col.setGravity(Gravity.BOTTOM);
                    f.addView(col, cp);
                    FrameLayout btn = new FrameLayout(u.cx);
                    btn.setBackground(u.shape(t.accent2, 0, 18, 0));
                    ImageView ar = u.icon(R.drawable.ic_arrow_forward, 0xFFFFFFFF, 20);
                    f.addView(btn, new FrameLayout.LayoutParams(u.dp(36), u.dp(36), Gravity.BOTTOM | Gravity.END));
                    ((FrameLayout.LayoutParams) btn.getLayoutParams()).setMargins(0, 0, u.dp(16), u.dp(16));
                    btn.addView(ar, new FrameLayout.LayoutParams(u.dp(20), u.dp(20), Gravity.CENTER));
                    root = f; h = new H(root); h.v[0] = a; h.v[1] = b; break;
                }
                case CATPAIR: {
                    LinearLayout l = new LinearLayout(u.cx);
                    h = null;
                    LinearLayout[] cards = new LinearLayout[2];
                    View[] tiles = new View[2];
                    TextView[] ts = new TextView[2], ss = new TextView[2];
                    for (int i = 0; i < 2; i++) {
                        LinearLayout c = card(t.panel, Ui.alpha(t.accent2, 0x88), 1, 16, false);
                        TextView tile = u.tile("", Ui.alpha(t.accent2, 0x33), t.fg, 40, 20);
                        TextView a = u.text("", 15, t.fg, true), b = u.text("", 12, t.muted, false);
                        c.addView(tile);
                        c.addView(a, lp(-2, -2, 0, 0, 10, 0, 0));
                        c.addView(b, lp(-2, -2, 0, 0, 2, 0, 0));
                        l.addView(c, lp(0, -2, 1, i == 0 ? 0 : 5, 0, i == 0 ? 5 : 0, 0));
                        cards[i] = c; tiles[i] = tile; ts[i] = a; ss[i] = b;
                    }
                    root = l; h = new H(root);
                    h.v[0] = cards[0]; h.v[1] = tiles[0]; h.v[2] = ts[0]; h.v[3] = ss[0];
                    h.v[4] = cards[1]; h.v[5] = tiles[1]; h.v[6] = ts[1]; h.v[7] = ss[1];
                    break;
                }
                case TILES: {
                    LinearLayout l = new LinearLayout(u.cx);
                    h = null;
                    LinearLayout[] slots = new LinearLayout[5];
                    TextView[] tiles = new TextView[5], labels = new TextView[5];
                    for (int i = 0; i < 5; i++) {
                        LinearLayout s = new LinearLayout(u.cx);
                        s.setOrientation(LinearLayout.VERTICAL);
                        s.setGravity(Gravity.CENTER_HORIZONTAL);
                        TextView tile = u.tile("", t.panel2, t.fg, 56, 22);
                        tile.setBackground(u.shape(t.panel2, t.stroke, 16, 1));
                        TextView lab = u.text("", 12, t.muted, false);
                        lab.setSingleLine(true);
                        s.addView(tile);
                        s.addView(lab, lp(-2, -2, 0, 0, 6, 0, 0));
                        l.addView(s, lp(0, -2, 1, 2, 0, 2, 0));
                        slots[i] = s; tiles[i] = tile; labels[i] = lab;
                    }
                    root = l; h = new H(root);
                    for (int i = 0; i < 5; i++) { h.v[i * 3] = slots[i]; h.v[i * 3 + 1] = tiles[i]; h.v[i * 3 + 2] = labels[i]; }
                    gap = 6; break;
                }
                case CAT: {
                    LinearLayout c = card(t.panel, t.stroke, 1, 16, true);
                    TextView tile = u.tile("", t.panel2, t.fg, 46, 22);
                    c.addView(tile, lp(u.dp(46), u.dp(46), 0, 0, 0, 12, 0));
                    LinearLayout col = new LinearLayout(u.cx);
                    col.setOrientation(LinearLayout.VERTICAL);
                    TextView a = u.text("", 16, t.fg, true), b = u.text("", 13, t.muted, false);
                    col.addView(a);
                    col.addView(b);
                    c.addView(col, lp(0, -2, 1, 0, 0, 0, 0));
                    c.addView(u.text("›", 24, t.muted, false));
                    root = c; h = new H(root); h.v[0] = tile; h.v[1] = a; h.v[2] = b; break;
                }
                case ITEM: {
                    LinearLayout c = card(t.panel, t.stroke, 1, 16, true);
                    c.setPadding(u.dp(12), u.dp(12), u.dp(6), u.dp(12));
                    TextView av = u.tile("", 0, 0, 44, 20);
                    c.addView(av, lp(u.dp(44), u.dp(44), 0, 0, 0, 12, 0));
                    LinearLayout col = new LinearLayout(u.cx);
                    col.setOrientation(LinearLayout.VERTICAL);
                    TextView name = u.text("", 16, t.fg, true), desc = u.text("", 13, t.muted, false), path = u.text("", 12, t.muted, false);
                    name.setSingleLine(true); name.setEllipsize(TextUtils.TruncateAt.END);
                    desc.setMaxLines(2); desc.setEllipsize(TextUtils.TruncateAt.END);
                    path.setSingleLine(true); path.setEllipsize(TextUtils.TruncateAt.END);
                    LinearLayout chips = new LinearLayout(u.cx);
                    col.addView(name);
                    col.addView(desc, lp(-2, -2, 0, 0, 2, 0, 0));
                    col.addView(path, lp(-2, -2, 0, 0, 2, 0, 0));
                    col.addView(chips, lp(-2, -2, 0, 0, 6, 0, 0));
                    c.addView(col, lp(0, -2, 1, 0, 0, 0, 0));
                    ImageView bm = u.icon(R.drawable.ic_bookmark_border, t.muted, 24);
                    bm.setPadding(u.dp(8), u.dp(8), u.dp(8), u.dp(8));
                    c.addView(bm, lp(u.dp(40), u.dp(40), 0, 0, 0, 0, 0));
                    root = c; h = new H(root);
                    h.v[0] = av; h.v[1] = name; h.v[3] = desc; h.v[4] = path; h.v[5] = chips; h.v[6] = bm; break;
                }
                case ACTION: { LinearLayout c = card(t.panel, t.stroke, 1, 16, true); TextView a = u.text("", 15, t.accent, true); c.addView(a); root = c; h = new H(root); h.v[0] = a; break; }
                case DHERO: {
                    FrameLayout f = new FrameLayout(u.cx);
                    f.setBackground(new Ui.Hero(t.heroA, t.heroB, u.dp(20)));
                    f.setMinimumHeight(u.dp(150));
                    TextView av = u.tile("", 0, 0, 80, 36);
                    f.addView(av, new FrameLayout.LayoutParams(u.dp(80), u.dp(80), Gravity.CENTER));
                    root = f; h = new H(root); h.v[0] = av;
                    f.setLayoutParams(new RecyclerView.LayoutParams(-1, u.dp(150)));
                    break;
                }
                case DTITLE: {
                    LinearLayout c = new LinearLayout(u.cx);
                    c.setOrientation(LinearLayout.VERTICAL);
                    c.setPadding(u.dp(2), u.dp(4), u.dp(2), u.dp(4));
                    TextView name = u.text("", 26, t.fg, true), sub = u.text("", 13, t.muted, false);
                    LinearLayout chips = new LinearLayout(u.cx);
                    c.addView(name);
                    c.addView(sub, lp(-2, -2, 0, 0, 2, 0, 0));
                    c.addView(chips, lp(-2, -2, 0, 0, 10, 0, 0));
                    root = c; h = new H(root); h.v[1] = name; h.v[3] = sub; h.v[5] = chips; gap = 6; break;
                }
                case WARN: { LinearLayout c = card(Ui.alpha(t.warn, 0x22), t.warn, 1, 16, true); TextView a = u.text("", 14, t.fg, false); c.addView(a); root = c; h = new H(root); h.v[0] = a; break; }
                case BUTTONS: {
                    LinearLayout l = new LinearLayout(u.cx);
                    LinearLayout save = new LinearLayout(u.cx), open = new LinearLayout(u.cx);
                    save.setGravity(Gravity.CENTER); open.setGravity(Gravity.CENTER);
                    save.setBackground(u.shape(t.panel2, t.stroke, 24, 1));
                    open.setBackground(u.shape(t.accent, 0, 24, 0));
                    ImageView si = u.icon(R.drawable.ic_bookmark_border, t.fg, 20);
                    TextView st = u.text("", 15, t.fg, true);
                    save.addView(si);
                    save.addView(st, lp(-2, -2, 0, 8, 0, 0, 0));
                    int onAccent = t.dark ? 0xFF06121A : 0xFFFFFFFF;
                    TextView ot = u.text("Open Site", 15, onAccent, true);
                    open.addView(ot);
                    open.addView(u.icon(R.drawable.ic_open, onAccent, 18), lp(u.dp(18), u.dp(18), 0, 8, 0, 0, 0));
                    l.addView(save, lp(0, u.dp(50), 1, 0, 0, 5, 0));
                    l.addView(open, lp(0, u.dp(50), 1, 5, 0, 0, 0));
                    root = l; h = new H(root); h.v[0] = save; h.v[1] = si; h.v[2] = st; h.v[3] = open; break;
                }
                case INFO: { LinearLayout c = card(t.panel, t.stroke, 1, 16, false); root = c; h = new H(root); h.v[0] = c; break; }
                case LINKROW: {
                    LinearLayout c = card(t.panel, t.stroke, 1, 16, true);
                    LinearLayout col = new LinearLayout(u.cx);
                    col.setOrientation(LinearLayout.VERTICAL);
                    TextView a = u.text("", 15, t.fg, true), b = u.text("", 12, t.muted, false);
                    b.setSingleLine(true); b.setEllipsize(TextUtils.TruncateAt.END);
                    col.addView(a);
                    col.addView(b);
                    c.addView(col, lp(0, -2, 1, 0, 0, 8, 0));
                    c.addView(u.icon(R.drawable.ic_open, t.muted, 20));
                    root = c; h = new H(root); h.v[0] = a; h.v[1] = b; break;
                }
                case GAMES: {
                    LinearLayout l = new LinearLayout(u.cx);
                    FrameLayout[] frames = new FrameLayout[2];
                    LinearLayout[] cards = new LinearLayout[2];
                    ImageView[] imgs = new ImageView[2];
                    TextView[] letters = new TextView[2], titles = new TextView[2], subs = new TextView[2];
                    for (int i = 0; i < 2; i++) {
                        LinearLayout c = card(t.panel, t.stroke, 1, 16, false);
                        c.setPadding(u.dp(8), u.dp(8), u.dp(8), u.dp(10));
                        FrameLayout fr = new FrameLayout(u.cx);
                        fr.setClipToOutline(true);
                        ImageView img = new ImageView(u.cx);
                        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
                        TextView letter = u.text("", 36, t.fg, true);
                        letter.setGravity(Gravity.CENTER);
                        fr.addView(img, new FrameLayout.LayoutParams(-1, -1));
                        fr.addView(letter, new FrameLayout.LayoutParams(-1, -1));
                        c.addView(fr, lp(-1, u.dp(104), 0, 0, 0, 0, 0));
                        TextView ti = u.text("", 14, t.fg, true), su = u.text("", 12, t.muted, false);
                        ti.setSingleLine(true); ti.setEllipsize(TextUtils.TruncateAt.END);
                        su.setSingleLine(true);
                        c.addView(ti, lp(-2, -2, 0, 2, 8, 2, 0));
                        c.addView(su, lp(-2, -2, 0, 2, 2, 2, 0));
                        l.addView(c, lp(0, -2, 1, i == 0 ? 0 : 5, 0, i == 0 ? 5 : 0, 0));
                        cards[i] = c; frames[i] = fr; imgs[i] = img; letters[i] = letter; titles[i] = ti; subs[i] = su;
                    }
                    root = l; h = new H(root);
                    for (int i = 0; i < 2; i++) { h.v[i * 5] = cards[i]; h.v[i * 5 + 1] = imgs[i]; h.v[i * 5 + 2] = letters[i]; h.v[i * 5 + 3] = titles[i]; h.v[i * 5 + 4] = subs[i]; h.v[10 + i] = frames[i]; }
                    break;
                }
                default: { View v = new View(u.cx); root = v; h = new H(root); gap = 0; break; }
            }
            RecyclerView.LayoutParams p = new RecyclerView.LayoutParams(-1, type == DHERO ? u.dp(150) : -2);
            p.bottomMargin = u.dp(gap);
            root.setLayoutParams(p);
            return h;
        }

        void pills(LinearLayout box, ArrayList<String[]> list) {
            box.removeAllViews();
            Ui.Theme t = ui.t;
            if (list == null || list.isEmpty()) { box.setVisibility(View.GONE); return; }
            box.setVisibility(View.VISIBLE);
            for (String[] p : list) {
                int c = p[1].equals("new") ? t.accent : p[1].equals("warn") ? t.warn : p[1].equals("bad") ? t.bad : t.accent2;
                TextView v = ui.pill(p[0], Ui.alpha(c, 0x33), c);
                box.addView(v, lp(-2, -2, 0, 0, 0, 6, 0));
            }
        }

        @Override public void onBindViewHolder(H h, int pos) {
            Row r = rows.get(pos);
            Ui u = ui;
            Ui.Theme t = u.t;
            View root = h.itemView;
            root.setOnClickListener(null);
            root.setClickable(false);
            switch (r.type) {
                case TITLE: { TextView v = (TextView) h.v[0]; v.setText(r.s1); v.setTextSize(r.n > 0 ? r.n : 24); break; }
                case TEXT: { TextView v = (TextView) h.v[0]; v.setText(r.s1); v.setTextSize(r.n > 0 ? r.n : 14); v.setTextColor(r.b ? t.fg : t.muted); break; }
                case KICKER: case GROUP: case NOTE: ((TextView) h.v[0]).setText(r.s1); break;
                case HEAD: {
                    ((TextView) h.v[0]).setText(r.s1);
                    TextView b = (TextView) h.v[1];
                    b.setText(r.s2);
                    b.setVisibility(r.s2.isEmpty() ? View.GONE : View.VISIBLE);
                    b.setOnClickListener(x -> { if (r.click != null) r.click.run(); });
                    break;
                }
                case HEADLINE: {
                    String a = "The free internet,\nin your pocket.";
                    SpannableString sp = new SpannableString(a);
                    int i = a.indexOf("free internet,");
                    sp.setSpan(new ForegroundColorSpan(t.accent), i, i + 14, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    int j = a.indexOf("pocket.");
                    sp.setSpan(new ForegroundColorSpan(t.accent2), j, j + 7, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    ((TextView) h.v[0]).setText(sp);
                    break;
                }
                case SEARCHBAR: ((TextView) h.v[0]).setText(r.s1); root.setOnClickListener(x -> r.click.run()); break;
                case HERO: ((TextView) h.v[0]).setText(r.s1); ((TextView) h.v[1]).setText(r.s2); root.setOnClickListener(x -> r.click.run()); break;
                case CATPAIR: {
                    for (int i = 0; i < 2; i++) {
                        View card = h.v[i * 4];
                        if (r.kids == null || i >= r.kids.size()) { card.setVisibility(View.INVISIBLE); card.setOnClickListener(null); continue; }
                        Row k = r.kids.get(i);
                        card.setVisibility(View.VISIBLE);
                        ((TextView) h.v[i * 4 + 1]).setText(k.s3);
                        ((TextView) h.v[i * 4 + 2]).setText(k.s1);
                        ((TextView) h.v[i * 4 + 3]).setText(k.s2);
                        card.setOnClickListener(x -> k.click.run());
                    }
                    break;
                }
                case TILES: {
                    for (int i = 0; i < 5; i++) {
                        View slot = h.v[i * 3];
                        if (r.kids == null || i >= r.kids.size()) { slot.setVisibility(View.INVISIBLE); slot.setOnClickListener(null); continue; }
                        Row k = r.kids.get(i);
                        slot.setVisibility(View.VISIBLE);
                        ((TextView) h.v[i * 3 + 1]).setText(k.s3);
                        ((TextView) h.v[i * 3 + 2]).setText(k.s1);
                        slot.setOnClickListener(x -> k.click.run());
                    }
                    break;
                }
                case CAT: {
                    ((TextView) h.v[0]).setText(r.s3);
                    ((TextView) h.v[1]).setText(r.s1);
                    ((TextView) h.v[2]).setText(r.s2);
                    root.setOnClickListener(x -> r.click.run());
                    break;
                }
                case ITEM: {
                    Directory.Item it = r.item;
                    int tint = Ui.tint(it.name);
                    TextView av = (TextView) h.v[0];
                    av.setText(Ui.letter(it.name));
                    av.setTextColor(tint);
                    av.setBackground(u.shape(Ui.alpha(tint, 0x33), 0, 12, 0));
                    TextView name = (TextView) h.v[1];
                    name.setText(r.s1);
                    if (r.b) {
                        Drawable d = name.getResources().getDrawable(R.drawable.ic_check_circle).mutate();
                        d.setBounds(0, 0, u.dp(16), u.dp(16));
                        d.setColorFilter(t.accent, PorterDuff.Mode.SRC_IN);
                        name.setCompoundDrawables(null, null, d, null);
                        name.setCompoundDrawablePadding(u.dp(6));
                    } else name.setCompoundDrawables(null, null, null, null);
                    TextView desc = (TextView) h.v[3];
                    desc.setText(r.s2);
                    desc.setVisibility(r.s2.isEmpty() ? View.GONE : View.VISIBLE);
                    TextView path = (TextView) h.v[4];
                    path.setText(r.s3);
                    path.setVisibility(r.s3.isEmpty() ? View.GONE : View.VISIBLE);
                    pills((LinearLayout) h.v[5], r.kv);
                    ImageView bm = (ImageView) h.v[6];
                    bm.setImageResource(r.b2 ? R.drawable.ic_bookmark : R.drawable.ic_bookmark_border);
                    bm.setColorFilter(r.b2 ? t.accent : t.muted, PorterDuff.Mode.SRC_IN);
                    bm.setOnClickListener(x -> r.click2.run());
                    root.setOnClickListener(x -> r.click.run());
                    break;
                }
                case ACTION: ((TextView) h.v[0]).setText(r.s1); root.setOnClickListener(x -> r.click.run()); break;
                case DHERO: {
                    int tint = Ui.tint(r.s1);
                    TextView av = (TextView) h.v[0];
                    av.setText(Ui.letter(r.s1));
                    av.setTextColor(0xFFFFFFFF);
                    av.setBackground(u.shape(Ui.alpha(0xFF000000, 0x55), Ui.alpha(tint, 0xCC), 20, 2));
                    break;
                }
                case DTITLE: {
                    TextView name = (TextView) h.v[1];
                    name.setText(r.s1);
                    if (r.b) {
                        Drawable d = name.getResources().getDrawable(R.drawable.ic_check_circle).mutate();
                        d.setBounds(0, 0, u.dp(22), u.dp(22));
                        d.setColorFilter(t.accent, PorterDuff.Mode.SRC_IN);
                        name.setCompoundDrawables(null, null, d, null);
                        name.setCompoundDrawablePadding(u.dp(8));
                    } else name.setCompoundDrawables(null, null, null, null);
                    ((TextView) h.v[3]).setText(r.s2);
                    pills((LinearLayout) h.v[5], r.kv);
                    break;
                }
                case WARN: ((TextView) h.v[0]).setText(r.s1); break;
                case BUTTONS: {
                    ((ImageView) h.v[1]).setImageResource(r.b2 ? R.drawable.ic_bookmark : R.drawable.ic_bookmark_border);
                    ((ImageView) h.v[1]).setColorFilter(r.b2 ? t.accent : t.fg, PorterDuff.Mode.SRC_IN);
                    ((TextView) h.v[2]).setText(r.b2 ? "Saved" : "Save");
                    h.v[0].setOnClickListener(x -> r.click2.run());
                    h.v[3].setOnClickListener(x -> r.click.run());
                    break;
                }
                case INFO: {
                    LinearLayout box = (LinearLayout) h.v[0];
                    box.removeAllViews();
                    for (int i = 0; i < r.kv.size(); i++) {
                        String[] kv = r.kv.get(i);
                        if (i > 0) {
                            View line = new View(u.cx);
                            line.setBackgroundColor(t.stroke);
                            box.addView(line, lp(-1, 1, 0, 0, 10, 0, 10));
                        }
                        LinearLayout row = new LinearLayout(u.cx);
                        TextView k = u.text(kv[0], 14, t.muted, false), v = u.text(kv[1], 14, t.fg, false);
                        v.setGravity(Gravity.END);
                        row.addView(k, lp(u.dp(104), -2, 0, 0, 0, 0, 0));
                        row.addView(v, lp(0, -2, 1, 0, 0, 0, 0));
                        box.addView(row);
                    }
                    break;
                }
                case LINKROW: ((TextView) h.v[0]).setText(r.s1); ((TextView) h.v[1]).setText(r.s2); root.setOnClickListener(x -> r.click.run()); break;
                case GAMES: {
                    for (int i = 0; i < 2; i++) {
                        View card = h.v[i * 5];
                        if (r.kids == null || i >= r.kids.size()) { card.setVisibility(View.INVISIBLE); card.setOnClickListener(null); card.setOnLongClickListener(null); continue; }
                        Row k = r.kids.get(i);
                        card.setVisibility(View.VISIBLE);
                        Bitmap bmp = k.s3.isEmpty() ? null : BitmapFactory.decodeFile(k.s3);
                        int tint = Ui.tint(k.s1);
                        ImageView img = (ImageView) h.v[i * 5 + 1];
                        TextView letter = (TextView) h.v[i * 5 + 2];
                        FrameLayout fr = (FrameLayout) h.v[10 + i];
                        fr.setBackground(u.shape(Ui.alpha(tint, 0x33), 0, 12, 0));
                        img.setImageBitmap(bmp);
                        letter.setText(bmp == null ? Ui.letter(k.s1) : "");
                        letter.setTextColor(tint);
                        ((TextView) h.v[i * 5 + 3]).setText(k.s1);
                        ((TextView) h.v[i * 5 + 4]).setText(k.s2);
                        card.setOnClickListener(x -> k.click.run());
                        card.setOnLongClickListener(x -> { k.click2.run(); return true; });
                    }
                    break;
                }
                default: {
                    ViewGroup.LayoutParams p = root.getLayoutParams();
                    p.height = u.dp(r.n);
                    root.setLayoutParams(p);
                }
            }
        }
    }
}
