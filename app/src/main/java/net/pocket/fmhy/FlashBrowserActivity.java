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
import android.view.ViewGroup;
import android.webkit.*;
import android.widget.*;
import androidx.webkit.ScriptHandler;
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
    FrameLayout stage;
    Controls controls;
    FitGame fit;
    View padView;
    boolean keysOn;
    volatile boolean adsOff = true;
    final Handler ui = new Handler(Looper.getMainLooper());
    final ArrayList<FlashCatalog.Entry> entries = new ArrayList<>();
    final HashSet<String> seenUrl = new HashSet<>(), seenTitle = new HashSet<>();
    String siteKey = "";
    // offline recording of HTML5 games
    volatile WebCache rec;
    String recId = "", recPage = "", uaStr = "";
    TextView recBtn;
    long lastRecUi;
    boolean collectQueued;
    boolean bootViaDocStart;
    androidx.webkit.ScriptHandler bootHandler;
    final DebugLog dbg = new DebugLog();
    // Unity WebGL builds seen on this page: kind (loader, framework, data, wasm) -> address, and documents loaded in frames
    final java.util.concurrent.ConcurrentHashMap<String, String> unity = new java.util.concurrent.ConcurrentHashMap<>();
    final java.util.concurrent.ConcurrentHashMap<String, String> unityReferer = new java.util.concurrent.ConcurrentHashMap<>();
    final java.util.List<String> frameDocs = java.util.Collections.synchronizedList(new ArrayList<>());
    boolean unitySaving;
    boolean safe, desktopUa = true;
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
        recBtn = new TextView(this);
        recBtn.setText("Offline save");
        recBtn.setTextSize(12);
        recBtn.setTypeface(null, Typeface.BOLD);
        recBtn.setTextColor(0xFFFFFFFF);
        recBtn.setPadding(dp(10), dp(8), dp(10), dp(8));
        GradientDrawable rg = new GradientDrawable();
        rg.setColor(0xFF2A2F4A);
        rg.setCornerRadius(dp(18));
        recBtn.setBackground(rg);
        recBtn.setOnClickListener(v -> { if (rec == null) startRecording(); else stopRecording(); });
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-2, -2);
        rp.rightMargin = dp(8);
        top.addView(recBtn, rp);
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
        TextView more = new TextView(this);
        more.setText("⋮");
        more.setTextColor(0xFFFFFFFF);
        more.setTextSize(22);
        more.setGravity(Gravity.CENTER);
        more.setOnClickListener(v -> menu());
        top.addView(more, new LinearLayout.LayoutParams(dp(40), dp(44)));
        root.addView(top, new LinearLayout.LayoutParams(-1, -2));

        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        root.addView(bar, new LinearLayout.LayoutParams(-1, dp(3)));

        web = new WebView(this);
        stage = new FrameLayout(this);
        stage.addView(web, new FrameLayout.LayoutParams(-1, -1));
        root.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);

        WebSettings s = web.getSettings();
        s.setUserAgentString(FlashWeb.DESKTOP_UA);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        uaStr = s.getUserAgentString();
        controls = new Controls(this, stage, web, "browser");
        fit = new FitGame(this, web, controls, null);
        adsOff = getSharedPreferences("pocket", 0).getBoolean("adblock", true);
        final TextView adsPill = controls.addPill("", null);
        adsPill.setOnClickListener(v -> {
            adsOff = !adsOff;
            getSharedPreferences("pocket", 0).edit().putBoolean("adblock", adsOff).apply();
            styleAds(adsPill);
            web.reload();
        });
        styleAds(adsPill);
        final TextView keysPill = controls.addPill("Keys", null);
        keysPill.setOnClickListener(v -> {
            keysOn = !keysOn;
            if (padView == null) {
                padView = KeyPad.build(this, web, "arrows", 60);
                stage.addView(padView, stage.indexOfChild(controls.over), new FrameLayout.LayoutParams(-1, -1));
                controls.setPad(padView);
            }
            controls.setPadWanted(keysOn);
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setColor(keysOn ? 0xCC35E8DA : 0x66000000);
            g.setCornerRadius(dp(20));
            keysPill.setBackground(g);
        });
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        // Pop-ups (new tabs from links and ads) open on their own screen instead of replacing the game.
        s.setSupportMultipleWindows(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);

        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            bootHandler = WebViewCompat.addDocumentStartJavaScript(web, FlashWeb.BOOT, Collections.singleton("*"));
            bootViaDocStart = true;
        }

        web.setDownloadListener((url, ua, cd, mime, len) -> {
            if (url == null || !url.startsWith("http")) { Toast.makeText(this, "Open this site from the directory to download this file", Toast.LENGTH_LONG).show(); return; }
            String page = web.getUrl();
            Library.prompt(this, Library.guessName(url, cd, mime), len, "Gaming / Emulation", (n, c) -> Library.enqueue(this, url, ua, page, mime, n, c));
        });
        web.setOnScrollChangeListener((v, x, y, ox, oy) -> queueCollect(500));
        queueCollect(2500);

        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, android.os.Message resultMsg) {
                if (!isUserGesture) { dbg.add("POPUP BLOCKED", "opened without a tap"); return false; }
                // Find out where the pop-up wants to go, then show it in the in-app browser.
                WebView probe = new WebView(FlashBrowserActivity.this);
                probe.setWebViewClient(new WebViewClient() {
                    boolean done;
                    void go(String url) {
                        if (done || url == null || !url.startsWith("http")) return;
                        done = true;
                        probe.stopLoading();
                        probe.post(probe::destroy);
                        if (AdBlock.adOnlyPage(Uri.parse(url))) { dbg.add("POPUP BLOCKED (ad)", url); return; }
                        dbg.add("POPUP", url);
                        startActivity(new android.content.Intent(FlashBrowserActivity.this, BrowserActivity.class).putExtra("url", url));
                    }
                    @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { go(r.getUrl().toString()); return true; }
                    @Override public void onPageStarted(WebView v, String url, android.graphics.Bitmap f) { go(url); }
                });
                WebView.WebViewTransport t = (WebView.WebViewTransport) resultMsg.obj;
                t.setWebView(probe);
                resultMsg.sendToTarget();
                return true;
            }
            @Override public void onProgressChanged(WebView v, int p) { bar.setProgress(p); bar.setVisibility(p >= 100 ? View.INVISIBLE : View.VISIBLE); }
            @Override public boolean onConsoleMessage(android.webkit.ConsoleMessage m) {
                dbg.add("CONSOLE " + m.messageLevel(), m.message() + "  (" + m.sourceId() + ":" + m.lineNumber() + ")");
                return false;
            }
        });
        NoServiceWorker.route(swRoute);
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) { return intercept(r); }

            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                String sch = r.getUrl().getScheme();
                if (adsOff && !safe && AdBlock.blockedHost(r.getUrl().getHost())) { dbg.add("NAVIGATION BLOCKED (ad site)", r.getUrl().toString()); return true; }
                // Even with ads allowed, an ad must never replace the page you're on (blank screen).
                if (r.isForMainFrame() && !r.hasGesture() && AdBlock.adOnlyPage(r.getUrl())) { dbg.add("NAVIGATION BLOCKED (ad took over the page)", r.getUrl().toString()); return true; }
                // Nothing may switch the whole page to another site on its own (ads and their tracking frames
                // do this): only a tap, or a redirect that follows one, can.
                if (r.isForMainFrame() && !r.hasGesture() && !(android.os.Build.VERSION.SDK_INT >= 24 && r.isRedirect())) {
                    String cur = v.getUrl();
                    String curHost = cur == null ? null : Uri.parse(cur).getHost();
                    if (curHost != null && !curHost.isEmpty() && !Urls.sameSite(curHost, r.getUrl().getHost())) {
                        dbg.add("NAVIGATION BLOCKED (another site tried to take over the page)", r.getUrl().toString());
                        return true;
                    }
                }
                if (r.isForMainFrame()) {
                    if (AdBlock.adOnlyPage(r.getUrl())) { dbg.add("NAVIGATION BLOCKED (ad or tracker page, after a tap)", r.getUrl().toString()); return true; }
                    String cur = v.getUrl();
                    String curHost = cur == null ? null : Uri.parse(cur).getHost();
                    if (curHost != null && !Urls.sameSite(curHost, r.getUrl().getHost()))
                        dbg.add("NAVIGATION to another site (tap " + r.hasGesture() + ")", r.getUrl().toString());
                }
                return !("http".equals(sch) || "https".equals(sch));
            }

            @Override public void onReceivedError(WebView v, WebResourceRequest r, android.webkit.WebResourceError e) {
                dbg.add("LOAD FAILED" + (r.isForMainFrame() ? " (page)" : ""), e.getErrorCode() + " " + e.getDescription() + "  " + r.getUrl());
            }

            @Override public void onReceivedHttpError(WebView v, WebResourceRequest r, WebResourceResponse resp) {
                dbg.add("HTTP " + resp.getStatusCode() + (r.isForMainFrame() ? " (page)" : ""), String.valueOf(r.getUrl()));
            }

            @Override public void onPageStarted(WebView v, String url, Bitmap icon) {
                // Safety net: if an ad or tracker page still replaced the page (some ways of doing it never reach
                // shouldOverrideUrlLoading), stop it and go straight back to the page you were on.
                if (url != null && url.startsWith("http") && AdBlock.adOnlyPage(Uri.parse(url)) && goodPage != null
                    && !Urls.sameSite(Uri.parse(goodPage).getHost(), Uri.parse(url).getHost())) {
                    dbg.add("PAGE TAKEOVER UNDONE (ad or tracker replaced the page)", url);
                    v.stopLoading();
                    final String back = goodPage;
                    v.post(() -> { if (web == null) return; if (web.canGoBack()) web.goBack(); else web.loadUrl(back); });
                    return;
                }
                if (url != null && url.startsWith("http") && !AdBlock.adOnlyPage(Uri.parse(url))) goodPage = url;
                dbg.clearForPage(url);
                synchronized (found) { found.clear(); }
                if (!unitySaving) { unity.clear(); unityReferer.clear(); frameDocs.clear(); }
                ogImage = "";
                runOnUiThread(() -> { save.setVisibility(View.GONE); save.setText("Save game"); });
                addr.setText(url);
                if (!bootViaDocStart && !safe) v.evaluateJavascript(FlashWeb.BOOT, null);
            }

            @Override public void onPageFinished(WebView v, String url) {
                if (fit != null && !safe) fit.pageFinished();
                addr.setText(v.getTitle() == null || v.getTitle().isEmpty() ? url : v.getTitle());
                for (int delay : new int[]{800, 2500, 6000, 12000}) v.postDelayed(() -> scan(), delay);
            }
        });

        String url = getIntent().getStringExtra("url");
        if (url != null && url.matches("(?i)^https?:?/.*")) url = Urls.clean(url);
        web.loadUrl(url == null || url.isEmpty() ? "https://flashmuseum.net/" : url);
    }

    // ---------------------------------------------------------------- offline copy of HTML5 games

    void startRecording() {
        final String url = web.getUrl();
        if (url == null || !url.startsWith("http")) return;
        Flashpoint.check(this, web.getTitle(), new String[]{url}, () -> confirmRecording(url));
    }

    /** Rough "site" of a host: the last two labels (three for names like x.co.uk). */
    static String site(String host) {
        if (host == null) return "";
        String[] p = host.toLowerCase(Locale.ROOT).split("\\.");
        if (p.length <= 2) return host.toLowerCase(Locale.ROOT);
        boolean cc = p[p.length - 1].length() == 2 && p[p.length - 2].length() <= 3;
        int k = cc && p.length >= 3 ? 3 : 2;
        StringBuilder sb = new StringBuilder();
        for (int i = p.length - k; i < p.length; i++) sb.append(i > p.length - k ? "." : "").append(p[i]);
        return sb.toString();
    }

    /**
     * The game's own page when this page shows the game in a frame (as CrazyGames, Poki and similar portals do):
     * the latest frame document from a different site than the portal, else the deepest frame that isn't the portal's
     * own game wrapper. Null when the game isn't in a frame.
     */
    String gameFrame() {
        String top = web.getUrl();
        String topSite = top == null ? "" : site(Uri.parse(top).getHost());
        ArrayList<String> docs;
        synchronized (frameDocs) { docs = new ArrayList<>(frameDocs); }
        for (int i = docs.size() - 1; i >= 0; i--) {
            Uri u = Uri.parse(docs.get(i));
            String h = u.getHost();
            if (h == null || AdBlock.blockedHost(h) || AdBlock.adOnlyPage(u) || h.contains("google") || h.contains("privacy") || h.contains("consent")) continue;
            if (!site(h).equals(topSite)) return docs.get(i);
        }
        for (int i = docs.size() - 1; i >= 0; i--) {
            Uri u = Uri.parse(docs.get(i));
            String h = u.getHost(), path = u.getPath() == null ? "" : u.getPath();
            if (h == null || AdBlock.blockedHost(h) || AdBlock.adOnlyPage(u)) continue;
            if (h.startsWith("games.") && site(h).equals(topSite) && path.endsWith("index.html")) continue;
            if (path.length() > 1) return docs.get(i);
        }
        return null;
    }

    void confirmRecording(String url) {
        final String frame = gameFrame();
        if (frame != null && !frame.equals(url)) {
            Uri f = Uri.parse(frame);
            new AlertDialog.Builder(this).setTitle("Save this game for offline")
                .setItems(new String[]{"Record the game on its own page (recommended)\n" + f.getHost(), "Record this whole page\n" + Uri.parse(url).getHost()},
                    (d, w) -> beginRecording(w == 0 ? frame : url))
                .setNegativeButton("Cancel", null).show();
            return;
        }
        beginRecording(url);
    }

    WebResourceResponse intercept(WebResourceRequest r) {
        Uri u = r.getUrl();
        FlashWeb.noteSiteRuffle(u);
        if (FlashWeb.HOST.equals(u.getHost())) return FlashWeb.serve(FlashBrowserActivity.this, u);
        dbg.request(u.toString());
        noteUnity(r);
        // While saving a game on its own page, portal helper code (like CrazyGames') would switch itself off
        // because the portal isn't around it, and the game would wait for it forever. Use the offline stand-in.
        if (rec != null) {
            WebResourceResponse off = AdBlock.offline(u);
            if (off != null) { dbg.add("OFFLINE STAND-IN", u.toString()); return off; }
        }
        String path = u.getPath() == null ? "" : u.getPath().toLowerCase(Locale.ROOT);
        if (path.endsWith(".swf")) {
            try { if (r.getRequestHeaders() != null) seenHeaders.put(u.toString(), new java.util.HashMap<>(r.getRequestHeaders())); } catch (Throwable ignored) { }
            note(u.toString(), "");
        }
        if (adsOff && !safe) {
            WebResourceResponse ad = AdBlock.intercept(u);
            if (ad != null) { dbg.add(ad.getStatusCode() == 200 ? "AD SCRIPT REPLACED" : "AD BLOCKED", u.toString()); return ad; }
        }
        WebCache rc = rec;
        if (rc != null) { WebResourceResponse x = rc.handle(r, uaStr, true); if (x != null) return x; }
        return null;
    }

    ScriptHandler swOffHandler;
    /** Last real page shown (not an ad or tracker page), to return to if one takes over. */
    volatile String goodPage;
    final NoServiceWorker.Handler swRoute = this::intercept;

    /** While saving, service workers are turned off so every file the game loads passes through the recorder. */
    void serviceWorkersOff(boolean off) {
        if (off && swOffHandler == null && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT))
            swOffHandler = WebViewCompat.addDocumentStartJavaScript(web, NoServiceWorker.JS, Collections.singleton("*"));
        else if (!off && swOffHandler != null) { swOffHandler.remove(); swOffHandler = null; }
    }

    void beginRecording(String url) {
        new AlertDialog.Builder(this).setTitle("Save this game for offline")
            .setMessage("The page will reload. Then play the game for a minute or two, going through the menus and the first levels, so every file it needs is stored. Tap Stop when you're done.\n\nOnline games, and games that need a login or server, won't work offline.")
            .setPositiveButton("Start", (d, w) -> {
                recId = FlashLib.newId();
                recPage = url;
                WebCache c = new WebCache(WebCache.dir(this, recId));
                c.onChange = () -> {
                    long now = System.currentTimeMillis();
                    if (now - lastRecUi < 600) return;
                    lastRecUi = now;
                    runOnUiThread(() -> { WebCache x = rec; if (x != null) recBtn.setText("● " + x.count() + " files · " + (x.bytes / 1048576) + " MB · Stop"); });
                };
                rec = c;
                recBtn.setText("● 0 files · Stop");
                serviceWorkersOff(true);
                web.loadUrl(url);
            }).setNegativeButton("Cancel", null).show();
    }

    void stopRecording() {
        final WebCache rc = rec;
        rec = null;
        serviceWorkersOff(false);
        recBtn.setText("Offline save");
        if (rc == null) return;
        rc.save();
        Bitmap shot = null;
        try {
            shot = Bitmap.createBitmap(Math.max(1, web.getWidth()), Math.max(1, web.getHeight()), Bitmap.Config.ARGB_8888);
            web.draw(new Canvas(shot));
        } catch (Throwable t) { shot = null; }
        final Bitmap fshot = shot;
        final String id = recId, page = recPage;
        if (rc.count() == 0) {
            WebCache.deleteTree(rc.dir);
            Toast.makeText(this, "Nothing was recorded", Toast.LENGTH_SHORT).show();
            return;
        }
        final ArrayList<String> docs;
        final String busy;
        synchronized (rc) { docs = new ArrayList<>(rc.htmlDocs); }
        for (java.util.Iterator<String> it = docs.iterator(); it.hasNext(); ) if (AdBlock.adOnlyPage(Uri.parse(it.next()))) it.remove();
        busy = rc.busiestHost();
        Collections.sort(docs, (a, b) -> Boolean.compare(!Uri.parse(b).getHost().equals(busy), !Uri.parse(a).getHost().equals(busy)));
        if (docs.contains(page) && !AdBlock.adOnlyPage(Uri.parse(page))) { docs.remove(page); docs.add(0, page); }
        if (docs.isEmpty()) docs.add(page);
        while (docs.size() > 8) docs.remove(docs.size() - 1);
        String[] labels = new String[docs.size()];
        for (int i = 0; i < labels.length; i++) {
            Uri u = Uri.parse(docs.get(i));
            labels[i] = (i == 0 ? "Recommended: " : "") + u.getHost() + (u.getPath() == null ? "" : u.getPath());
        }
        new AlertDialog.Builder(this).setTitle("Which page starts the game?").setItems(labels, (d, w) -> {
            final String start = docs.get(w);
            final EditText e = new EditText(this);
            e.setSingleLine(true);
            String t = FlashLib.cleanTitle(pageTitle.isEmpty() ? web.getTitle() : pageTitle);
            e.setText(t.equals("Flash game") ? "" : t);
            FrameLayout box = new FrameLayout(this);
            box.setPadding(dp(20), dp(8), dp(20), 0);
            box.addView(e);
            new AlertDialog.Builder(this).setTitle("Name this game").setView(box).setPositiveButton("Save", (dd, k) -> {
                FlashLib.Game g = new FlashLib.Game();
                g.id = id;
                g.kind = "web";
                g.title = e.getText().toString().trim().isEmpty() ? "Web game" : e.getText().toString().trim();
                g.pageUrl = page;
                g.startUrl = start;
                g.layout = "none";
                g.added = System.currentTimeMillis();
                ArrayList<FlashLib.Game> list = FlashLib.load(this);
                list.add(g);
                FlashLib.save(this, list);
                FlashLib.saveThumb(this, id, ogImage, uaStr, fshot);
                Toast.makeText(this, "Saved “" + g.title + "”. Find it in your Flash library.", Toast.LENGTH_LONG).show();
            }).setNegativeButton("Discard", (dd, k) -> WebCache.deleteTree(rc.dir)).show();
        }).setNegativeButton("Discard", (d, w) -> WebCache.deleteTree(rc.dir)).show();
    }

    void menu() {
        String[] items = {"Debug report (share with Claude)", safe ? "Safe mode: ON (tap to turn off)" : "Safe mode (turn off ads filter, Flash emulator, Fit game)",
            desktopUa ? "Switch to mobile site" : "Switch to desktop site", "Reload", "Open in Chrome"};
        new AlertDialog.Builder(this).setItems(items, (d, w) -> {
            if (w == 0) report();
            else if (w == 1) setSafe(!safe);
            else if (w == 2) {
                desktopUa = !desktopUa;
                web.getSettings().setUserAgentString(desktopUa ? FlashWeb.DESKTOP_UA : null);
                uaStr = web.getSettings().getUserAgentString();
                dbg.add("SETTING", desktopUa ? "desktop site" : "mobile site");
                web.reload();
            } else if (w == 3) web.reload();
            else { try { startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(web.getUrl()))); } catch (Exception ignored) { } }
        }).show();
    }

    void setSafe(boolean on) {
        safe = on;
        dbg.add("SETTING", "safe mode " + (on ? "on" : "off"));
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            if (on && bootHandler != null) { bootHandler.remove(); bootHandler = null; }
            if (!on && bootHandler == null) bootHandler = WebViewCompat.addDocumentStartJavaScript(web, FlashWeb.BOOT, Collections.singleton("*"));
        }
        if (on && fit != null) { fit.stop(); web.evaluateJavascript(FitGame.JS + "window.__pfit(false)", null); }
        Toast.makeText(this, on ? "Safe mode on: no ad filter, no Flash emulator, no Fit game. Reloading…" : "Safe mode off. Reloading…", Toast.LENGTH_LONG).show();
        web.reload();
    }

    void report() {
        dbg.report(this, web, sb -> {
            sb.append("Safe mode: ").append(safe).append("\n");
            sb.append("Ad filter: ").append(adsOff && !safe ? "on" : "off").append("\n");
            sb.append("Desktop site: ").append(desktopUa).append("\n");
            sb.append("Fit game: ").append(fit != null && fit.on ? "on, zoom " + fit.k + ", item " + (fit.pick + 1) : "off").append("\n");
            synchronized (found) {
                sb.append("Flash files seen: ").append(found.isEmpty() ? "none" : "").append("\n");
                for (String u : found.keySet()) sb.append("   ").append(DebugLog.cut(u, 240)).append("\n");
            }
            sb.append("Game links collected on this site: ").append(entries.size()).append("\n");
        });
    }

    void styleAds(TextView t) {
        t.setText(adsOff ? "Ads: Blocked" : "Ads: Allowed");
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(adsOff ? 0xCC35E8DA : 0x66000000);
        g.setCornerRadius(dp(20));
        t.setBackground(g);
        t.setTextColor(adsOff ? 0xFF06121A : 0xFFFFFFFF);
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
        if (n > 0 || unityReady()) {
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

    // ---------------------------------------------------------------- Unity WebGL games

    static final java.util.regex.Pattern UNITY_FILE = java.util.regex.Pattern.compile(
        "(?i).*?\\.(loader\\.js|framework\\.js|data|wasm)(\\.br|\\.gz|\\.unityweb)?$");

    /** Notes Unity build files and the frame documents that may have loaded them. Network thread. */
    void noteUnity(WebResourceRequest r) {
        try {
            Uri u = r.getUrl();
            String path = u.getPath() == null ? "" : u.getPath();
            Map<String, String> h = r.getRequestHeaders();
            String accept = h == null ? "" : String.valueOf(h.get("Accept"));
            // Ad and tracker frames (cookie sync, analytics) are never the game, so they're not kept as candidates.
            if (!r.isForMainFrame() && accept.contains("text/html") && frameDocs.size() < 60 && !AdBlock.adOnlyPage(u)) frameDocs.add(u.toString());
            java.util.regex.Matcher m = UNITY_FILE.matcher(path);
            if (!m.matches()) return;
            String kind = m.group(1).toLowerCase(Locale.ROOT);
            kind = kind.startsWith("loader") ? "loader" : kind.startsWith("framework") ? "framework" : kind;
            if (kind.equals("data") && !path.contains("/Build/") && !path.toLowerCase(Locale.ROOT).contains("build")) return;
            boolean isNew = unity.put(kind, u.toString()) == null;
            String ref = h == null ? null : h.get("Referer");
            if (ref != null) unityReferer.put(kind, ref);
            if (isNew) { dbg.add("UNITY " + kind, u.toString()); runOnUiThread(this::refreshButton); }
        } catch (Exception ignored) { }
    }

    boolean unityReady() { return unity.containsKey("loader") && unity.containsKey("data") && unity.containsKey("wasm"); }

    /** The page that starts the Unity game: the latest frame document from the same site as the loader's Referer. */
    String unityPage() {
        String ref = unityReferer.containsKey("loader") ? unityReferer.get("loader") : unityReferer.get("framework");
        String refOrigin = ref == null ? "" : originOf(ref);
        String best = null;
        synchronized (frameDocs) {
            for (int i = frameDocs.size() - 1; i >= 0; i--) {
                String d = frameDocs.get(i);
                if (!refOrigin.isEmpty() && originOf(d).equals(refOrigin)) { best = d; break; }
            }
        }
        if (best == null && ref != null && Uri.parse(ref).getPath() != null && Uri.parse(ref).getPath().length() > 1) best = ref;
        if (best == null) best = web.getUrl();
        return best;
    }

    void saveUnity() {
        final String page = unityPage();
        final LinkedHashMap<String, String> files = new LinkedHashMap<>();
        for (String k : new String[]{"loader", "framework", "wasm", "data"}) if (unity.containsKey(k)) files.put(k, unity.get(k));
        final String title0 = FlashLib.cleanTitle(Flashpoint.cleanTitle(pageTitle.isEmpty() ? web.getTitle() : pageTitle));
        final String og = ogImage;
        final EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setText(title0.equals("Flash game") ? "" : title0);
        FrameLayout box = new FrameLayout(this);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        box.addView(e);
        new AlertDialog.Builder(this).setTitle("Save this Unity game for offline play")
            .setMessage("Downloads the game's files (often 20–100 MB), then opens the game once to collect the rest. Online-only games won't work offline.")
            .setView(box)
            .setPositiveButton("Download", (d, w) -> downloadUnity(page, files, e.getText().toString().trim().isEmpty() ? "Unity game" : e.getText().toString().trim(), og))
            .setNegativeButton("Cancel", null).show();
    }

    void downloadUnity(String page, LinkedHashMap<String, String> files, String title, String og) {
        final String id = FlashLib.newId();
        final WebCache c = new WebCache(WebCache.dir(this, id));
        final AlertDialog progress = new AlertDialog.Builder(this).setTitle(title).setMessage("Starting download…")
            .setCancelable(false).setNegativeButton("Cancel", null).show();
        final boolean[] cancelled = {false};
        progress.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v -> { cancelled[0] = true; progress.dismiss(); });
        final String ua = uaStr;
        dbg.add("UNITY SAVE", "page " + page);
        new Thread(() -> {
            HashMap<String, String> hdr = new HashMap<>();
            hdr.put("Referer", page);
            hdr.put("Origin", originOf(page));
            String failed = null;
            int i = 0;
            for (Map.Entry<String, String> f : files.entrySet()) {
                if (cancelled[0]) break;
                i++;
                final String label = "File " + i + " of " + files.size() + " (" + f.getKey() + ")";
                runOnUiThread(() -> progress.setMessage(label + "…"));
                WebCache.Meta m = c.fetch(f.getValue(), hdr, ua, (done, total) -> runOnUiThread(() ->
                    progress.setMessage(label + "\n" + (done / 1048576) + (total > 0 ? " of " + (total / 1048576) : "") + " MB")));
                if (m == null) { failed = f.getKey(); break; }
            }
            if (failed == null && !cancelled[0]) {
                HashMap<String, String> ph = new HashMap<>();
                String top = web == null ? "" : String.valueOf(web.getUrl());
                ph.put("Referer", top);
                if (c.fetch(page, ph, ua, null) == null) failed = "game page";
            }
            final String ff = failed;
            runOnUiThread(() -> {
                if (cancelled[0]) { WebCache.deleteTree(c.dir); return; }
                if (ff != null) {
                    progress.dismiss();
                    WebCache.deleteTree(c.dir);
                    new AlertDialog.Builder(this).setTitle("Download failed").setMessage("Couldn't download the " + ff + ". Make a debug report so it can be looked at.").setPositiveButton("OK", null).show();
                    return;
                }
                progress.setMessage("Opening the game once to collect its other files…");
                c.save();
                rec = c;
                recId = id;
                recPage = page;
                unitySaving = true;
                serviceWorkersOff(true);
                web.loadUrl(page);
                ui.postDelayed(() -> finishUnity(c, id, page, title, og, progress), 15000);
            });
        }).start();
    }

    void finishUnity(WebCache c, String id, String page, String title, String og, AlertDialog progress) {
        if (rec == c) rec = null;
        unitySaving = false;
        serviceWorkersOff(false);
        c.save();
        try { progress.dismiss(); } catch (Exception ignored) { }
        Bitmap shot = null;
        try {
            shot = Bitmap.createBitmap(Math.max(1, web.getWidth()), Math.max(1, web.getHeight()), Bitmap.Config.ARGB_8888);
            web.draw(new Canvas(shot));
        } catch (Throwable t) { shot = null; }
        FlashLib.Game g = new FlashLib.Game();
        g.id = id;
        g.kind = "web";
        g.title = title;
        g.pageUrl = page;
        g.startUrl = page;
        g.layout = "none";
        g.added = System.currentTimeMillis();
        ArrayList<FlashLib.Game> list = FlashLib.load(this);
        list.add(g);
        FlashLib.save(this, list);
        final Bitmap fs = shot;
        new Thread(() -> FlashLib.saveThumb(this, id, og, uaStr, fs)).start();
        dbg.add("UNITY SAVED", c.count() + " files, " + (c.bytes / 1048576) + " MB");
        new AlertDialog.Builder(this).setTitle("Saved “" + title + "”")
            .setMessage(c.count() + " files, " + (c.bytes / 1048576) + " MB. It's in your Flash library tab and plays without the internet.")
            .setPositiveButton("Play now", (d, w) -> startActivity(FlashLib.playIntent(this, g)))
            .setNegativeButton("Later", null).show();
    }

    void saveGame() {
        final ArrayList<String> urls;
        synchronized (found) { urls = new ArrayList<>(found.keySet()); }
        if (urls.isEmpty() && unityReady()) { saveUnity(); return; }
        if (!urls.isEmpty() && unityReady()) {
            new AlertDialog.Builder(this).setTitle("Which game?").setItems(new String[]{"The Unity game on this page", "A Flash file on this page"}, (d, w) -> {
                if (w == 0) saveUnity(); else saveFlash(urls);
            }).show();
            return;
        }
        saveFlash(urls);
    }

    void saveFlash(ArrayList<String> urls) {
        if (urls.isEmpty()) return;
        Collections.reverse(urls);
        String[] all = new String[urls.size() + 1];
        for (int i = 0; i < urls.size(); i++) all[i] = urls.get(i);
        all[urls.size()] = web.getUrl() == null ? "" : web.getUrl();
        Flashpoint.check(this, pageTitle.isEmpty() ? web.getTitle() : pageTitle, all, () -> pickAndDownload(urls));
    }

    void pickAndDownload(ArrayList<String> urls) {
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

    @Override protected void onPause() { super.onPause(); if (controls != null) controls.releaseAll(); if (padView instanceof ViewGroup) KeyPad.releaseAll((ViewGroup) padView); if (web != null) web.onPause(); }
    @Override protected void onResume() { super.onResume(); if (web != null) web.onResume(); }

    @Override protected void onDestroy() {
        NoServiceWorker.release(swRoute);
        ui.removeCallbacksAndMessages(null);
        if (fit != null) fit.stop();
        WebCache rc = rec;
        rec = null;
        if (rc != null) WebCache.deleteTree(rc.dir);
        if (web != null) { web.stopLoading(); web.destroy(); web = null; }
        super.onDestroy();
    }
}
