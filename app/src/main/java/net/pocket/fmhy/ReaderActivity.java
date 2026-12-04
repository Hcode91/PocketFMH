package net.pocket.fmhy;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.webkit.*;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;

/**
 * Reads PDFs, comics (CBZ/CBR/ZIP/RAR), pictures, EPUB books and text files inside the app.
 * Everything is shown in a web view fed from https://reader.local/, which gives pinch zoom and smooth scrolling for free.
 */
public class ReaderActivity extends Activity {
    static final String HOST = "reader.local", BASE = "https://reader.local/";
    static final int PAGES = 1, BOOK = 2, TEXT = 3;

    File file;
    int type;
    Pages pages;
    Epub book;
    WebView web;
    FrameLayout root;
    LinearLayout topBar, bottomBar;
    TextView info;
    SharedPreferences prefs;
    String posKey;
    int curPage, curChapter, pageWidth;
    float restoreFrac = -1, curFrac;
    boolean barsShown = true;

    int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + .5f); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        String path = getIntent().getStringExtra("path");
        file = path == null ? null : new File(path);
        if (file == null || !file.exists()) { Toast.makeText(this, "File not found", Toast.LENGTH_SHORT).show(); finish(); return; }
        prefs = getSharedPreferences("reader", 0);
        posKey = "pos_" + Integer.toHexString((file.getPath() + file.length()).hashCode());
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        pageWidth = Math.min(2400, (int) (Math.min(dm.widthPixels, dm.heightPixels) * 1.6f));

        root = new FrameLayout(this);
        root.setBackgroundColor(0xFF111111);
        web = new WebView(this);
        web.setBackgroundColor(0xFF111111);
        root.addView(web, new FrameLayout.LayoutParams(-1, -1));
        buildBars();
        setContentView(root);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(false);
        s.setTextZoom(prefs.getInt("textZoom", 100));
        web.addJavascriptInterface(new Bridge(), "Reader");
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) { return serve(r.getUrl()); }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (HOST.equals(u.getHost())) return false;
                try { startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, u)); } catch (Exception ignored) { }
                return true;
            }
            @Override public void onPageStarted(WebView v, String url, android.graphics.Bitmap icon) {
                if (type == BOOK) {
                    String p = Uri.parse(url).getPath();
                    if (p != null && p.startsWith("/book/")) {
                        int i = book.chapters.indexOf(Uri.decode(p.substring(6)));
                        if (i >= 0 && i != curChapter) { curChapter = i; curFrac = 0; }
                        updateInfo();
                    }
                }
            }
        });

        String ttl = Library.base(file.getName());
        ((TextView) topBar.getChildAt(1)).setText(ttl);
        String pos = prefs.getString(posKey, "");
        int k = Library.kind(file);
        try {
            if (k == Library.EPUB) {
                book = new Epub(file);
                type = BOOK;
                if (!book.title.isEmpty()) ((TextView) topBar.getChildAt(1)).setText(book.title);
                if (pos.startsWith("c:")) {
                    String[] p = pos.split(":");
                    curChapter = Math.max(0, Math.min(book.chapters.size() - 1, Integer.parseInt(p[1])));
                    restoreFrac = Float.parseFloat(p[2]);
                }
                bottomBar.setVisibility(View.VISIBLE);
                loadChapter(curChapter, restoreFrac);
            } else if (k == Library.TEXT) {
                type = TEXT;
                if (pos.startsWith("t:")) restoreFrac = Float.parseFloat(pos.substring(2));
                web.loadUrl(BASE + "text/" + Uri.encode(file.getName()));
            } else {
                type = PAGES;
                final String fpos = pos;
                info.setText("Opening…");
                new Thread(() -> {
                    try {
                        Pages p = Pages.open(file);
                        runOnUiThread(() -> {
                            if (isFinishing()) { p.close(); return; }
                            pages = p;
                            if (fpos.startsWith("p:")) curPage = Math.max(0, Math.min(p.count() - 1, Integer.parseInt(fpos.substring(2))));
                            updateInfo();
                            web.loadUrl(BASE + "index.html");
                        });
                    } catch (Exception e) {
                        runOnUiThread(() -> fail(e.getMessage()));
                    }
                }).start();
            }
        } catch (Exception e) { fail(e.getMessage()); }
    }

    void fail(String msg) {
        new AlertDialog.Builder(this).setTitle("Can't show this file").setMessage(msg == null ? "Unknown error" : msg)
            .setPositiveButton("Open with another app", (d, w) -> { Library.openWith(this, file); finish(); })
            .setNegativeButton("Close", (d, w) -> finish()).setOnCancelListener(d -> finish()).show();
    }

    // ------------------------------------------------------------------ bars

    TextView barText(String t, float size, boolean bold) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextColor(Color.WHITE);
        v.setTextSize(size);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }

    void buildBars() {
        topBar = new LinearLayout(this);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(0xE6101320);
        topBar.setPadding(dp(4), dp(4), dp(4), dp(4));
        TextView back = barText("←", 22, false);
        back.setPadding(dp(14), dp(6), dp(14), dp(6));
        back.setOnClickListener(v -> finish());
        topBar.addView(back);
        TextView title = barText("", 15, true);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        topBar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        info = barText("", 13, false);
        info.setTextColor(0xFFB8BED6);
        info.setPadding(dp(8), 0, dp(4), 0);
        info.setOnClickListener(v -> { if (type == PAGES) goToPage(); else if (type == BOOK) contents(); });
        topBar.addView(info);
        TextView menu = barText("⋮", 22, true);
        menu.setPadding(dp(14), dp(6), dp(14), dp(6));
        menu.setOnClickListener(v -> menu());
        topBar.addView(menu);
        root.addView(topBar, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

        bottomBar = new LinearLayout(this);
        bottomBar.setBackgroundColor(0xE6101320);
        bottomBar.setPadding(dp(8), dp(4), dp(8), dp(4));
        TextView prev = barText("‹ Previous", 14, true), toc = barText("Contents", 14, true), next = barText("Next ›", 14, true);
        for (TextView t : new TextView[]{prev, toc, next}) { t.setGravity(Gravity.CENTER); t.setPadding(0, dp(10), 0, dp(10)); bottomBar.addView(t, new LinearLayout.LayoutParams(0, -2, 1)); }
        prev.setOnClickListener(v -> { if (curChapter > 0) loadChapter(curChapter - 1, 0); });
        next.setOnClickListener(v -> { if (curChapter < book.chapters.size() - 1) loadChapter(curChapter + 1, 0); });
        toc.setOnClickListener(v -> contents());
        bottomBar.setVisibility(View.GONE);
        root.addView(bottomBar, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
    }

    void toggleBars() {
        barsShown = !barsShown;
        topBar.setVisibility(barsShown ? View.VISIBLE : View.GONE);
        if (type == BOOK) bottomBar.setVisibility(barsShown ? View.VISIBLE : View.GONE);
        immersive();
    }

    void immersive() {
        int f = View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
        if (!barsShown) f |= View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
        getWindow().getDecorView().setSystemUiVisibility(f);
    }

    void updateInfo() {
        if (type == PAGES && pages != null) info.setText((curPage + 1) + " / " + pages.count());
        else if (type == BOOK) info.setText("Ch " + (curChapter + 1) + " / " + book.chapters.size());
    }

    // ------------------------------------------------------------------ menu

    void menu() {
        java.util.ArrayList<String> items = new java.util.ArrayList<>();
        if (type == PAGES) {
            boolean paged = prefs.getBoolean("paged", false);
            items.add(paged ? "Switch to scrolling" : "Switch to page by page");
            if (paged) items.add(prefs.getBoolean("rtl", false) ? "Read left to right" : "Read right to left (manga)");
            items.add("Go to page…");
        } else {
            if (type == BOOK) items.add("Contents");
            items.add("Text smaller");
            items.add("Text larger");
            items.add("Theme: " + prefs.getString("theme", "Dark") + " (tap to change)");
        }
        items.add("Open with another app");
        items.add("Share");
        new AlertDialog.Builder(this).setItems(items.toArray(new String[0]), (d, w) -> {
            String it = items.get(w);
            if (it.startsWith("Switch to")) { prefs.edit().putBoolean("paged", !prefs.getBoolean("paged", false)).apply(); web.reload(); }
            else if (it.startsWith("Read ")) { prefs.edit().putBoolean("rtl", !prefs.getBoolean("rtl", false)).apply(); web.reload(); }
            else if (it.startsWith("Go to page")) goToPage();
            else if (it.equals("Contents")) contents();
            else if (it.equals("Text smaller") || it.equals("Text larger")) {
                int z = Math.max(60, Math.min(250, prefs.getInt("textZoom", 100) + (it.endsWith("larger") ? 10 : -10)));
                prefs.edit().putInt("textZoom", z).apply();
                web.getSettings().setTextZoom(z);
            } else if (it.startsWith("Theme")) {
                String t = prefs.getString("theme", "Dark");
                prefs.edit().putString("theme", t.equals("Dark") ? "Sepia" : t.equals("Sepia") ? "Light" : "Dark").apply();
                savePos();
                if (type == BOOK) loadChapter(curChapter, curFrac); else { restoreFrac = curFrac; web.reload(); }
            } else if (it.startsWith("Open with")) Library.openWith(this, file);
            else Library.share(this, file);
        }).show();
    }

    void goToPage() {
        if (pages == null) return;
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setHint("1 – " + pages.count());
        FrameLayout box = new FrameLayout(this);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        box.addView(e);
        new AlertDialog.Builder(this).setTitle("Go to page").setView(box).setPositiveButton("Go", (d, w) -> {
            try { int n = Integer.parseInt(e.getText().toString().trim()) - 1; web.evaluateJavascript("go(" + n + ",true)", null); } catch (Exception ignored) { }
        }).setNegativeButton("Cancel", null).show();
    }

    void contents() {
        if (book == null) return;
        String[] t = new String[book.chapters.size()];
        for (int i = 0; i < t.length; i++) t[i] = (i == curChapter ? "▶ " : "") + book.label(i);
        new AlertDialog.Builder(this).setTitle("Contents").setItems(t, (d, w) -> loadChapter(w, 0)).show();
    }

    void loadChapter(int i, float frac) {
        curChapter = i;
        restoreFrac = frac;
        curFrac = frac;
        updateInfo();
        web.loadUrl(BASE + "book/" + encodePath(book.chapters.get(i)));
    }

    static String encodePath(String p) {
        StringBuilder sb = new StringBuilder();
        for (String seg : p.split("/", -1)) { if (sb.length() > 0) sb.append('/'); sb.append(Uri.encode(seg)); }
        return sb.toString();
    }

    // ------------------------------------------------------------------ serving

    String[] colors() {
        String t = prefs.getString("theme", "Dark");
        if (t.equals("Sepia")) return new String[]{"#f4ecd8", "#3b2f1e", "#8a4b12"};
        if (t.equals("Light")) return new String[]{"#ffffff", "#141414", "#1a5fb4"};
        return new String[]{"#121212", "#dddddd", "#6fd3ff"};
    }

    String readerCss() {
        String[] c = colors();
        return "html,body{background:" + c[0] + "!important;color:" + c[1] + "!important}"
            + "body{margin:0 auto!important;padding:" + (topBar.getHeight() > 0 ? 64 : 64) + "px 18px 90px!important;max-width:42em;line-height:1.65!important;word-wrap:break-word;-webkit-tap-highlight-color:transparent}"
            + "body *{color:inherit!important;background-color:transparent!important;max-width:100%}"
            + "img,svg,video,image{max-width:100%!important;height:auto!important}a,a *{color:" + c[2] + "!important}"
            + "pre{white-space:pre-wrap!important;font-family:inherit}";
    }

    String trackJs(float restore) {
        return "(function(){var R=" + restore + ";function h(){return Math.max(1,document.documentElement.scrollHeight-innerHeight)}"
            + "function r(){if(R>0)scrollTo(0,R*h())}if(document.readyState=='complete')r();else addEventListener('load',r);setTimeout(r,300);"
            + "var t=0;addEventListener('scroll',function(){var n=Date.now();if(n-t>400){t=n;Reader.pos(scrollY/h())}},{passive:true});"
            + "addEventListener('click',function(e){if(e.target.closest&&e.target.closest('a'))return;Reader.bar()})})();";
    }

    String inject(String html, float restore) {
        String head = "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"/><style>" + readerCss() + "</style>"
            + "<script>//<![CDATA[\n" + trackJs(restore) + "\n//]]></script>";
        String low = html.toLowerCase(Locale.ROOT);
        int h = low.indexOf("<head");
        if (h >= 0) { int e = html.indexOf('>', h); if (e > 0) return html.substring(0, e + 1) + head + html.substring(e + 1); }
        int b = low.indexOf("<body");
        if (b >= 0) return html.substring(0, b) + "<head>" + head + "</head>" + html.substring(b);
        return head + html;
    }

    WebResourceResponse respond(String mime, byte[] b) {
        HashMap<String, String> h = new HashMap<>();
        h.put("Cache-Control", "no-store");
        return new WebResourceResponse(mime, mime.startsWith("text/") || mime.contains("xml") ? "utf-8" : null, 200, "OK", h, new ByteArrayInputStream(b));
    }

    WebResourceResponse notFound() { return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", null, new ByteArrayInputStream(new byte[0])); }

    static String mimeOf(String name) {
        String e = Library.ext(name);
        switch (e) {
            case "xhtml": case "xht": return "application/xhtml+xml";
            case "html": case "htm": return "text/html";
            case "css": return "text/css";
            case "js": return "application/javascript";
            case "svg": return "image/svg+xml";
            case "ttf": return "font/ttf";
            case "otf": return "font/otf";
            case "woff": return "font/woff";
            case "woff2": return "font/woff2";
            case "xml": case "opf": case "ncx": return "application/xml";
            default: return Pages.isImage(name) ? Pages.imageMime(name) : "application/octet-stream";
        }
    }

    WebResourceResponse serve(Uri u) {
        if (!HOST.equals(u.getHost())) return null;
        String p = u.getPath() == null ? "/" : u.getPath();
        try {
            if (type == PAGES) {
                if (p.equals("/index.html")) return respond("text/html", pagesHtml().getBytes(StandardCharsets.UTF_8));
                if (p.startsWith("/p/") && pages != null) {
                    int i = Integer.parseInt(p.substring(3));
                    return respond(pages.mime(i), pages.page(i, pageWidth));
                }
            } else if (type == BOOK && p.startsWith("/book/")) {
                String path = Uri.decode(p.substring(6));
                try (InputStream in = book.open(path)) {
                    if (in == null) return notFound();
                    byte[] b = Pages.readAll(in);
                    String m = mimeOf(path);
                    if (m.equals("application/xhtml+xml") || m.equals("text/html")) {
                        String html = new String(b, StandardCharsets.UTF_8);
                        int idx = book.chapters.indexOf(path);
                        if (idx >= 0 && idx < book.chapters.size() - 1) {
                            String nx = "<p style=\"text-align:center;margin:48px 0 24px\"><a href=\"/book/" + encodePath(book.chapters.get(idx + 1)).replace("&", "&amp;")
                                + "\" style=\"display:inline-block;padding:12px 22px;border:1px solid currentColor;border-radius:24px;text-decoration:none\">Next chapter ›</a></p>";
                            int end = html.toLowerCase(Locale.ROOT).lastIndexOf("</body>");
                            html = end >= 0 ? html.substring(0, end) + nx + html.substring(end) : html + nx;
                        }
                        float r = idx == curChapter ? restoreFrac : 0;
                        restoreFrac = -1;
                        return respond(m, inject(html, r).getBytes(StandardCharsets.UTF_8));
                    }
                    return respond(m, b);
                }
            } else if (type == TEXT && p.startsWith("/text/")) {
                String name = Uri.decode(p.substring(6));
                File f = new File(file.getParentFile(), name);
                if (!f.getCanonicalPath().startsWith(file.getParentFile().getCanonicalPath())) return notFound();
                if (!f.exists()) return notFound();
                if (f.equals(file)) {
                    if (f.length() > 12L * 1024 * 1024) throw new IOException("Too big to show");
                    byte[] b;
                    try (InputStream in = new FileInputStream(f)) { b = Pages.readAll(in); }
                    String e = Library.ext(f.getName());
                    String html;
                    if (e.equals("html") || e.equals("htm") || e.equals("xhtml")) html = new String(b, StandardCharsets.UTF_8);
                    else html = "<html><head></head><body><pre>" + TextUtils.htmlEncode(new String(b, StandardCharsets.UTF_8)) + "</pre></body></html>";
                    float r = restoreFrac;
                    restoreFrac = -1;
                    return respond("text/html", inject(html, r).getBytes(StandardCharsets.UTF_8));
                }
                try (InputStream in = new FileInputStream(f)) { return respond(mimeOf(name), Pages.readAll(in)); }
            }
        } catch (Exception e) { return notFound(); }
        return notFound();
    }

    String pagesHtml() {
        boolean paged = prefs.getBoolean("paged", false), rtl = paged && prefs.getBoolean("rtl", false);
        return "<!doctype html><html><head><meta name=viewport content=\"width=device-width,initial-scale=1,minimum-scale=1,maximum-scale=8,user-scalable=yes\"><style>"
            + "html,body{margin:0;background:#111;-webkit-tap-highlight-color:transparent}"
            + "#c.s .pg{min-height:60vh;margin:0 auto 6px;display:flex;align-items:center;justify-content:center}#c.s img{display:block;width:100%;height:auto}"
            + "#c.p{display:flex;overflow-x:auto;overflow-y:hidden;scroll-snap-type:x mandatory;height:100vh;scrollbar-width:none}#c.p::-webkit-scrollbar{display:none}"
            + "#c.p .pg{flex:0 0 100vw;height:100vh;scroll-snap-align:start;display:flex;align-items:center;justify-content:center}"
            + "#c.p img{max-width:100vw;max-height:100vh;object-fit:contain}#c.r{direction:rtl}"
            + ".pg span{color:#555;font:14px sans-serif}"
            + "</style></head><body><div id=c class=\"" + (paged ? "p" : "s") + (rtl ? " r" : "") + "\"></div><script>"
            + "var N=" + pages.count() + ",T=" + curPage + ",P=" + paged + ",RTL=" + rtl + ",c=document.getElementById('c'),until=Date.now()+5000,cur=-1;"
            + "var io=new IntersectionObserver(function(es){es.forEach(function(e){if(e.isIntersecting){var im=e.target.firstChild;if(!im.src)im.src=im.dataset.s}})},{root:P?c:null,rootMargin:P?'0px 200% 0px 200%':'200% 0px 200% 0px'});"
            + "for(var i=0;i<N;i++){var d=document.createElement('div');d.className='pg';d.id='p'+i;var im=document.createElement('img');im.dataset.s='/p/'+i;"
            + "im.onload=function(){this.parentNode.style.minHeight='0';var s=this.nextSibling;if(s)s.remove();if(Date.now()<until)go(T,false)};"
            + "d.appendChild(im);var sp=document.createElement('span');sp.textContent=(i+1);d.appendChild(sp);c.appendChild(d);io.observe(d)}"
            + "function go(i,user){i=Math.max(0,Math.min(N-1,i));if(user)until=0;var e=document.getElementById('p'+i);if(e)e.scrollIntoView({block:'start',inline:'start',behavior:user&&P?'smooth':'auto'})}"
            + "function track(){var e=document.elementFromPoint(innerWidth/2,innerHeight/2);e=e&&e.closest?e.closest('.pg'):null;if(!e)return;var i=+e.id.slice(1);if(i!==cur){cur=i;if(Date.now()>until)T=i;Reader.page(i)}}"
            + "var tt=0;function ts(){var n=Date.now();if(n-tt>250){tt=n;track()}else setTimeout(track,260)}"
            + "addEventListener('scroll',ts,{passive:true});c.addEventListener('scroll',ts,{passive:true});"
            + "['touchstart','wheel'].forEach(function(n){addEventListener(n,function(){until=0},{passive:true})});"
            + "document.addEventListener('click',function(ev){var vv=window.visualViewport;if(vv&&vv.scale>1.05){Reader.bar();return}var x=ev.clientX/innerWidth;"
            + "if(P&&x<0.3){go(cur+(RTL?1:-1),true)}else if(P&&x>0.7){go(cur+(RTL?-1:1),true)}else Reader.bar()});"
            + "go(T,false);setTimeout(track,400);</script></body></html>";
    }

    // ------------------------------------------------------------------ position

    final class Bridge {
        @JavascriptInterface public void page(int i) { runOnUiThread(() -> { curPage = i; updateInfo(); }); }
        @JavascriptInterface public void pos(float f) { curFrac = f; }
        @JavascriptInterface public void bar() { runOnUiThread(() -> toggleBars()); }
    }

    void savePos() {
        if (prefs == null || posKey == null) return;
        String v = type == PAGES ? "p:" + curPage : type == BOOK ? "c:" + curChapter + ":" + curFrac : "t:" + curFrac;
        prefs.edit().putString(posKey, v).apply();
    }

    @Override protected void onPause() { super.onPause(); savePos(); }

    @Override public void onBackPressed() {
        if (type == BOOK && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        savePos();
        if (web != null) { web.loadUrl("about:blank"); web.destroy(); }
        if (pages != null) pages.close();
        if (book != null) book.close();
        super.onDestroy();
    }
}
