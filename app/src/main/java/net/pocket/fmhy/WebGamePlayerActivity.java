package net.pocket.fmhy;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.webkit.*;
import androidx.webkit.ScriptHandler;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import java.util.Collections;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

/** Plays an HTML5 game from its offline copy, with optional on-screen keys on top. */
public class WebGamePlayerActivity extends Activity {
    WebView web;
    FrameLayout root, pad;
    FlashLib.Game game;
    WebCache cache;
    SharedPreferences prefs;
    int opacity = 60;
    boolean topUp;
    boolean adsOff = true;
    String ua = "";
    Controls controls;
    final DebugLog dbg = new DebugLog();
    FitGame fit;
    int vw;
    ScriptHandler vwHandler;
    boolean vwViaDocStart;
    String vwScript = "";
    NoServiceWorker.Handler swRoute;
    Cheats cheats;
    /** True for a minute while Download whole game reads the game's file list (it may need to fetch a script). */
    volatile boolean listing;
    ScriptHandler cheatHandler;

    /** (Re)installs the cheat page script (clock shift, no live connections when offline). */
    void registerCheats() {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return;
        if (cheatHandler != null) cheatHandler.remove();
        cheatHandler = WebViewCompat.addDocumentStartJavaScript(web, cheats.pageScript(), Collections.singleton("*"));
    }

    WebResourceResponse intercept(WebResourceRequest r, String via) {
        String u = r.getUrl().toString();
        dbg.request(u);
        WebResourceResponse off = AdBlock.offline(r.getUrl());
        if (off != null) { dbg.add(via + "OFFLINE STAND-IN", u); return off; }
        if (adsOff) { WebResourceResponse ad = AdBlock.intercept(r.getUrl()); if (ad != null) { dbg.add(via + "AD FILTER", u); return ad; } }
        boolean cut = cheats != null && cheats.blocked();
        // While blocked, "Add missing files" may still download game files (GET only); anything else, like the
        // game's server calls (progress sync, metrics, purchases), never leaves the phone.
        WebResourceResponse x = cache.handle(r, ua, topUp || listing);
        if (x != null) return cheats != null ? cheats.patch(x) : x;
        if (u.startsWith("http")) dbg.add(via + (cut ? "BLOCKED (game is offline)" : topUp ? "NOT SAVED (fetch failed)" : "NOT IN SAVED COPY"), r.getMethod() + " " + u);
        return cut && u.startsWith("http") ? Cheats.refuse(r) : null;
    }

    int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + .5f); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = getSharedPreferences("pocket", 0);
        opacity = prefs.getInt("flashOpacity", 60);
        game = FlashLib.find(this, getIntent().getStringExtra("id"));
        if (game == null) { Toast.makeText(this, "Game not found", Toast.LENGTH_SHORT).show(); finish(); return; }
        game.played = System.currentTimeMillis();
        FlashLib.update(this, game);
        cache = new WebCache(WebCache.dir(this, game.id));

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        web = new WebView(this);
        web.setBackgroundColor(Color.BLACK);
        web.setFocusable(true);
        web.setFocusableInTouchMode(true);
        root.addView(web, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setSupportMultipleWindows(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setUserAgentString(FlashWeb.DESKTOP_UA);
        ua = s.getUserAgentString();
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        double aspect = Math.max(dm.widthPixels, dm.heightPixels) / (double) Math.min(dm.widthPixels, dm.heightPixels);
        vw = prefs.getInt("vw_" + game.id, (int) Math.round(720 * aspect));
        applyViewport();
        // The game must load everything from the saved copy, not from a service worker's hidden cache.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT))
            WebViewCompat.addDocumentStartJavaScript(web, NoServiceWorker.JS, Collections.singleton("*"));
        cheats = new Cheats(prefs, game.id);
        registerCheats();
        final ValueSearch vs = new ValueSearch(this, web, cheats, () -> { registerCheats(); load(); });
        cheats.valueSearch = vs::show;
        swRoute = r -> intercept(r, "SERVICE WORKER ");
        NoServiceWorker.route(swRoute);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onConsoleMessage(ConsoleMessage m) {
                dbg.add("CONSOLE " + m.messageLevel(), m.message() + "  (" + m.sourceId() + ":" + m.lineNumber() + ")");
                return false;
            }
        });
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) { return intercept(r, ""); }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                String sch = r.getUrl().getScheme();
                return !("http".equals(sch) || "https".equals(sch));
            }
            @Override public void onPageFinished(WebView v, String url) { if (fit != null) fit.pageFinished(); }
            @Override public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                dbg.add("LOAD FAILED" + (r.isForMainFrame() ? " (page)" : ""), e.getErrorCode() + " " + e.getDescription() + "  " + r.getUrl());
            }
            @Override public void onReceivedHttpError(WebView v, WebResourceRequest r, WebResourceResponse resp) {
                dbg.add("HTTP " + resp.getStatusCode() + (r.isForMainFrame() ? " (page)" : ""), String.valueOf(r.getUrl()));
            }
            @Override public void onPageStarted(WebView v, String url, android.graphics.Bitmap icon) {
                if (!vwViaDocStart) { v.evaluateJavascript(vwScript, null); v.evaluateJavascript(NoServiceWorker.JS, null); if (cheats != null) v.evaluateJavascript(cheats.pageScript(), null); }
            }
        });

        adsOff = prefs.getBoolean("adblock", true);
        controls = new Controls(this, root, web, "w_" + game.id);
        fit = new FitGame(this, web, controls, "game_" + game.id);
        buildPad();

        TextView menu = new TextView(this);
        menu.setText("⋮");
        menu.setTextColor(Color.WHITE);
        menu.setTextSize(22);
        menu.setGravity(Gravity.CENTER);
        GradientDrawable mg = new GradientDrawable();
        mg.setColor(0x66000000);
        mg.setCornerRadius(dp(20));
        menu.setBackground(mg);
        menu.setOnClickListener(v -> showMenu());
        FrameLayout.LayoutParams mp = new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.TOP | Gravity.START);
        mp.setMargins(dp(12), dp(12), 0, 0);
        root.addView(menu, mp);

        load();
        web.requestFocus();
    }

    /** Makes the page lay out as if the screen were vw CSS pixels wide, then scales that to fit, so desktop-sized games fit the phone. */
    void applyViewport() {
        vwScript = "(function(){var W=" + vw + ";function f(){try{var h=document.head||document.documentElement;if(!h)return;var m=document.querySelector('meta[name=viewport]');"
            + "if(!m){m=document.createElement('meta');m.name='viewport';h.appendChild(m)}var c='width='+W+',user-scalable=no';if(m.content!==c)m.content=c}catch(e){}}"
            + "f();document.addEventListener('DOMContentLoaded',f);new MutationObserver(f).observe(document,{childList:true,subtree:true})})()";
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            if (vwHandler != null) vwHandler.remove();
            vwHandler = WebViewCompat.addDocumentStartJavaScript(web, vwScript, Collections.singleton("*"));
            vwViaDocStart = true;
        }
    }

    void load() { web.loadUrl(game.startUrl == null || game.startUrl.isEmpty() ? game.pageUrl : game.startUrl); }

    void buildPad() {
        if (pad != null) root.removeView(pad);
        pad = KeyPad.build(this, web, game.layout, opacity);
        root.addView(pad, root.indexOfChild(controls.over), new FrameLayout.LayoutParams(-1, -1));
        controls.setPad(pad);
    }

    void showMenu() {
        KeyPad.releaseAll(pad);
        controls.releaseAll();
        String[] items = {"On-screen keys…", "Key opacity: " + opacity + "%", "Make game smaller", "Make game larger",
            adsOff ? "Ads: blocked (tap to allow)" : "Ads: allowed (tap to block)",
            topUp ? "Adding missing files: ON (tap to stop)" : "Add missing files while I play", "Download whole game (all levels)…", "Cheats & offline…" + (cheats.blocked() ? "" : " (game is online)"), "Restart game", "Back to library", "Debug report (share with Claude)"};
        new AlertDialog.Builder(this).setTitle(game.title).setItems(items, (d, w) -> {
            if (w == 0) chooseLayout();
            else if (w == 1) { opacity = opacity >= 90 ? 20 : opacity + 20; prefs.edit().putInt("flashOpacity", opacity).apply(); buildPad(); controls.setOpacity(opacity); }
            else if (w == 2 || w == 3) {
                vw = w == 2 ? Math.min(4000, Math.round(vw * 1.25f)) : Math.max(640, Math.round(vw / 1.25f));
                prefs.edit().putInt("vw_" + game.id, vw).apply();
                applyViewport();
                load();
            }
            else if (w == 4) { adsOff = !adsOff; prefs.edit().putBoolean("adblock", adsOff).apply(); load(); }
            else if (w == 5) {
                topUp = !topUp;
                if (!topUp) cache.save();
                Toast.makeText(this, topUp ? "Files not yet saved will be fetched and kept. Play on to cover more of the game." : "Saved.", Toast.LENGTH_LONG).show();
            }
            else if (w == 6) {
                listing = true;
                web.postDelayed(() -> listing = false, 60000);
                WholeGame.start(this, web, cache, game.startUrl == null || game.startUrl.isEmpty() ? game.pageUrl : game.startUrl, ua, null);
            }
            else if (w == 7) cheats.show(this, () -> { registerCheats(); load(); });
            else if (w == 8) { registerCheats(); load(); }
            else if (w == 9) finish();
            else dbg.report(this, web, sb -> {
                sb.append("Saved game: ").append(game.title).append(" (").append(cache.count()).append(" files, ").append(cache.bytes / 1048576).append(" MB)\n");
                sb.append("Starts at: ").append(game.startUrl).append("\nSaved from: ").append(game.pageUrl).append("\n");
                sb.append("Ad filter: ").append(adsOff).append(" · Adding missing files: ").append(topUp).append("\n");
                sb.append("Cheats: offline ").append(cheats.blocked()).append(" · clock ahead ").append(Cheats.span(cheats.offset()))
                  .append(" · gems ").append(cheats.gems()).append(cheats.matched("gems") ? " (applied)" : "")
                  .append(" · coins ").append(cheats.coins()).append(cheats.matched("coins") ? " (applied)" : "")
                  .append(" · custom patches ").append(cheats.custom().length()).append("\n");
            });
        }).show();
    }

    void chooseLayout() {
        new AlertDialog.Builder(this).setTitle("On-screen keys")
            .setSingleChoiceItems(KeyPad.NAMES, KeyPad.index(game.layout), (d, w) -> {
                game.layout = KeyPad.IDS[w];
                FlashLib.update(this, game);
                buildPad();
                d.dismiss();
            }).show();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    @Override protected void onPause() {
        super.onPause();
        KeyPad.releaseAll(pad);
        if (controls != null) controls.releaseAll();
        if (topUp && cache != null) cache.save();
        if (web != null) web.onPause();
    }
    @Override protected void onResume() { super.onResume(); if (web != null) web.onResume(); }

    @Override protected void onDestroy() {
        NoServiceWorker.release(swRoute);
        if (fit != null) fit.stop();
        if (topUp && cache != null) cache.save();
        if (web != null) { web.loadUrl("about:blank"); web.destroy(); web = null; }
        super.onDestroy();
    }
}
