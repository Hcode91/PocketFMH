package net.pocket.fmhy;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Message;
import android.text.TextUtils;
import android.util.Base64;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.*;
import android.widget.*;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONTokener;

/**
 * The app's own web browser. Anything you download here (books, comics, video, music…) is caught and saved to
 * the Library under the category the link came from, ready to open in the app's reader or player.
 */
public class BrowserActivity extends Activity {
    WebView web;
    EditText addr;
    ProgressBar bar;
    FrameLayout stage, fullscreen;
    View customView;
    WebChromeClient.CustomViewCallback customCb;
    String cat = "Other";
    boolean adsOff = true, desktop;
    Ui.Theme th;
    final DebugLog dbg = new DebugLog();
    ComicSaver comic;
    final HashMap<String, FileOutputStream> blobs = new HashMap<>();
    final HashMap<String, File> blobFiles = new HashMap<>();

    int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + .5f); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        th = Ui.theme(getSharedPreferences("pocket", 0).getString("theme", "Neon"));
        adsOff = getSharedPreferences("pocket", 0).getBoolean("adblock", true);
        String c = getIntent().getStringExtra("cat");
        if (c != null && !c.isEmpty()) cat = c;
        getWindow().setStatusBarColor(th.bg0);
        getWindow().setNavigationBarColor(th.bg0);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(th.bg0);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(4), dp(6), dp(4), dp(6));
        top.setBackgroundColor(th.panel);
        top.addView(iconBtn(R.drawable.ic_close, v -> finish()), new LinearLayout.LayoutParams(dp(44), dp(44)));
        addr = new EditText(this);
        addr.setSingleLine(true);
        addr.setTextSize(14);
        addr.setTextColor(th.fg);
        addr.setHintTextColor(th.muted);
        addr.setHint("Search or type a web address");
        addr.setSelectAllOnFocus(true);
        addr.setImeOptions(EditorInfo.IME_ACTION_GO);
        addr.setPadding(dp(14), dp(8), dp(14), dp(8));
        GradientDrawable ab = new GradientDrawable();
        ab.setColor(th.panel2);
        ab.setCornerRadius(dp(20));
        addr.setBackground(ab);
        addr.setOnEditorActionListener((v, id, e) -> { go(addr.getText().toString()); return true; });
        addr.setOnFocusChangeListener((v, has) -> { if (has && web != null && web.getUrl() != null) addr.setText(web.getUrl()); else if (!has) showTitle(); });
        top.addView(addr, new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(iconBtn(R.drawable.ic_folder, v -> startActivity(new Intent(this, MainActivity.class).putExtra("tab", "Library").addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))), new LinearLayout.LayoutParams(dp(44), dp(44)));
        TextView more = new TextView(this);
        more.setText("⋮");
        more.setTextColor(th.fg);
        more.setTextSize(22);
        more.setGravity(Gravity.CENTER);
        more.setOnClickListener(v -> menu());
        top.addView(more, new LinearLayout.LayoutParams(dp(40), dp(44)));
        col.addView(top, new LinearLayout.LayoutParams(-1, -2));

        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(th.accent));
        col.addView(bar, new LinearLayout.LayoutParams(-1, dp(3)));

        stage = new FrameLayout(this);
        web = new WebView(this);
        stage.addView(web, new FrameLayout.LayoutParams(-1, -1));
        col.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1));

        FrameLayout rootFrame = new FrameLayout(this);
        rootFrame.addView(col, new FrameLayout.LayoutParams(-1, -1));
        fullscreen = new FrameLayout(this);
        fullscreen.setBackgroundColor(Color.BLACK);
        fullscreen.setVisibility(View.GONE);
        rootFrame.addView(fullscreen, new FrameLayout.LayoutParams(-1, -1));
        setContentView(rootFrame);

        setup(web);
        String url = getIntent().getStringExtra("url");
        if (url != null && url.matches("(?i)^https?:?/.*")) url = Urls.clean(url);
        if (url == null || url.isEmpty()) url = "https://fmhy.net/";
        web.loadUrl(url);
    }

    ImageView iconBtn(int res, View.OnClickListener l) {
        ImageView i = new ImageView(this);
        i.setImageResource(res);
        i.setColorFilter(th.fg);
        i.setPadding(dp(10), dp(10), dp(10), dp(10));
        i.setOnClickListener(l);
        return i;
    }

    void showTitle() {
        if (web == null || addr.hasFocus()) return;
        String t = web.getTitle(), u = web.getUrl();
        String h = u == null ? "" : Uri.parse(u).getHost();
        addr.setText(t != null && !t.isEmpty() && !t.startsWith("http") ? t : h == null ? "" : h);
    }

    void go(String s) {
        s = s.trim();
        if (s.isEmpty()) return;
        String url;
        if (s.matches("(?i)^[a-z][a-z0-9+.-]*://.*") || s.matches("(?i)^https?:?/.*")) url = Urls.clean(s);
        else if (!s.contains(" ") && s.contains(".")) url = Urls.clean(s);
        else url = "https://duckduckgo.com/?q=" + Uri.encode(s);
        web.loadUrl(url);
        addr.clearFocus();
        InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(addr.getWindowToken(), 0);
        web.requestFocus();
    }

    void setup(WebView w) {
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setSupportMultipleWindows(true);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true);
        w.addJavascriptInterface(new BlobBridge(), "PocketDl");
        comic = new ComicSaver(this, w, dbg);
        w.addJavascriptInterface(comic, "PocketComic");

        w.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                dbg.request(r.getUrl().toString());
                if (adsOff) { WebResourceResponse ad = AdBlock.intercept(r.getUrl()); if (ad != null) dbg.add("AD FILTER", r.getUrl().toString()); return ad; }
                return null;
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                String sch = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT);
                if (adsOff && AdBlock.blockedHost(u.getHost())) return true;
                if (!sch.equals("http") && !sch.equals("https")) { external(u); return true; }
                if (r.isForMainFrame() && Library.grabbable(u.toString())) {
                    download(u.toString(), v.getSettings().getUserAgentString(), "", null, -1);
                    return true;
                }
                return false;
            }
            @Override public void onPageStarted(WebView v, String url, Bitmap icon) { bar.setVisibility(View.VISIBLE); dbg.clearForPage(url); }
            @Override public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                dbg.add("LOAD FAILED" + (r.isForMainFrame() ? " (page)" : ""), e.getErrorCode() + " " + e.getDescription() + "  " + r.getUrl());
            }
            @Override public void onReceivedHttpError(WebView v, WebResourceRequest r, WebResourceResponse resp) {
                dbg.add("HTTP " + resp.getStatusCode() + (r.isForMainFrame() ? " (page)" : ""), String.valueOf(r.getUrl()));
            }
            @Override public void onPageFinished(WebView v, String url) { bar.setVisibility(View.GONE); showTitle(); }
        });
        w.setWebChromeClient(new WebChromeClient() {
            @Override public void onProgressChanged(WebView v, int p) { bar.setProgress(p); bar.setVisibility(p >= 100 ? View.GONE : View.VISIBLE); }
            @Override public void onReceivedTitle(WebView v, String t) { showTitle(); }
            @Override public boolean onConsoleMessage(ConsoleMessage m) {
                dbg.add("CONSOLE " + m.messageLevel(), m.message() + "  (" + m.sourceId() + ":" + m.lineNumber() + ")");
                return false;
            }
            @Override public boolean onCreateWindow(WebView v, boolean dialog, boolean gesture, Message msg) {
                if (!gesture) return false;
                WebView tmp = new WebView(BrowserActivity.this);
                tmp.setWebViewClient(new WebViewClient() {
                    boolean done;
                    void take(String url) {
                        if (done || url == null || url.equals("about:blank")) return;
                        done = true;
                        tmp.stopLoading();
                        tmp.destroy();
                        Uri u = Uri.parse(url);
                        if (adsOff && AdBlock.blockedHost(u.getHost())) return;
                        if (Library.grabbable(url)) { download(url, web.getSettings().getUserAgentString(), "", null, -1); return; }
                        startActivity(new Intent(BrowserActivity.this, BrowserActivity.class).putExtra("url", url).putExtra("cat", cat));
                    }
                    @Override public boolean shouldOverrideUrlLoading(WebView x, WebResourceRequest r) { take(r.getUrl().toString()); return true; }
                    @Override public void onPageStarted(WebView x, String url, Bitmap icon) { take(url); }
                });
                tmp.setDownloadListener((url, ua, cd, mime, len) -> { download(url, ua, cd, mime, len); });
                ((WebView.WebViewTransport) msg.obj).setWebView(tmp);
                msg.sendToTarget();
                return true;
            }
            @Override public void onShowCustomView(View view, CustomViewCallback cb) {
                if (customView != null) { cb.onCustomViewHidden(); return; }
                customView = view;
                customCb = cb;
                fullscreen.addView(view, new FrameLayout.LayoutParams(-1, -1));
                fullscreen.setVisibility(View.VISIBLE);
                getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
            }
            @Override public void onHideCustomView() { hideCustom(); }
        });
        w.setDownloadListener((url, ua, cd, mime, len) -> download(url, ua, cd, mime, len));
    }

    void hideCustom() {
        if (customView == null) return;
        fullscreen.removeView(customView);
        fullscreen.setVisibility(View.GONE);
        customView = null;
        if (customCb != null) customCb.onCustomViewHidden();
        customCb = null;
        getWindow().getDecorView().setSystemUiVisibility(0);
    }

    void external(Uri u) {
        try {
            Intent i = "intent".equals(u.getScheme()) ? Intent.parseUri(u.toString(), Intent.URI_INTENT_SCHEME) : new Intent(Intent.ACTION_VIEW, u);
            i.addCategory(Intent.CATEGORY_BROWSABLE);
            i.setComponent(null);
            startActivity(i);
        } catch (Exception e) {
            String what = "magnet".equals(u.getScheme()) ? "No torrent app is installed to open this magnet link." : "No app can open this link.";
            Toast.makeText(this, what, Toast.LENGTH_LONG).show();
        }
    }

    // ------------------------------------------------------------------ downloads

    void download(String url, String ua, String cd, String mime, long len) {
        if (url == null) return;
        final String name = url.startsWith("blob:") || url.startsWith("data:")
            ? Library.clean((web.getTitle() == null ? "download" : web.getTitle()) + (mime != null && MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) != null ? "." + MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) : ""))
            : Library.guessName(url, cd, mime);
        final String page = web.getUrl();
        if (Library.ext(name).equals("swf") && !url.startsWith("blob:") && !url.startsWith("data:")) {
            Flashpoint.check(this, web.getTitle(), new String[]{url, page}, () -> promptSave(url, ua, mime, len, name, page));
            return;
        }
        promptSave(url, ua, mime, len, name, page);
    }

    void promptSave(String url, String ua, String mime, long len, String name, String page) {
        Library.prompt(this, name, len, cat, (n, c) -> {
            if (url.startsWith("data:")) Library.saveData(this, url, n, c);
            else if (url.startsWith("blob:")) saveBlob(url, n, c);
            else Library.enqueue(this, url, ua, page, mime, n, c);
        });
    }

    void saveBlob(String url, String name, String c) {
        try {
            File f = Library.unique(Library.catDir(this, c), name + ".pending");
            String id = Long.toString(System.nanoTime(), 36);
            synchronized (blobs) { blobs.put(id, new FileOutputStream(f)); blobFiles.put(id, f); }
            Toast.makeText(this, "Saving “" + name + "”…", Toast.LENGTH_SHORT).show();
            String js = "(function(u,id){fetch(u).then(function(r){return r.blob()}).then(function(b){var CH=786432,o=0;function nx(){if(o>=b.size){PocketDl.done(id);return}"
                + "var fr=new FileReader();fr.onload=function(){var s=fr.result;PocketDl.chunk(id,s.substring(s.indexOf(',')+1));o+=CH;nx()};"
                + "fr.onerror=function(){PocketDl.fail(id,'read error')};fr.readAsDataURL(b.slice(o,o+CH))}nx()}).catch(function(e){PocketDl.fail(id,String(e))})})("
                + JSONObjectQuote(url) + "," + JSONObjectQuote(id) + ")";
            web.evaluateJavascript(js, null);
        } catch (IOException e) { Toast.makeText(this, "Could not save: " + e.getMessage(), Toast.LENGTH_LONG).show(); }
    }

    static String JSONObjectQuote(String s) { return org.json.JSONObject.quote(s); }

    final class BlobBridge {
        @JavascriptInterface public void chunk(String id, String b64) {
            synchronized (blobs) {
                FileOutputStream o = blobs.get(id);
                if (o == null) return;
                try { o.write(Base64.decode(b64, Base64.DEFAULT)); } catch (IOException e) { fail(id, e.getMessage()); }
            }
        }
        @JavascriptInterface public void done(String id) {
            File f;
            synchronized (blobs) {
                FileOutputStream o = blobs.remove(id);
                f = blobFiles.remove(id);
                try { if (o != null) o.close(); } catch (IOException ignored) { }
            }
            if (f == null) return;
            String n = f.getName().replaceFirst("\\.pending$", "");
            File dest = Library.unique(f.getParentFile(), n);
            f.renameTo(dest);
            runOnUiThread(() -> Toast.makeText(BrowserActivity.this, "Saved “" + dest.getName() + "” to your Library", Toast.LENGTH_LONG).show());
        }
        @JavascriptInterface public void fail(String id, String why) {
            File f;
            synchronized (blobs) {
                FileOutputStream o = blobs.remove(id);
                f = blobFiles.remove(id);
                try { if (o != null) o.close(); } catch (IOException ignored) { }
            }
            if (f != null) f.delete();
            runOnUiThread(() -> Toast.makeText(BrowserActivity.this, "Download failed: " + why, Toast.LENGTH_LONG).show());
        }
    }

    /** Finds direct video files on the page (not streams) and offers to save one. */
    void saveVideoOnPage() {
        String js = "(function(){var o=[];document.querySelectorAll('video,video source,audio,audio source').forEach(function(e){var s=e.currentSrc||e.src||e.getAttribute('src')||'';"
            + "try{s=new URL(s,location.href).href}catch(x){}if(/^https?:/.test(s)&&o.indexOf(s)<0)o.push(s)});return JSON.stringify(o)})()";
        web.evaluateJavascript(js, v -> {
            try {
                JSONArray a = new JSONArray(String.valueOf(new JSONTokener(v).nextValue()));
                if (a.length() == 0) {
                    Toast.makeText(this, "No downloadable video found. Streaming sites usually play video in pieces that can't be saved as one file.", Toast.LENGTH_LONG).show();
                    return;
                }
                String[] urls = new String[a.length()];
                for (int i = 0; i < urls.length; i++) urls[i] = a.getString(i);
                if (urls.length == 1) { download(urls[0], web.getSettings().getUserAgentString(), "", null, -1); return; }
                String[] labels = new String[urls.length];
                for (int i = 0; i < urls.length; i++) { String p = Uri.parse(urls[i]).getLastPathSegment(); labels[i] = p == null ? urls[i] : p; }
                new AlertDialog.Builder(this).setTitle("Save which?").setItems(labels, (d, w) -> download(urls[w], web.getSettings().getUserAgentString(), "", null, -1)).show();
            } catch (Exception e) { Toast.makeText(this, "Couldn't read the page", Toast.LENGTH_SHORT).show(); }
        });
    }

    // ------------------------------------------------------------------ menu

    void menu() {
        String[] items = {"Back", "Forward", "Reload", "Save video on this page", "Save page images as a comic (.cbz)", "Downloads go to: " + Library.folder(cat),
            desktop ? "Mobile site" : "Desktop site", adsOff ? "Ads: blocked (tap to allow)" : "Ads: allowed (tap to block)", "Share link", "Open in Chrome", "Debug report (share with Claude)"};
        new AlertDialog.Builder(this).setItems(items, (d, w) -> {
            switch (w) {
                case 0: if (web.canGoBack()) web.goBack(); break;
                case 1: if (web.canGoForward()) web.goForward(); break;
                case 2: web.reload(); break;
                case 3: saveVideoOnPage(); break;
                case 4: comic.start(cat); break;
                case 5: {
                    String[] cs = Library.categories();
                    new AlertDialog.Builder(this).setTitle("Save downloads into").setItems(cs, (x, k) -> cat = cs[k]).show();
                    break;
                }
                case 6:
                    desktop = !desktop;
                    web.getSettings().setUserAgentString(desktop ? FlashWeb.DESKTOP_UA : null);
                    web.reload();
                    break;
                case 7:
                    adsOff = !adsOff;
                    getSharedPreferences("pocket", 0).edit().putBoolean("adblock", adsOff).apply();
                    web.reload();
                    break;
                case 8: {
                    Intent s = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, web.getUrl());
                    startActivity(Intent.createChooser(s, "Share link"));
                    break;
                }
                case 9:
                    try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(web.getUrl()))); } catch (Exception ignored) { }
                    break;
                default:
                    dbg.report(this, web, sb -> sb.append("Ad filter: ").append(adsOff).append("\nDesktop site: ").append(desktop).append("\nDownloads go to: ").append(cat).append("\n"));
            }
        }).show();
    }

    @Override public void onBackPressed() {
        if (customView != null) { hideCustom(); return; }
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override protected void onPause() { super.onPause(); if (web != null) web.onPause(); CookieManager.getInstance().flush(); }
    @Override protected void onResume() { super.onResume(); if (web != null) web.onResume(); }

    @Override protected void onDestroy() {
        synchronized (blobs) { for (FileOutputStream o : blobs.values()) try { o.close(); } catch (IOException ignored) { } blobs.clear(); }
        if (web != null) { web.stopLoading(); web.destroy(); web = null; }
        super.onDestroy();
    }
}
