package net.pocket.fmhy;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.Gravity;
import android.widget.*;

/** Colours and small view factories shared by the screens. */
final class Ui {
    static final class Theme {
        String name;
        int bg0, bg1, panel, panel2, stroke, fg, muted, accent, accent2, warn, bad, heroA, heroB;
        boolean dark = true;
    }

    static Theme theme(String name) {
        Theme t = new Theme();
        t.name = name;
        t.warn = 0xFFF5A623;
        t.bad = 0xFFFF5C6C;
        if (name.equals("Light")) {
            t.dark = false;
            t.bg0 = t.bg1 = 0xFFF1F5F9; t.panel = 0xFFFFFFFF; t.panel2 = 0xFFE8EEF5; t.stroke = 0xFFDCE3EC;
            t.fg = 0xFF172136; t.muted = 0xFF526174; t.accent = 0xFF087E65; t.accent2 = 0xFF6B3FD6;
            t.heroA = 0xFF6B3FD6; t.heroB = 0xFF087E65;
        } else if (name.equals("Terminal")) {
            t.bg0 = t.bg1 = 0xFF000000; t.panel = 0xFF0B120C; t.panel2 = 0xFF111C13; t.stroke = 0xFF1D3B22;
            t.fg = 0xFFE6FFE9; t.muted = 0xFF8FB596; t.accent = 0xFF65FF88; t.accent2 = 0xFFFFD166;
            t.heroA = 0xFF12301A; t.heroB = 0xFF2F8F43;
        } else {
            t.bg0 = 0xFF090C16; t.bg1 = 0xFF150E2C; t.panel = 0xFF151A2C; t.panel2 = 0xFF1F2440; t.stroke = 0xFF2A3050;
            t.fg = 0xFFFFFFFF; t.muted = 0xFFA3A9C2; t.accent = 0xFF35E8DA; t.accent2 = 0xFF9B6BFF;
            t.heroA = 0xFF35208F; t.heroB = 0xFF168F9A;
        }
        return t;
    }

    static final int[] TINTS = {0xFF35E8DA, 0xFFA66BFF, 0xFFFF8A5C, 0xFF5CA8FF, 0xFFFF6BB5, 0xFF7BE06A};

    final Context cx;
    final Theme t;
    final float d;

    Ui(Context cx, Theme t) { this.cx = cx; this.t = t; d = cx.getResources().getDisplayMetrics().density; }

    int dp(float v) { return (int) (v * d + .5f); }
    static int alpha(int c, int a) { return (c & 0x00FFFFFF) | (a << 24); }

    GradientDrawable shape(int fill, int stroke, float radiusDp, float strokeDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0) g.setStroke(Math.max(1, dp(strokeDp)), stroke);
        return g;
    }

    GradientDrawable background() {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{t.bg0, t.bg1});
        return g;
    }

    TextView text(String s, float sp, int color, boolean bold) {
        TextView v = new TextView(cx);
        v.setText(s);
        v.setTextSize(sp);
        v.setTextColor(color);
        if (bold) v.setTypeface(null, Typeface.BOLD);
        return v;
    }

    ImageView icon(int res, int color, float sizeDp) {
        ImageView v = new ImageView(cx);
        v.setImageResource(res);
        v.setColorFilter(color, PorterDuff.Mode.SRC_IN);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return v;
    }

    TextView pill(String s, int fill, int fg) {
        TextView v = text(s, 11, fg, true);
        v.setSingleLine(true);
        v.setPadding(dp(8), dp(3), dp(8), dp(3));
        v.setBackground(shape(fill, 0, 12, 0));
        return v;
    }

    /** Rounded square holding an emoji or a letter. */
    TextView tile(String s, int fill, int fg, int sizeDp, float sp) {
        TextView v = text(s, sp, fg, true);
        v.setGravity(Gravity.CENTER);
        v.setBackground(shape(fill, 0, 12, 0));
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return v;
    }

    static int tint(String name) { return TINTS[Math.abs(name.hashCode()) % TINTS.length]; }

    static String letter(String name) {
        for (int i = 0; i < name.length(); i++) if (Character.isLetterOrDigit(name.charAt(i))) return name.substring(i, i + 1).toUpperCase();
        return "#";
    }

    /** Gradient banner with a couple of soft mountain shapes, like the Explore card in the design. */
    static final class Hero extends Drawable {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path clip = new Path(), tri = new Path();
        final int c1, c2;
        final float r;

        Hero(int c1, int c2, float radiusPx) { this.c1 = c1; this.c2 = c2; this.r = radiusPx; }

        @Override public void draw(Canvas cv) {
            Rect b = getBounds();
            float w = b.width(), h = b.height();
            clip.reset();
            clip.addRoundRect(new RectF(b), r, r, Path.Direction.CW);
            cv.save();
            cv.clipPath(clip);
            p.setShader(new LinearGradient(b.left, b.top, b.right, b.bottom, c1, c2, Shader.TileMode.CLAMP));
            cv.drawRect(b, p);
            p.setShader(null);
            p.setColor(0x33000000);
            tri.reset(); tri.moveTo(b.left, b.bottom); tri.lineTo(b.left + w * .30f, b.top + h * .38f); tri.lineTo(b.left + w * .62f, b.bottom); tri.close();
            cv.drawPath(tri, p);
            p.setColor(0x2A000000);
            tri.reset(); tri.moveTo(b.left + w * .35f, b.bottom); tri.lineTo(b.left + w * .72f, b.top + h * .28f); tri.lineTo(b.right, b.bottom); tri.close();
            cv.drawPath(tri, p);
            p.setColor(0x22FFFFFF);
            cv.drawCircle(b.left + w * .80f, b.top + h * .26f, h * .10f, p);
            cv.restore();
        }

        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(ColorFilter f) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
