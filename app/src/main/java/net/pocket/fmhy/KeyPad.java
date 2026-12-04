package net.pocket.fmhy;

import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.*;
import android.webkit.WebView;
import android.widget.FrameLayout;

/** On-screen keys drawn over the game. Presses are sent to the WebView as real key events, so Ruffle sees a normal keyboard. */
final class KeyPad {
    static final String[] IDS = {"arrows", "wasd", "arrows_only", "none"};
    static final String[] NAMES = {"Arrows + Space / Z / X / C", "WASD + Space / E / Q / Shift", "Arrows only", "No on-screen keys (touch only)"};

    static int index(String id) {
        for (int i = 0; i < IDS.length; i++) if (IDS[i].equals(id)) return i;
        return 0;
    }

    /** Sends a key to the game as a keyboard event with explicit key/code/keyCode, the same for press and release. */
    static void send(WebView target, int action, int code) {
        String[] k = dom(code);
        if (k == null) return;
        sendDom(target, action == KeyEvent.ACTION_DOWN, k[0], k[1], k[2], false, false, false);
    }

    static void sendDom(WebView target, boolean down, String key, String code, String keyCode, boolean shift, boolean ctrl, boolean alt) {
        String js = "(function(){var N=" + keyCode + ";function f(t){try{var e=new KeyboardEvent('" + (down ? "keydown" : "keyup") + "',{key:'"
            + key.replace("\\", "\\\\").replace("'", "\\'") + "',code:'" + code + "',bubbles:true,cancelable:true,composed:true,shiftKey:" + shift + ",ctrlKey:" + ctrl + ",altKey:" + alt + "});"
            + "Object.defineProperty(e,'keyCode',{get:function(){return N}});Object.defineProperty(e,'which',{get:function(){return N}});"
            + "t.dispatchEvent(e)}catch(x){}}f(window.__player||document.activeElement||document.body)})()";
        target.post(() -> target.evaluateJavascript(js, null));
    }

    /** DOM names for the keys the pad uses: {key, code, keyCode}. */
    static String[] dom(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP: return new String[]{"ArrowUp", "ArrowUp", "38"};
            case KeyEvent.KEYCODE_DPAD_DOWN: return new String[]{"ArrowDown", "ArrowDown", "40"};
            case KeyEvent.KEYCODE_DPAD_LEFT: return new String[]{"ArrowLeft", "ArrowLeft", "37"};
            case KeyEvent.KEYCODE_DPAD_RIGHT: return new String[]{"ArrowRight", "ArrowRight", "39"};
            case KeyEvent.KEYCODE_SPACE: return new String[]{" ", "Space", "32"};
            case KeyEvent.KEYCODE_SHIFT_LEFT: return new String[]{"Shift", "ShiftLeft", "16"};
            default:
                if (code >= KeyEvent.KEYCODE_A && code <= KeyEvent.KEYCODE_Z) {
                    char ch = (char) ('a' + (code - KeyEvent.KEYCODE_A));
                    return new String[]{String.valueOf(ch), "Key" + Character.toUpperCase(ch), String.valueOf(65 + (code - KeyEvent.KEYCODE_A))};
                }
                return null;
        }
    }

    /** Lifts every held key on the overlay (used when the game is paused or a menu opens). */
    static void releaseAll(ViewGroup overlay) {
        if (overlay == null) return;
        for (int i = 0; i < overlay.getChildCount(); i++) {
            View v = overlay.getChildAt(i);
            if (v instanceof DPad) ((DPad) v).apply(new boolean[4]);
            else if (v instanceof Btn) ((Btn) v).release();
            else if (v instanceof ViewGroup) releaseAll((ViewGroup) v);
        }
    }

    /** Four-direction pad: slide a finger around it, diagonals press two keys. */
    static final class DPad extends View {
        final WebView target;
        final int[] keys;     // up, down, left, right
        final boolean[] down = new boolean[4];
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path tri = new Path();
        final float alpha;
        boolean touching;
        final Runnable watchdog = new Runnable() {
            @Override public void run() {
                boolean any = false;
                for (boolean b : down) any |= b;
                if (any && !touching) apply(new boolean[4]);
                if (any) postDelayed(this, 200);
            }
        };

        DPad(Context c, WebView target, int[] keys, float alpha) { super(c); this.target = target; this.keys = keys; this.alpha = alpha; }

        @Override protected void onDetachedFromWindow() { super.onDetachedFromWindow(); apply(new boolean[4]); }
        @Override protected void onWindowVisibilityChanged(int vis) { super.onWindowVisibilityChanged(vis); if (vis != View.VISIBLE) apply(new boolean[4]); }

        void apply(boolean[] want) {
            for (int i = 0; i < 4; i++) {
                if (want[i] != down[i]) {
                    send(target, want[i] ? KeyEvent.ACTION_DOWN : KeyEvent.ACTION_UP, keys[i]);
                    down[i] = want[i];
                }
            }
            invalidate();
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL || a == MotionEvent.ACTION_OUTSIDE) { touching = false; apply(new boolean[4]); return true; }
            if (a == MotionEvent.ACTION_DOWN) { touching = true; removeCallbacks(watchdog); postDelayed(watchdog, 200); }
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = Math.min(cx, cy);
            float dx = e.getX() - cx, dy = e.getY() - cy, dead = r * 0.25f;
            apply(new boolean[]{dy < -dead, dy > dead, dx < -dead, dx > dead});
            return true;
        }

        @Override protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = Math.min(cx, cy) - 2;
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.argb((int) (alpha * 70), 255, 255, 255));
            c.drawCircle(cx, cy, r, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(3);
            p.setColor(Color.argb((int) (alpha * 140), 255, 255, 255));
            c.drawCircle(cx, cy, r, p);
            p.setStyle(Paint.Style.FILL);
            float s = r * 0.22f, d = r * 0.62f;
            for (int i = 0; i < 4; i++) {
                p.setColor(Color.argb((int) (alpha * (down[i] ? 255 : 150)), 255, 255, 255));
                tri.reset();
                if (i == 0) { tri.moveTo(cx, cy - d - s); tri.lineTo(cx - s, cy - d + s); tri.lineTo(cx + s, cy - d + s); }
                else if (i == 1) { tri.moveTo(cx, cy + d + s); tri.lineTo(cx - s, cy + d - s); tri.lineTo(cx + s, cy + d - s); }
                else if (i == 2) { tri.moveTo(cx - d - s, cy); tri.lineTo(cx - d + s, cy - s); tri.lineTo(cx - d + s, cy + s); }
                else { tri.moveTo(cx + d + s, cy); tri.lineTo(cx + d - s, cy - s); tri.lineTo(cx + d - s, cy + s); }
                tri.close();
                c.drawPath(tri, p);
            }
        }
    }

    /** Round button that holds one key while touched. */
    static final class Btn extends View {
        final WebView target;
        final int key;
        final String label;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final float alpha;
        boolean on;

        Btn(Context c, WebView target, String label, int key, float alpha) { super(c); this.target = target; this.label = label; this.key = key; this.alpha = alpha; }

        void release() { if (on) { on = false; send(target, KeyEvent.ACTION_UP, key); invalidate(); } }

        @Override protected void onDetachedFromWindow() { super.onDetachedFromWindow(); release(); }
        @Override protected void onWindowVisibilityChanged(int vis) { super.onWindowVisibilityChanged(vis); if (vis != View.VISIBLE) release(); }

        @Override public boolean onTouchEvent(MotionEvent e) {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_POINTER_DOWN) {
                if (!on) { on = true; target.requestFocus(); send(target, KeyEvent.ACTION_DOWN, key); invalidate(); }
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL || a == MotionEvent.ACTION_POINTER_UP) {
                if (on) { on = false; send(target, KeyEvent.ACTION_UP, key); invalidate(); }
            }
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
            p.setTextSize(label.length() > 2 ? r * 0.42f : r * 0.8f);
            c.drawText(label, cx, cy - (p.descent() + p.ascent()) / 2, p);
        }
    }

    static FrameLayout build(Context cx, WebView target, String layout, int opacityPct) {
        float d = cx.getResources().getDisplayMetrics().density;
        float alpha = Math.max(0.15f, Math.min(1f, opacityPct / 100f));
        FrameLayout overlay = new FrameLayout(cx);
        if (layout.equals("none")) return overlay;
        boolean wasd = layout.equals("wasd");
        int[] dirs = wasd
            ? new int[]{KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_D}
            : new int[]{KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT};
        FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams((int) (150 * d), (int) (150 * d), Gravity.BOTTOM | Gravity.START);
        pl.setMargins((int) (22 * d), 0, 0, (int) (22 * d));
        overlay.addView(new DPad(cx, target, dirs, alpha), pl);

        String[] labels;
        int[] codes;
        if (layout.equals("arrows_only")) {
            labels = new String[]{"SPACE"};
            codes = new int[]{KeyEvent.KEYCODE_SPACE};
        } else if (wasd) {
            labels = new String[]{"SPACE", "E", "Q", "SHIFT"};
            codes = new int[]{KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_E, KeyEvent.KEYCODE_Q, KeyEvent.KEYCODE_SHIFT_LEFT};
        } else {
            labels = new String[]{"SPACE", "Z", "X", "C"};
            codes = new int[]{KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_Z, KeyEvent.KEYCODE_X, KeyEvent.KEYCODE_C};
        }
        FrameLayout cluster = new FrameLayout(cx);
        cluster.setClipChildren(false);
        int[][] pos = {{118, 86, 66}, {54, 94, 58}, {124, 10, 58}, {56, 16, 58}};
        for (int i = 0; i < labels.length; i++) {
            FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams((int) (pos[i][2] * d), (int) (pos[i][2] * d), Gravity.TOP | Gravity.START);
            bl.setMargins((int) (pos[i][0] * d), (int) (pos[i][1] * d), 0, 0);
            cluster.addView(new Btn(cx, target, labels[i], codes[i], alpha), bl);
        }
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams((int) (190 * d), (int) (160 * d), Gravity.BOTTOM | Gravity.END);
        cl.setMargins(0, 0, (int) (18 * d), (int) (18 * d));
        overlay.addView(cluster, cl);
        return overlay;
    }
}
