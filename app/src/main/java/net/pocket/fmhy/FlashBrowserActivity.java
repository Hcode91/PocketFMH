package net.pocket.fmhy;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.webkit.*;
import android.widget.*;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

/**
 * Browses a Flash site with Ruffle injected. Every .swf the page loads is noticed, and "Save game"
 * downloads it into the library so it can be played offline.
 */
public class FlashBrowserActivity extends Activity {
    WebView web;
    TextView addr;
    TextView save;
    ProgressBar bar;
    /** url -> flashvars, newest last. */
    final LinkedHashMap<String, String> found = new LinkedHashMap<>();
    final java.util.concurrent.ConcurrentHashMap<String, java.util.Map<String, String>> seenHeaders = new java.util.concurrent.ConcurrentHashMap<>();
    String ogImage = "", pageTitle = "";
    // game-link collector
    TextView games;
    final Handler ui = new Handler(Looper.getMainLooper());
    final ArrayList<FlashCatalog.Entry> entries = new ArrayList<>();
    final HashSet<String> seenUrl = new HashSet<>(), seenTitle = new HashSet<>();
    String siteKey = "";
    boolean collectQueued;
    boolean bootViaDocStart;
    final int bg = 0xFF090C16, panel = 0xFF151A2C, accent = 0xFF35E8DA, fg = 0xFFFFFFFF, muted = 0xFFA3A9C2;

    int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + .5f); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(bg);
        getWindow().setNavigationBarColor(bg);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(6), dp(6), dp(10), dp(6));
        top.setBackgroundColor(panel);
        ImageView close = new ImageView(this);
        close.setImageResource(R.drawable.ic_close);
        close.setColorFilter(fg);
        close.setPadding(dp(10), dp(10), dp(10), dp(10));
        close.setOnClickListener(v -> finish());
        top.addView(close, new LinearLayout.LayoutParams(dp(44), dp(44)));
        addr = new TextView(this);
        addr.setTextColor(muted);
        addr.setTextSize(13);
        addr.setSingleLine(true);
        addr.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(0, -2, 1);
        ap.leftMargin = dp(4);
        top.addView(addr, ap);
        games = new TextView(this);
        games.setText("Games 0");
        games.setTextSize(13);
        games.setTypeface(null, Typeface.BOLD);
        games.setTextColor(accent);
        games.setPadding(dp(12), dp(8), dp(12), dp(8));
        GradientDrawable gg = new GradientDrawable();
        gg.setColor(0xFF0B2B33);
        gg.setStroke(dp(1), accent);
        gg.setCornerRadius(dp(18));
        games.setBackground(gg);
        games.setVisibility(View.GONE);
        games.setOnClickListener(v -> openList());
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(-2, -2);
        gp.rightMargin = dp(8);
        top.addView(games, gp);
        save = new TextView(this);
        save.setText("Save game");
        save.setTextSize(13);
        save.setTypeface(null, Typeface.BOLD);
        save.setTextColor(0xFF06121A);
        save.setPadding(dp(14), dp(8), dp(14), dp(8));
        GradientDrawable sg = new GradientDrawable();
        sg.setColor(accent);
        sg.setCornerRadius(dp(18));
        save.setBackground(sg);
        save.setVisibility(View.GONE);
        save.setOnClickListener(v -> saveGame());
        top.addView(save);
        root.addView(top, new LinearLayout.LayoutParams(-1, -2));

        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        root.addView(bar, new LinearLayout.LayoutParams(-1, dp(3)));

        web = new WebView(this);
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setSupportMultipleWindows(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);

        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(web, FlashWeb.BOOT, Collections.singleton("*"));
            bootViaDocStart = true;
        }

        web.setOnScrollChangeListener((v, x, y, ox, oy) -> queueCollect(500));
        queueCollect(2500);

        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onProgressChanged(WebView v, int p) { bar.setProgress(p); bar.setVisibility(p >= 100 ? View.INVISIBLE : View.VISIBLE); }
        });
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (FlashWeb.HOST.equals(u.getHost())) return FlashWeb.serve(FlashBrowserActivity.this, u);
                String path = u.getPath() == null ? "" : u.getPath().toLowerCase(Locale.ROOT);
                if (path.endsWith(".swf")) {
                    try { if (r.getRequestHeaders() != null) seenHeaders.put(u.toString(), new java.util.HashMap<>(r.getRequestHeaders())); } catch (Throwable ignored) { }
                    note(u.toString(), "");
                }
                return null;
            }

            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                String sch = r.getUrl().getScheme();
                return !("http".equals(sch) || "https".equals(sch));
            }

            @Override public void onPageStarted(WebView v, String url, Bitmap icon) {
                synchronized (found) { found.clear(); }
                ogImage = "";
                runOnUiThread(() -> { save.setVisibility(View.GONE); save.setText("Save game"); });
                addr.setText(url);
                if (!bootViaDocStart) v.evaluateJavascript(FlashWeb.BOOT, null);
            }

            @Override public void onPageFinished(WebView v, String url) {
                addr.setText(v.getTitle() == null || v.getTitle().isEmpty() ? url : v.getTitle());
                for (int delay : new int[]{800, 2500, 6000, 12000}) v.postDelayed(() -> scan(), delay);
            }
        });

        String url = getIntent().getStringExtra("url");
        web.loadUrl(url == null || url.isEmpty() ? "https://flashmuseum.net/" : url);
    }

    void queueCollect(long delay) {
        if (collectQueued) return;
        collectQueued = true;
        ui.postDelayed(() -> { collectQueued = false; collect(); }, delay);
    }

    static String originOf(String u) {
        try { Uri x = Uri.parse(u); return x.getScheme() + "://" + x.getHost() + (x.getPort() > 0 ? ":" + x.getPort() : ""); } catch (Exception e) { return ""; }
    }

    /** Looks for game-page links on whatever is on screen right now and adds them to this site's list. */
    void collect() {
        if (web == null) return;
        queueCollect(2000);
        final String url = web.getUrl();
        if (url == null || !url.startsWith("http") || FlashWeb.HOST.equals(Uri.parse(url).getHost())) return;
        final String key = originOf(url);
        web.evaluateJavascript(FlashCatalogActivity.EXTRACT + "(false)", value -> {
            try {
                if (value == null || value.equals("null") || web == null) return;
                if (!key.equals(siteKey)) {
                    siteKey = key;
                    entries.clear(); seenUrl.clear(); seenTitle.clear();
                    for (FlashCatalog.Entry e : FlashCatalog.load(this, key)) { entries.add(e); seenUrl.add(FlashCatalog.normUrl(e.url)); seenTitle.add(FlashCatalog.norm(e.title)); }
                }
                JSONObject j = new JSONObject(String.valueOf(new JSONTokener(value).nextValue()));
                JSONArray g = j.optJSONArray("games");
                int fresh = 0;
                if (g != null) for (int i = 0; i < g.length(); i++) {
                    JSONObject o = g.getJSONObject(i);
                    FlashCatalog.Entry e = new FlashCatalog.Entry();
                    e.url = o.optString("u");
                    e.title = o.optString("t").trim();
                    e.thumb = o.optString("i");
                    e.site = key;
                    String ku = FlashCatalog.normUrl(e.url), kt = FlashCatalog.norm(e.title);
                    if (e.url.isEmpty() || seenUrl.contains(ku) || (!kt.isEmpty() && seenTitle.contains(kt))) continue;
                    if (FlashCatalog.normUrl(url).equals(ku)) continue;
                    entries.add(e);
                    seenUrl.add(ku);
                    if (!kt.isEmpty()) seenTitle.add(kt);
                    fresh++;
                }
                if (fresh > 0) FlashCatalog.save(this, key, entries);
                if (!entries.isEmpty()) {
                    games.setVisibility(View.VISIBLE);
                    games.setText("Games " + entries.size());
                }
            } catch (Exception ignored) { }
        });
    }

    void openList() {
        if (siteKey.isEmpty()) return;
        String host = Uri.parse(siteKey).getHost();
        startActivity(new Intent(this, FlashCatalogActivity.class).putExtra("site", siteKey).putExtra("name", host == null ? siteKey : host.replaceFirst("^www\\.", "")));
    }

    /** Records a SWF the page asked for. Called from WebView's network thread. */
    void note(String url, String vars) {
        boolean isNew;
        synchronized (found) {
            isNew = !found.containsKey(url);
            if (isNew || !vars.isEmpty()) found.put(url, vars);
        }
        if (isNew) runOnUiThread(() -> refreshButton());
    }

    void refreshButton() {
        int n;
        synchronized (found) { n = found.size(); }
        if (n > 0) {
            save.setVisibility(View.VISIBLE);
            save.setText(n > 1 ? "Save game (" + n + ")" : "Save game");
        }
    }

    void scan() {
        if (web == null) return;
        web.evaluateJavascript(FlashWeb.SCAN, value -> {
            try {
                if (value == null || value.equals("null")) return;
                Object o = new JSONTokener(value).nextValue();
                JSONObject j = new JSONObject(String.valueOf(o));
                pageTitle = j.optString("title");
                String og = j.optString("og");
                if (!og.isEmpty()) ogImage = og;
                JSONArray a = j.optJSONArray("items");
                if (a != null) for (int i = 0; i < a.length(); i++) {
                    JSONObject it = a.getJSONObject(i);
                    String u = it.optString("u");
                    if (u.startsWith("http") && !Uri.parse(u).getHost().equals(FlashWeb.HOST)) note(u, it.optString("v"));
                }
            } catch (Exception ignored) { }
        });
    }

    void saveGame() {
        final ArrayList<String> urls;
        synchronized (found) { urls = new ArrayList<>(found.keySet()); }
        if (urls.isEmpty()) return;
        Collections.reverse(urls);
        if (urls.size() == 1) { download(urls.get(0)); return; }
        String[] labels = new String[urls.size()];
        for (int i = 0; i < labels.length; i++) {
            String last = Uri.parse(urls.get(i)).getLastPathSegment();
            labels[i] = (last == null ? urls.get(i) : last) + "\n" + Uri.parse(urls.get(i)).getHost();
        }
        new AlertDialog.Builder(this).setTitle("Which file is the game?").setItems(labels, (d, w) -> download(urls.get(w))).show();
    }

    void download(String swfUrl) {
        final String page = web.getUrl() == null ? "" : web.getUrl();
        final String ua = web.getSettings().getUserAgentString();
        final String cookie = CookieManager.getInstance().getCookie(swfUrl);
        final String title = pageTitle.isEmpty() ? web.getTitle() : pageTitle;
        final String vars;
        synchronized (found) { vars = found.get(swfUrl) == null ? "" : found.get(swfUrl); }
        final String og = ogImage;
        Bitmap shot = null;
        try {
            shot = Bitmap.createBitmap(Math.max(1, web.getWidth()), Math.max(1, web.getHeight()), Bitmap.Config.ARGB_8888);
            web.draw(new Canvas(shot));
        } catch (Throwable t) { shot = null; }
        final Bitmap fshot = shot;
        save.setText("Saving…");
        save.setEnabled(false);
        new Thread(() -> {
            try {
                FlashLib.Game g = FlashLib.saveDownloaded(this, swfUrl, page, title, vars, ua, cookie, og, fshot, seenHeaders.get(swfUrl));
                runOnUiThread(() -> { save.setEnabled(true); save.setText("Saved ✓"); Toast.makeText(this, "Saved “" + g.title + "” to your Flash library", Toast.LENGTH_LONG).show(); });
            } catch (Exception e) {
                runOnUiThread(() -> { save.setEnabled(true); save.setText("Save game"); Toast.makeText(this, "Could not save: " + e.getMessage(), Toast.LENGTH_LONG).show(); });
            }
        }).start();
    }

    @Override public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override protected void onPause() { super.onPause(); if (web != null) web.onPause(); }
    @Override protected void onResume() { super.onResume(); if (web != null) web.onResume(); }

    @Override protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        if (web != null) { web.stopLoading(); web.destroy(); web = null; }
        super.onDestroy();
    }
}
