package net.pocket.fmhy;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.*;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.net.URLEncoder;

/** Plays a saved game with Ruffle, with on-screen keys on top. */
public class FlashPlayerActivity extends Activity {
    WebView web;
    FrameLayout root;
    FrameLayout pad;
    Controls controls;
    FlashLib.Game game;
    SharedPreferences prefs;
    int opacity = 60;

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
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (FlashWeb.HOST.equals(u.getHost())) return FlashWeb.serve(FlashPlayerActivity.this, u);
                // The game is loaded under its original address so site-lock checks see the domain they expect.
                if (game.swfUrl != null && FlashCatalog.normUrl(u.toString()).equals(FlashCatalog.normUrl(game.swfUrl)))
                    return FlashWeb.serveGame(FlashPlayerActivity.this, game.id);
                return null;
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }
        });

        controls = new Controls(this, root, web, "f_" + game.id);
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

    void load() {
        try {
            String swfUrl = game.swfUrl == null ? "" : game.swfUrl;
            int k = swfUrl.lastIndexOf('/');
            String base = swfUrl.startsWith("http") && k > 8 ? swfUrl.substring(0, k + 1) : "";
            String url = FlashWeb.BASE + "player.html?swf=" + URLEncoder.encode(swfUrl.startsWith("http") ? swfUrl : "/games/" + game.id + ".swf", "UTF-8")
                + "&base=" + URLEncoder.encode(base, "UTF-8") + "&vars=" + URLEncoder.encode(game.vars == null ? "" : game.vars, "UTF-8");
            web.loadUrl(url);
        } catch (Exception e) {
            Toast.makeText(this, "Could not start game", Toast.LENGTH_SHORT).show();
        }
    }

    void buildPad() {
        if (pad != null) root.removeView(pad);
        pad = KeyPad.build(this, web, game.layout, opacity);
        root.addView(pad, root.indexOfChild(controls.over), new FrameLayout.LayoutParams(-1, -1));
        controls.setPad(pad);
    }

    void showMenu() {
        KeyPad.releaseAll(pad);
        controls.releaseAll();
        String[] items = {"On-screen keys…", "Key opacity: " + opacity + "%", "Restart game", "Back to library"};
        new AlertDialog.Builder(this).setTitle(game.title).setItems(items, (d, w) -> {
            if (w == 0) chooseLayout();
            else if (w == 1) { opacity = opacity >= 90 ? 20 : opacity + 20; prefs.edit().putInt("flashOpacity", opacity).apply(); buildPad(); controls.setOpacity(opacity); }
            else if (w == 2) load();
            else finish();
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

    @Override protected void onPause() { super.onPause(); KeyPad.releaseAll(pad); if (controls != null) controls.releaseAll(); if (web != null) web.onPause(); }
    @Override protected void onResume() { super.onResume(); if (web != null) web.onResume(); }

    @Override protected void onDestroy() {
        if (web != null) { web.loadUrl("about:blank"); web.destroy(); web = null; }
        super.onDestroy();
    }
}
