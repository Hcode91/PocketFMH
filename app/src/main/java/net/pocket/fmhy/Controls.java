package net.pocket.fmhy;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.SparseArray;
import android.view.*;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;

/**
 * Extra on-screen input drawn over a game: a full keyboard and a virtual mouse (trackpad, direct touch or
 * look-around). Both are sent to the page as ordinary DOM keyboard and mouse events.
 */
final class Controls {
    static final String[] MODES = {"Off", "Pad", "Touch", "Look"};
    static final String[] MODE_HELP = {
        "Mouse off: touches go straight to the game.",
        "Pad: drag to move the cursor, tap to click, hold then drag to drag, two-finger tap to right-click.",
        "Touch: the cursor jumps to your finger; touching clicks. Add a second finger to right-click.",
        "Look: drag to aim. Tap to click. Use the L and R buttons to shoot and aim."};

    static final String PM =
        "window.__pm=window.__pm||function(t,fx,fy,mx,my,b,bs){"
        + "var w=window.innerWidth,h=window.innerHeight,x=fx*w,y=fy*h;"
        + "var el=document.elementFromPoint(x,y)||document.body;"
        + "function mk(C,n,pt){try{var o={bubbles:true,cancelable:true,composed:true,view:window,clientX:x,clientY:y,screenX:x,screenY:y,button:b,buttons:bs,movementX:mx,movementY:my};"
        + "if(pt){o.pointerId=1;o.pointerType='mouse';o.isPrimary=true;o.width=1;o.height=1;o.pressure=bs?0.5:0}"
        + "el.dispatchEvent(new C(n,o))}catch(e){}}"
        + "var P=window.PointerEvent||MouseEvent,M=MouseEvent;"
        + "if(t=='move'){mk(P,'pointermove',1);mk(M,'mousemove')}"
        + "else if(t=='down'){mk(P,'pointerdown',1);mk(M,'mousedown');try{window.focus();if(el.focus)el.focus()}catch(e){}}"
        + "else if(t=='up'){mk(P,'pointerup',1);mk(M,'mouseup')}"
        + "else if(t=='click'){mk(M,'click');if(b==2)mk(M,'contextmenu')}};";

    final Activity act;
    final FrameLayout root;
    final WebView web;
    final String id;
    final SharedPreferences prefs;
    final FrameLayout under, over;
    final MouseLayer mouse;
    final KbView kb;
    final TextView kbPill, mousePill;
    final android.widget.LinearLayout pills;
    boolean padWanted = true;
    final FrameLayout mouseBtns;
    final Handler ui = new Handler(Looper.getMainLooper());
    View pad;
    int mode;
    float alpha;
    int held;           // bit 1 = left, bit 2 = right

    int dp(float v) { return (int) (v * act.getResources().getDisplayMetrics().density + .5f); }

    Controls(Activity act, FrameLayout root, WebView web, String id) {
        this.act = act;
        this.root = root;
        this.web = web;
        this.id = id;
        prefs = act.getSharedPreferences("pocket", 0);
        alpha = Math.max(0.15f, Math.min(1f, prefs.getInt("flashOpacity", 60) / 100f));
        mode = prefs.getInt("mm_" + id, 0);

        under = new FrameLayout(act);
        mouse = new MouseLayer();
        under.addView(mouse, new FrameLayout.LayoutParams(-1, -1));
        root.addView(under, 1, new FrameLayout.LayoutParams(-1, -1));

        over = new FrameLayout(act);
        kb = new KbView();
        kb.setVisibility(View.GONE);
        FrameLayout.LayoutParams kp = new FrameLayout.LayoutParams(Math.min(dp(640), act.getResources().getDisplayMetrics().widthPixels - dp(8)), dp(188), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        kp.bottomMargin = dp(4);
        over.addView(kb, kp);

        mouseBtns = new FrameLayout(act);
        mouseBtns.addView(new HoldBtn("L", 0), btnLp(0));
        mouseBtns.addView(new HoldBtn("R", 2), btnLp(70));
        FrameLayout.LayoutParams ml = new FrameLayout.LayoutParams(dp(60), dp(130), Gravity.END | Gravity.CENTER_VERTICAL);
        ml.rightMargin = dp(10);
        over.addView(mouseBtns, ml);

        kbPill = pill("KB");
        kbPill.setOnClickListener(v -> toggleKeyboard());
        mousePill = pill("");
        mousePill.setOnClickListener(v -> cycleMode());
        pills = new android.widget.LinearLayout(act);
        pills.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        android.widget.LinearLayout.LayoutParams q1 = new android.widget.LinearLayout.LayoutParams(-2, dp(40));
        q1.rightMargin = dp(8);
        pills.addView(kbPill, q1);
        android.widget.LinearLayout.LayoutParams q2 = new android.widget.LinearLayout.LayoutParams(-2, dp(40));
        q2.rightMargin = dp(8);
        pills.addView(mousePill, q2);
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(act);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(pills);
        FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        pl.setMargins(dp(60), dp(12), dp(8), 0);
        over.addView(hs, pl);
        root.addView(over, new FrameLayout.LayoutParams(-1, -1));
        applyMode(false);
    }

    FrameLayout.LayoutParams btnLp(int top) {
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(dp(60), dp(60), Gravity.TOP | Gravity.START);
        l.topMargin = dp(top);
        return l;
    }

    TextView pill(String t) {
        TextView v = new TextView(act);
        v.setText(t);
        v.setTextColor(Color.WHITE);
        v.setTextSize(12);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setGravity(Gravity.CENTER);
        v.setPadding(dp(12), 0, dp(12), 0);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0x66000000);
        g.setCornerRadius(dp(20));
        v.setBackground(g);
        return v;
    }

    void setPad(View p) { pad = p; updatePad(); }

    void setPadWanted(boolean on) { padWanted = on; updatePad(); }

    void updatePad() { if (pad != null) pad.setVisibility(padWanted && kb.getVisibility() != View.VISIBLE ? View.VISIBLE : View.GONE); }

    /** Adds a small extra button next to KB and Mouse. */
    TextView addPill(String text, View.OnClickListener l) {
        TextView t = pill(text);
        t.setOnClickListener(l);
        android.widget.LinearLayout.LayoutParams q = new android.widget.LinearLayout.LayoutParams(-2, dp(40));
        q.rightMargin = dp(8);
        pills.addView(t, q);
        return t;
    }

    void setOpacity(int pct) { alpha = Math.max(0.15f, Math.min(1f, pct / 100f)); kb.invalidate(); for (int i = 0; i < mouseBtns.getChildCount(); i++) mouseBtns.getChildAt(i).invalidate(); }

    void toggleKeyboard() {
        boolean show = kb.getVisibility() != View.VISIBLE;
        if (!show) kb.releaseAll();
        kb.setVisibility(show ? View.VISIBLE : View.GONE);
        updatePad();
        kbPill.setBackground(pillBg(show));
    }

    GradientDrawable pillBg(boolean on) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(on ? 0xCC35E8DA : 0x66000000);
        g.setCornerRadius(dp(20));
        return g;
    }

    void cycleMode() {
        mode = (mode + 1) % MODES.length;
        prefs.edit().putInt("mm_" + id, mode).apply();
        applyMode(true);
    }

    void applyMode(boolean say) {
        mousePill.setText("Mouse: " + MODES[mode]);
        mousePill.setBackground(pillBg(mode != 0));
        mouseBtns.setVisibility(mode == 0 ? View.GONE : View.VISIBLE);
        mouse.reset();
        mouse.invalidate();
        if (say) Toast.makeText(act, MODE_HELP[mode], Toast.LENGTH_LONG).show();
    }

    void releaseAll() {
        kb.releaseAll();
        mouse.releaseAll();
    }

    // ------------------------------------------------------------------ mouse events

    void pm(String type, float x, float y, float mx, float my, int button) {
        int w = Math.max(1, mouse.getWidth()), h = Math.max(1, mouse.getHeight());
        String js = PM + "window.__pm('" + type + "'," + (x / w) + "," + (y / h) + "," + mx + "," + my + "," + button + "," + held + ");";
        web.post(() -> web.evaluateJavascript(js, null));
    }

    void down(int button) { held |= button == 2 ? 2 : 1; pm("down", mouse.cx, mouse.cy, 0, 0, button); }
    void up(int button) { held &= ~(button == 2 ? 2 : 1); pm("up", mouse.cx, mouse.cy, 0, 0, button); }
    void click(int button) { down(button); up(button); pm("click", mouse.cx, mouse.cy, 0, 0, button); }

    final class MouseLayer extends View {
        float cx, cy, lastX, lastY, downX, downY, mdx, mdy;
        long downT;
        boolean moved, dragging, two, posted;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path arrow = new Path();
        final Runnable longPress = () -> { if (!moved && !two) { dragging = true; down(0); invalidate(); } };
        final Runnable flush = () -> {
            posted = false;
            if (mdx != 0 || mdy != 0 || mode == 2) { pm("move", cx, cy, mdx, mdy, 0); mdx = 0; mdy = 0; }
        };

        MouseLayer() { super(Controls.this.act); }

        void reset() {
            if (getWidth() > 0) { cx = getWidth() / 2f; cy = getHeight() / 2f; }
            releaseAll();
        }

        void releaseAll() {
            removeCallbacks(longPress);
            if ((held & 1) != 0) up(0);
            if ((held & 2) != 0) up(2);
            dragging = false;
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) { cx = w / 2f; cy = h / 2f; }

        void move(float dx, float dy) {
            mdx += dx; mdy += dy;
            if (!posted) { posted = true; postDelayed(flush, 16); }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (mode == 0) return false;
            float sens = mode == 3 ? 1.3f : 1.7f;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = lastX = e.getX(); downY = lastY = e.getY();
                    downT = System.currentTimeMillis();
                    moved = false; dragging = false; two = false;
                    if (mode == 2) { cx = downX; cy = downY; pm("move", cx, cy, 0, 0, 0); down(0); }
                    else postDelayed(longPress, 450);
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                    two = true;
                    removeCallbacks(longPress);
                    if (mode == 2 && (held & 1) != 0) up(0);
                    click(2);
                    break;
                case MotionEvent.ACTION_MOVE: {
                    float x = e.getX(), y = e.getY(), dx = x - lastX, dy = y - lastY;
                    lastX = x; lastY = y;
                    if (!moved && Math.hypot(x - downX, y - downY) > dp(8)) { moved = true; removeCallbacks(longPress); }
                    if (mode == 2) { cx = x; cy = y; move(0, 0); }
                    else if (moved) {
                        if (mode == 1) { cx = Math.max(0, Math.min(getWidth(), cx + dx * sens)); cy = Math.max(0, Math.min(getHeight(), cy + dy * sens)); move(dx * sens, dy * sens); }
                        else move(dx * sens, dy * sens);
                    }
                    invalidate();
                    break;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    removeCallbacks(longPress);
                    if (mode == 2) { if ((held & 1) != 0) up(0); if (!moved && !two && e.getActionMasked() == MotionEvent.ACTION_UP) pm("click", cx, cy, 0, 0, 0); }
                    else if (dragging) up(0);
                    else if (!moved && !two && e.getActionMasked() == MotionEvent.ACTION_UP && System.currentTimeMillis() - downT < 350) click(0);
                    dragging = false;
                    invalidate();
                    break;
                default:
                    break;
            }
            return true;
        }

        @Override protected void onDraw(Canvas c) {
            if (mode != 1) return;
            arrow.reset();
            float s = dp(1);
            arrow.moveTo(cx, cy);
            arrow.lineTo(cx, cy + 20 * s);
            arrow.lineTo(cx + 5 * s, cy + 15 * s);
            arrow.lineTo(cx + 9 * s, cy + 23 * s);
            arrow.lineTo(cx + 12 * s, cy + 21.5f * s);
            arrow.lineTo(cx + 8 * s, cy + 14 * s);
            arrow.lineTo(cx + 15 * s, cy + 14 * s);
            arrow.close();
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.WHITE);
            c.drawPath(arrow, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2);
            p.setColor(Color.BLACK);
            c.drawPath(arrow, p);
        }
    }

    /** Round button that holds a mouse button while touched. */
    final class HoldBtn extends View {
        final String label;
        final int button;
        boolean on;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        HoldBtn(String label, int button) { super(Controls.this.act); this.label = label; this.button = button; }

        @Override public boolean onTouchEvent(MotionEvent e) {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) { if (!on) { on = true; down(button); invalidate(); } }
            else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) { if (on) { on = false; up(button); invalidate(); } }
            return true;
        }

        @Override protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = Math.min(cx, cy) - 2;
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.argb((int) (alpha * (on ? 190 : 70)), 255, 255, 255));
            c.drawCircle(cx, cy, r, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(3);
            p.setColor(Color.argb((int) (alpha * 160), 255, 255, 255));
            c.drawCircle(cx, cy, r, p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.argb((int) (alpha * 255), 255, 255, 255));
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(r * 0.8f);
            c.drawText(label, cx, cy - (p.descent() + p.ascent()) / 2, p);
        }
    }

    // ------------------------------------------------------------------ keyboard

    static final class K {
        final String label, key, code, kc;
        final float w;
        final boolean mod;
        boolean on, pressed;
        final RectF r = new RectF();
        K(String label, String key, String code, int kc, float w, boolean mod) { this.label = label; this.key = key; this.code = code; this.kc = String.valueOf(kc); this.w = w; this.mod = mod; }
    }

    static K ch(String c) { return new K(c.toUpperCase(), c, "Key" + c.toUpperCase(), 65 + (c.charAt(0) - 'a'), 1, false); }
    static K dg(String c) { return new K(c, c, "Digit" + c, 48 + (c.charAt(0) - '0'), 1, false); }

    final class KbView extends View {
        final ArrayList<ArrayList<K>> rows = new ArrayList<>();
        final SparseArray<K> active = new SparseArray<>();
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        K shift, ctrl, alt;

        KbView() {
            super(Controls.this.act);
            ArrayList<K> r1 = new ArrayList<>();
            r1.add(new K("Esc", "Escape", "Escape", 27, 1.4f, false));
            for (String d : "1234567890".split("")) r1.add(dg(d));
            r1.add(new K("Bksp", "Backspace", "Backspace", 8, 1.6f, false));
            ArrayList<K> r2 = new ArrayList<>();
            r2.add(new K("Tab", "Tab", "Tab", 9, 1.4f, false));
            for (String c : "qwertyuiop".split("")) r2.add(ch(c));
            ArrayList<K> r3 = new ArrayList<>();
            for (String c : "asdfghjkl".split("")) r3.add(ch(c));
            r3.add(new K("Enter", "Enter", "Enter", 13, 1.8f, false));
            ArrayList<K> r4 = new ArrayList<>();
            shift = new K("Shift", "Shift", "ShiftLeft", 16, 1.6f, true);
            r4.add(shift);
            for (String c : "zxcvbnm".split("")) r4.add(ch(c));
            r4.add(new K(",", ",", "Comma", 188, 1, false));
            r4.add(new K(".", ".", "Period", 190, 1, false));
            r4.add(new K("↑", "ArrowUp", "ArrowUp", 38, 1, false));
            ArrayList<K> r5 = new ArrayList<>();
            ctrl = new K("Ctrl", "Control", "ControlLeft", 17, 1.5f, true);
            alt = new K("Alt", "Alt", "AltLeft", 18, 1.5f, true);
            r5.add(ctrl);
            r5.add(alt);
            r5.add(new K("Space", " ", "Space", 32, 5f, false));
            r5.add(new K("←", "ArrowLeft", "ArrowLeft", 37, 1, false));
            r5.add(new K("↓", "ArrowDown", "ArrowDown", 40, 1, false));
            r5.add(new K("→", "ArrowRight", "ArrowRight", 39, 1, false));
            rows.add(r1); rows.add(r2); rows.add(r3); rows.add(r4); rows.add(r5);
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            float gap = dp(3), rh = (h - gap * (rows.size() + 1)) / rows.size();
            for (int i = 0; i < rows.size(); i++) {
                ArrayList<K> row = rows.get(i);
                float total = 0;
                for (K k : row) total += k.w;
                float usable = w - gap * (row.size() + 1), x = gap;
                float y = gap + i * (rh + gap);
                for (K k : row) { float kw = usable * k.w / total; k.r.set(x, y, x + kw, y + rh); x += kw + gap; }
            }
        }

        K hit(float x, float y) {
            for (ArrayList<K> row : rows) for (K k : row) if (k.r.contains(x, y)) return k;
            return null;
        }

        String keyFor(K k) { return shift.on && k.key.length() == 1 && Character.isLetter(k.key.charAt(0)) ? k.key.toUpperCase() : k.key; }

        void fire(K k, boolean down) {
            KeyPad.sendDom(web, down, keyFor(k), k.code, k.kc, shift.on, ctrl.on, alt.on);
        }

        void releaseAll() {
            for (int i = 0; i < active.size(); i++) { K k = active.valueAt(i); if (k.pressed) { k.pressed = false; fire(k, false); } }
            active.clear();
            for (K m : new K[]{shift, ctrl, alt}) if (m.on) { m.on = false; fire(m, false); }
            invalidate();
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            int a = e.getActionMasked(), idx = e.getActionIndex();
            if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_POINTER_DOWN) {
                K k = hit(e.getX(idx), e.getY(idx));
                if (k != null) {
                    active.put(e.getPointerId(idx), k);
                    if (k.mod) { k.on = !k.on; fire(k, k.on); }
                    else { k.pressed = true; fire(k, true); }
                    invalidate();
                }
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_POINTER_UP || a == MotionEvent.ACTION_CANCEL) {
                if (a == MotionEvent.ACTION_CANCEL) { releaseAllTouches(); return true; }
                K k = active.get(e.getPointerId(idx));
                active.remove(e.getPointerId(idx));
                if (k != null && k.pressed) { k.pressed = false; fire(k, false); }
                invalidate();
            }
            return true;
        }

        void releaseAllTouches() {
            for (int i = 0; i < active.size(); i++) { K k = active.valueAt(i); if (k.pressed) { k.pressed = false; fire(k, false); } }
            active.clear();
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.argb((int) (alpha * 150), 0, 0, 0));
            c.drawRoundRect(0, 0, getWidth(), getHeight(), dp(10), dp(10), p);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            for (ArrayList<K> row : rows) for (K k : row) {
                boolean hot = k.pressed || k.on;
                p.setStyle(Paint.Style.FILL);
                p.setColor(hot ? Color.argb(230, 53, 232, 218) : Color.argb((int) (alpha * 90 + 30), 255, 255, 255));
                c.drawRoundRect(k.r, dp(6), dp(6), p);
                p.setColor(hot ? Color.BLACK : Color.argb((int) (alpha * 200 + 55), 255, 255, 255));
                p.setTextSize(k.label.length() > 2 ? k.r.height() * 0.34f : k.r.height() * 0.46f);
                String t = shift.on && k.label.length() == 1 ? k.label : (k.label.length() == 1 && Character.isLetter(k.label.charAt(0)) ? k.label.toLowerCase() : k.label);
                c.drawText(t, k.r.centerX(), k.r.centerY() - (p.descent() + p.ascent()) / 2, p);
            }
        }
    }
}
