package net.pocket.fmhy;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.*;
import android.widget.*;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

/**
 * Reads the game list of a multi-game site inside the app (a hidden browser collects the cards, follows
 * pagination and category links, drops duplicates) and, when a game is tapped, loads its page in the
 * background, catches the .swf and saves it to the library. Without a "site" extra it shows every cached
 * site merged together.
 */
public class FlashCatalogActivity extends Activity {
    static final int BG = 0xFF090C16, PANEL = 0xFF151A2C, STROKE = 0xFF262C45, ACCENT = 0xFF35E8DA, FG = 0xFFFFFFFF, MUTED = 0xFFA3A9C2;
    static final int MAX_PAGES = 80, MAX_DRY = 5;

    /** Finds game cards: repeated same-site links that contain a picture. Returns {games, next}. */
    static final String EXTRACT =
        "(function(home){try{"
        + "var H=location.host.replace(/^www\\./,'');"
        + "function abs(u){try{return new URL(u,location.href).href}catch(e){return ''}}"
        + "function pic(a){var i=a.querySelector('img');if(!i)return '';"
        + "var s=i.getAttribute('data-src')||i.getAttribute('data-lazy-src')||i.getAttribute('data-original')||i.currentSrc||i.getAttribute('src')||'';"
        + "if(!s||s.indexOf('data:')==0){var ss=i.getAttribute('srcset')||i.getAttribute('data-srcset')||'';s=ss.trim().split(/\\s+/)[0]||''}"
        + "return s?abs(s):''}"
        + "var bad=/(^|\\/)(page|category|categories|genre|genres|tag|tags|search|login|register|signup|about|contact|privacy|terms|dmca|faq|blog|news|user|users|forum|profile|developer|developers|publisher|collection|collections|language|release-year|play-mode)(\\/|$)/i;"
        + "var groups={};var as=document.querySelectorAll('a[href]');"
        + "for(var k=0;k<as.length;k++){var a=as[k];var h=abs(a.getAttribute('href'));if(h.indexOf('http')!=0)continue;"
        + "var u;try{u=new URL(h)}catch(e){continue}"
        + "if(u.host.replace(/^www\\./,'')!=H)continue;"
        + "var im=pic(a);if(!im)continue;"
        + "var segs=u.pathname.split('/').filter(Boolean);if(!segs.length)continue;"
        + "var parent=segs.slice(0,-1).join('/');if(bad.test(u.pathname))continue;"
        + "var shape=segs.length+':'+parent.replace(/[0-9a-f]{12,}/g,'*');"
        + "var t=(a.getAttribute('title')||'').trim();var img=a.querySelector('img');"
        + "if(!t&&img)t=(img.getAttribute('alt')||'').trim();"
        + "if(!t)t=(a.innerText||'').trim().split('\\n')[0].trim();"
        + "t=t.replace(/\\s+\\d+(\\.\\d+)?%?$/,'').replace(/^(play|free)\\s+/i,'').slice(0,80);"
        + "if(!t){t=decodeURIComponent(segs[segs.length-1]).replace(/[-_]+/g,' ')}"
        + "var key=h.split('#')[0];(groups[shape]=groups[shape]||{}).items=(groups[shape].items||[]);"
        + "if(!groups[shape].seen)groups[shape].seen={};if(groups[shape].seen[key])continue;groups[shape].seen[key]=1;"
        + "groups[shape].items.push({u:key,t:t,i:im})}"
        + "var top=0;for(var s in groups)top=Math.max(top,groups[s].items.length);"
        + "var games=[];for(var s2 in groups){var g=groups[s2].items;if(g.length>=3&&g.length>=top*0.5)games=games.concat(g)}"
        + "var next=[];var seenN={};function addN(x){var u=abs(x);if(u.indexOf('http')!=0)return;try{if(new URL(u).host.replace(/^www\\./,'')!=H)return}catch(e){return}u=u.split('#')[0];if(seenN[u])return;seenN[u]=1;next.push(u)}"
        + "var rn=document.querySelector('a[rel=next],link[rel=next]');if(rn)addN(rn.getAttribute('href'));"
        + "for(var n=0;n<as.length;n++){var x=as[n];var tx=(x.innerText||x.getAttribute('aria-label')||'').trim();var hr=x.getAttribute('href')||'';"
        + "if(/^(next|next page|older|more games|more|[\\u203a\\u00bb>]+|next\\s*[\\u203a\\u00bb>]+)$/i.test(tx)||/[?&](page|p|paged|pg)=\\d+/.test(hr)||/\\/page\\/\\d+/.test(hr))addN(hr)}"
        + "var cats=[];if(home){for(var c=0;c<as.length&&cats.length<30;c++){var y=as[c];if(y.querySelector('img'))continue;var hh=abs(y.getAttribute('href')||'');"
        + "var uu;try{uu=new URL(hh)}catch(e){continue}if(uu.host.replace(/^www\\./,'')!=H)continue;"
        + "if(/(genre|categor|games\\/|tag\\/|collection|\\/all|\\/new|popular|trending|top)/i.test(uu.pathname)&&uu.pathname.split('/').filter(Boolean).length<=3&&hh.split('#')[0]!=location.href){var k2=hh.split('#')[0];if(cats.indexOf(k2)<0)cats.push(k2)}}}"
        + "return JSON.stringify({games:games,next:next.slice(0,20),cats:cats})}catch(e){return JSON.stringify({games:[],next:[],cats:[]})}})";

    static final String SCROLL = "(function(){window.scrollTo(0,document.body.scrollHeight);setTimeout(function(){window.scrollTo(0,document.body.scrollHeight)},700)})()";

    static final String CLICKPLAY =
        "(function(){var r=/^\\s*(play|play now|play game|start|start game|click to play|launch)\\s*[!.]*\\s*$/i;"
        + "var els=document.querySelectorAll('button,a,div,span,input[type=button]');var n=0;"
        + "for(var i=0;i<els.length&&n<2;i++){var t=(els[i].innerText||els[i].value||'').trim();"
        + "if(t.length<20&&r.test(t)){try{els[i].click();n++}catch(e){}}}"
        + "var rp=document.querySelector('ruffle-player,ruffle-embed,ruffle-object');if(rp){try{rp.click()}catch(e){}}})()";

    final Handler ui = new Handler(Looper.getMainLooper());
    String site = "", name = "";
    boolean merged;
    final ArrayList<FlashCatalog.Entry> all = new ArrayList<>();
    final ArrayList<FlashCatalog.Entry> shown = new ArrayList<>();
    final HashSet<String> seenUrl = new HashSet<>(), seenTitle = new HashSet<>();
    final HashMap<String, FlashLib.Game> inLibrary = new HashMap<>();

    TextView status, action;
    EditText search;
    RecyclerView grid;
    Adapter adapter;
    FrameLayout root;

    // crawl state
    WebView crawl;
    final ArrayDeque<String> queue = new ArrayDeque<>();
    final HashSet<String> visited = new HashSet<>();
    boolean crawling;
    int pageSeq, pages, dry, scheduled, token;

    // resolve state
    WebView sniff;
    AlertDialog busy;
    boolean resolving;
    int resolveSeq;
    long resolveStart, firstFound;
    FlashCatalog.Entry resolveEntry;
    final LinkedHashMap<String, String> found = new LinkedHashMap<>();
    final ConcurrentHashMap<String, Map<String, String>> seenHeaders = new ConcurrentHashMap<>();
    String ogImage = "", pageTitle = "";
    boolean bootViaDocStart;

    int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + .5f); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        site = getIntent().getStringExtra("site") == null ? "" : getIntent().getStringExtra("site");
        name = getIntent().getStringExtra("name") == null ? site : getIntent().getStringExtra("name");
        merged = site.isEmpty();

        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        root.addView(col, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(6), dp(6), dp(12), dp(6));
        top.setBackgroundColor(PANEL);
        ImageView close = new ImageView(this);
        close.setImageResource(R.drawable.ic_arrow_back);
        close.setColorFilter(FG);
        close.setPadding(dp(10), dp(10), dp(10), dp(10));
        close.setOnClickListener(v -> finish());
        top.addView(close, new LinearLayout.LayoutParams(dp(44), dp(44)));
        TextView title = new TextView(this);
        title.setText(merged ? "All saved lists" : name);
        title.setTextColor(FG);
        title.setTextSize(17);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        action = new TextView(this);
        action.setTextColor(ACCENT);
        action.setTextSize(14);
        action.setTypeface(Typeface.DEFAULT_BOLD);
        action.setPadding(dp(12), dp(8), dp(4), dp(8));
        action.setOnClickListener(v -> { if (crawling) finishCrawl(); else startActivity(new Intent(this, FlashBrowserActivity.class).putExtra("url", site)); });
        top.addView(action);
        col.addView(top, new LinearLayout.LayoutParams(-1, -2));

        search = new EditText(this);
        search.setHint("Search games");
        search.setHintTextColor(MUTED);
        search.setTextColor(FG);
        search.setTextSize(15);
        search.setSingleLine(true);
        search.setPadding(dp(16), dp(10), dp(16), dp(10));
        GradientDrawable sb = new GradientDrawable();
        sb.setColor(PANEL);
        sb.setCornerRadius(dp(22));
        sb.setStroke(dp(1), STROKE);
        search.setBackground(sb);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b2, int c) { }
            public void onTextChanged(CharSequence s, int a, int b2, int c) { }
            public void afterTextChanged(Editable e) { applyFilter(); }
        });
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
        sp.setMargins(dp(12), dp(10), dp(12), dp(4));
        col.addView(search, sp);

        status = new TextView(this);
        status.setTextColor(MUTED);
        status.setTextSize(12);
        status.setPadding(dp(18), dp(4), dp(18), dp(4));
        col.addView(status, new LinearLayout.LayoutParams(-1, -2));

        grid = new RecyclerView(this);
        grid.setLayoutManager(new GridLayoutManager(this, 2));
        grid.setClipToPadding(false);
        grid.setPadding(dp(7), dp(4), dp(7), dp(16));
        adapter = new Adapter();
        grid.setAdapter(adapter);
        col.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);

        refreshLibrary();
        if (merged) {
            int[] n = new int[1];
            all.addAll(FlashCatalog.loadAll(this, n));
            action.setVisibility(View.GONE);
            status.setText(all.size() + " games from " + n[0] + " site" + (n[0] == 1 ? "" : "s") + " (duplicates removed)");
            if (all.isEmpty()) status.setText("Nothing yet. Open a site from the Flash tab first so its game list is collected.");
            applyFilter();
        } else {
            for (FlashCatalog.Entry e : FlashCatalog.load(this, site)) { all.add(e); index(e); }
            applyFilter();
            action.setText("Browse site");
            status.setText(all.isEmpty() ? "No games yet. Tap Browse site and scroll; game links are collected as you go." : all.size() + " games · tap Browse site to find more");
        }
    }

    void index(FlashCatalog.Entry e) {
        seenUrl.add(FlashCatalog.normUrl(e.url));
        String k = FlashCatalog.norm(e.title);
        if (!k.isEmpty()) seenTitle.add(k);
    }

    void refreshLibrary() {
        inLibrary.clear();
        for (FlashLib.Game g : FlashLib.load(this)) if (g.pageUrl != null && !g.pageUrl.isEmpty()) inLibrary.put(FlashCatalog.normUrl(g.pageUrl), g);
    }

    void applyFilter() {
        String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        shown.clear();
        for (FlashCatalog.Entry e : all) if (q.isEmpty() || e.title.toLowerCase(Locale.ROOT).contains(q)) shown.add(e);
        adapter.notifyDataSetChanged();
    }

    // ------------------------------------------------------------------ crawling the list

    void startCrawl(boolean keep) {
        if (crawling || merged) return;
        crawling = true;
        token++;
        queue.clear();
        visited.clear();
        pages = 0;
        dry = 0;
        queue.add(site);
        visited.add(FlashCatalog.normUrl(site));
        if (!keep) { all.clear(); seenUrl.clear(); seenTitle.clear(); }
        if (crawl == null) {
            crawl = new WebView(this);
            WebSettings s = crawl.getSettings();
            s.setJavaScriptEnabled(true);
            s.setDomStorageEnabled(true);
            s.setBlockNetworkImage(true);
            s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
            CookieManager.getInstance().setAcceptCookie(true);
            CookieManager.getInstance().setAcceptThirdPartyCookies(crawl, true);
            crawl.setWebViewClient(new WebViewClient() {
                @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                    String sch = r.getUrl().getScheme();
                    return !("http".equals(sch) || "https".equals(sch));
                }
                @Override public void onPageFinished(WebView v, String url) {
                    if (!crawling || scheduled == pageSeq) return;
                    scheduled = pageSeq;
                    final int seq = pageSeq, tk = token;
                    ui.postDelayed(() -> { if (crawling && seq == pageSeq && tk == token) crawl.evaluateJavascript(SCROLL, null); }, 1800);
                    ui.postDelayed(() -> { if (crawling && seq == pageSeq && tk == token) extract(seq, tk); }, 3800);
                }
            });
            root.addView(crawl, new FrameLayout.LayoutParams(1, 1, Gravity.BOTTOM | Gravity.END));
        }
        action.setText("Stop");
        nextPage();
    }

    void nextPage() {
        if (!crawling) return;
        if (queue.isEmpty() || pages >= MAX_PAGES || dry >= MAX_DRY) { finishCrawl(); return; }
        String u = queue.poll();
        pages++;
        pageSeq++;
        final int seq = pageSeq, tk = token;
        status.setText("Reading page " + pages + " · " + all.size() + " games found");
        crawl.loadUrl(u);
        ui.postDelayed(() -> { if (crawling && seq == pageSeq && tk == token) { dry++; nextPage(); } }, 30000);
    }

    void extract(int seq, int tk) {
        crawl.evaluateJavascript(EXTRACT + "(" + (pages == 1) + ")", value -> {
            if (!crawling || seq != pageSeq || tk != token) return;
            int fresh = 0;
            try {
                if (value != null && !value.equals("null")) {
                    JSONObject j = new JSONObject(String.valueOf(new JSONTokener(value).nextValue()));
                    JSONArray g = j.optJSONArray("games");
                    if (g != null) for (int i = 0; i < g.length(); i++) {
                        JSONObject o = g.getJSONObject(i);
                        FlashCatalog.Entry e = new FlashCatalog.Entry();
                        e.url = o.optString("u");
                        e.title = o.optString("t").trim();
                        e.thumb = o.optString("i");
                        e.site = site;
                        String ku = FlashCatalog.normUrl(e.url), kt = FlashCatalog.norm(e.title);
                        if (e.url.isEmpty() || seenUrl.contains(ku) || (!kt.isEmpty() && seenTitle.contains(kt))) continue;
                        all.add(e);
                        index(e);
                        fresh++;
                    }
                    JSONArray nx = j.optJSONArray("next");
                    if (nx != null) for (int i = nx.length() - 1; i >= 0; i--) {
                        String u = nx.getString(i);
                        if (visited.add(FlashCatalog.normUrl(u)) && queue.size() < 300) queue.addFirst(u);
                    }
                    JSONArray cs = j.optJSONArray("cats");
                    if (cs != null) for (int i = 0; i < cs.length(); i++) {
                        String u = cs.getString(i);
                        if (visited.add(FlashCatalog.normUrl(u)) && queue.size() < 300) queue.addLast(u);
                    }
                }
            } catch (Exception ignored) { }
            dry = fresh == 0 ? dry + 1 : 0;
            pageSeq++;
            if (pages % 3 == 0) FlashCatalog.save(this, site, all);
            applyFilter();
            ui.postDelayed(this::nextPage, 250);
        });
    }

    void finishCrawl() {
        crawling = false;
        token++;
        pageSeq++;
        if (crawl != null) crawl.stopLoading();
        FlashCatalog.save(this, site, all);
        action.setText("Refresh");
        status.setText(all.isEmpty()
            ? "No game list could be read from this site. It may load games in a way the app can't read."
            : all.size() + " games · tap Refresh to look for more");
        applyFilter();
    }

    // ------------------------------------------------------------------ getting the swf for one game

    void open(FlashCatalog.Entry e) {
        FlashLib.Game have = inLibrary.get(FlashCatalog.normUrl(e.url));
        if (have != null) { startActivity(FlashLib.playIntent(this, have)); return; }
        if (resolving) return;
        Flashpoint.check(this, e.title, new String[]{e.url}, () -> startResolve(e));
    }

    void startResolve(FlashCatalog.Entry e) {
        resolving = true;
        resolveEntry = e;
        resolveSeq++;
        final int seq = resolveSeq;
        synchronized (found) { found.clear(); }
        seenHeaders.clear();
        ogImage = "";
        pageTitle = "";
        firstFound = 0;
        resolveStart = System.currentTimeMillis();
        if (sniff == null) buildSniffer();
        busy = new AlertDialog.Builder(this).setTitle(e.title).setMessage("Looking for the game file…")
            .setNegativeButton("Cancel", (d, w) -> stopResolve()).setOnCancelListener(d -> stopResolve()).show();
        sniff.loadUrl(e.url);
        for (int d : new int[]{1500, 4000, 7000, 11000, 16000, 22000}) ui.postDelayed(() -> { if (resolving && seq == resolveSeq) scan(); }, d);
        for (int d : new int[]{3500, 8000, 13000}) ui.postDelayed(() -> { if (resolving && seq == resolveSeq) sniff.evaluateJavascript(CLICKPLAY, null); }, d);
        ui.postDelayed(() -> poll(seq), 700);
    }

    void buildSniffer() {
        sniff = new WebView(this);
        WebSettings s = sniff.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(sniff, true);
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(sniff, FlashWeb.BOOT, Collections.singleton("*"));
            bootViaDocStart = true;
        }
        sniff.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                FlashWeb.noteSiteRuffle(u);
        if (FlashWeb.HOST.equals(u.getHost())) return FlashWeb.serve(FlashCatalogActivity.this, u);
                String path = u.getPath() == null ? "" : u.getPath().toLowerCase(Locale.ROOT);
                if (path.endsWith(".swf")) {
                    try { if (r.getRequestHeaders() != null) seenHeaders.put(u.toString(), new HashMap<>(r.getRequestHeaders())); } catch (Throwable ignored) { }
                    note(u.toString(), "");
                }
                return null;
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                String sch = r.getUrl().getScheme();
                return !("http".equals(sch) || "https".equals(sch));
            }
            @Override public void onPageStarted(WebView v, String url, Bitmap icon) {
                if (!bootViaDocStart) v.evaluateJavascript(FlashWeb.BOOT, null);
            }
        });
        root.addView(sniff, new FrameLayout.LayoutParams(1, 1, Gravity.BOTTOM | Gravity.START));
    }

    void note(String url, String vars) {
        synchronized (found) {
            boolean isNew = !found.containsKey(url);
            if (isNew || !vars.isEmpty()) found.put(url, vars);
            if (isNew && firstFound == 0) firstFound = System.currentTimeMillis();
        }
    }

    void scan() {
        sniff.evaluateJavascript(FlashWeb.SCAN, value -> {
            try {
                if (value == null || value.equals("null")) return;
                JSONObject j = new JSONObject(String.valueOf(new JSONTokener(value).nextValue()));
                pageTitle = j.optString("title");
                String og = j.optString("og");
                if (!og.isEmpty()) ogImage = og;
                JSONArray a = j.optJSONArray("items");
                if (a != null) for (int i = 0; i < a.length(); i++) {
                    JSONObject it = a.getJSONObject(i);
                    String u = it.optString("u");
                    if (u.startsWith("http") && !FlashWeb.HOST.equals(Uri.parse(u).getHost())) note(u, it.optString("v"));
                }
            } catch (Exception ignored) { }
        });
    }

    void poll(int seq) {
        if (!resolving || seq != resolveSeq) return;
        long now = System.currentTimeMillis();
        boolean have;
        synchronized (found) { have = !found.isEmpty() && firstFound != 0 && now - firstFound > 2500; }
        if (have) { download(); return; }
        if (now - resolveStart > 32000) { fail(); return; }
        ui.postDelayed(() -> poll(seq), 700);
    }

    void stopResolve() {
        resolving = false;
        resolveSeq++;
        if (sniff != null) sniff.stopLoading();
        if (busy != null) { try { busy.dismiss(); } catch (Exception ignored) { } busy = null; }
    }

    void fail() {
        final FlashCatalog.Entry e = resolveEntry;
        stopResolve();
        new AlertDialog.Builder(this).setTitle("No Flash file found")
            .setMessage("“" + e.title + "” may be an HTML5 game, or it needs the site's own player. You can open its page and try by hand.")
            .setPositiveButton("Open page", (d, w) -> startActivity(new Intent(this, FlashBrowserActivity.class).putExtra("url", e.url)))
            .setNegativeButton("Close", null).show();
    }

    void download() {
        final FlashCatalog.Entry e = resolveEntry;
        final ArrayList<String> urls;
        synchronized (found) { urls = new ArrayList<>(found.keySet()); }
        String pick = urls.get(urls.size() - 1);
        for (int i = urls.size() - 1; i >= 0; i--)
            if (!urls.get(i).toLowerCase(Locale.ROOT).matches(".*(preload|loader|logo|sponsor|banner|intro|/ads?/).*")) { pick = urls.get(i); break; }
        final String swfUrl = pick, page = sniff.getUrl() == null ? e.url : sniff.getUrl();
        final String ua = sniff.getSettings().getUserAgentString();
        final String vars;
        synchronized (found) { vars = found.get(swfUrl) == null ? "" : found.get(swfUrl); }
        final String thumb = !e.thumb.isEmpty() ? e.thumb : ogImage;
        final Map<String, String> hdrs = seenHeaders.get(swfUrl);
        final int seq = resolveSeq;
        if (busy != null) busy.setMessage("Downloading…");
        if (sniff != null) sniff.stopLoading();
        new Thread(() -> {
            try {
                FlashLib.Game g = FlashLib.saveDownloaded(this, swfUrl, e.url, e.title, vars, ua, "", thumb, null, hdrs);
                runOnUiThread(() -> {
                    if (seq != resolveSeq) return;
                    stopResolve();
                    refreshLibrary();
                    adapter.notifyDataSetChanged();
                    new AlertDialog.Builder(this).setTitle("Saved “" + g.title + "”").setMessage("It's in your Flash library now.")
                        .setPositiveButton("Play now", (d, w) -> startActivity(new Intent(this, FlashPlayerActivity.class).putExtra("id", g.id)))
                        .setNegativeButton("Later", null).show();
                });
            } catch (Exception ex) {
                runOnUiThread(() -> {
                    if (seq != resolveSeq) return;
                    stopResolve();
                    new AlertDialog.Builder(this).setTitle("Could not save").setMessage(ex.getMessage())
                        .setPositiveButton("Open page", (d, w) -> startActivity(new Intent(this, FlashBrowserActivity.class).putExtra("url", e.url)))
                        .setNegativeButton("Close", null).show();
                });
            }
        }).start();
    }

    @Override protected void onResume() {
        super.onResume();
        refreshLibrary();
        if (!merged && !crawling) {
            ArrayList<FlashCatalog.Entry> fresh = FlashCatalog.load(this, site);
            if (fresh.size() != all.size()) {
                all.clear(); seenUrl.clear(); seenTitle.clear();
                for (FlashCatalog.Entry e : fresh) { all.add(e); index(e); }
                status.setText(all.size() + " games · tap Browse site to find more");
                applyFilter();
                return;
            }
        }
        adapter.notifyDataSetChanged();
    }

    @Override protected void onDestroy() {
        crawling = false;
        resolving = false;
        token++;
        resolveSeq++;
        ui.removeCallbacksAndMessages(null);
        if (crawl != null) { crawl.stopLoading(); crawl.destroy(); crawl = null; }
        if (sniff != null) { sniff.stopLoading(); sniff.destroy(); sniff = null; }
        super.onDestroy();
    }

    // ------------------------------------------------------------------ grid

    static final ExecutorService POOL = Executors.newFixedThreadPool(3);
    static final LruCache<String, Bitmap> CACHE = new LruCache<>(80);

    static class VH extends RecyclerView.ViewHolder {
        ImageView img;
        TextView letter, title, sub;
        FrameLayout frame;
        VH(View v) { super(v); }
    }

    class Adapter extends RecyclerView.Adapter<VH> {
        @Override public VH onCreateViewHolder(ViewGroup p, int t) {
            LinearLayout c = new LinearLayout(FlashCatalogActivity.this);
            c.setOrientation(LinearLayout.VERTICAL);
            c.setPadding(dp(8), dp(8), dp(8), dp(10));
            GradientDrawable g = new GradientDrawable();
            g.setColor(PANEL);
            g.setCornerRadius(dp(16));
            g.setStroke(dp(1), STROKE);
            c.setBackground(g);
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(-1, -2);
            lp.setMargins(dp(5), dp(5), dp(5), dp(5));
            c.setLayoutParams(lp);
            VH h = new VH(c);
            h.frame = new FrameLayout(FlashCatalogActivity.this);
            h.img = new ImageView(FlashCatalogActivity.this);
            h.img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            h.letter = new TextView(FlashCatalogActivity.this);
            h.letter.setGravity(Gravity.CENTER);
            h.letter.setTextSize(34);
            h.letter.setTypeface(Typeface.DEFAULT_BOLD);
            h.frame.addView(h.img, new FrameLayout.LayoutParams(-1, -1));
            h.frame.addView(h.letter, new FrameLayout.LayoutParams(-1, -1));
            c.addView(h.frame, new LinearLayout.LayoutParams(-1, dp(104)));
            h.title = new TextView(FlashCatalogActivity.this);
            h.title.setTextColor(FG);
            h.title.setTextSize(14);
            h.title.setTypeface(Typeface.DEFAULT_BOLD);
            h.title.setSingleLine(true);
            h.title.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
            tp.setMargins(dp(2), dp(8), dp(2), 0);
            c.addView(h.title, tp);
            h.sub = new TextView(FlashCatalogActivity.this);
            h.sub.setTextSize(12);
            h.sub.setSingleLine(true);
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-2, -2);
            sp.setMargins(dp(2), dp(2), dp(2), 0);
            c.addView(h.sub, sp);
            return h;
        }

        @Override public void onBindViewHolder(VH h, int pos) {
            final FlashCatalog.Entry e = shown.get(pos);
            int tint = Color.HSVToColor(new float[]{Math.abs(e.title.hashCode()) % 360, .55f, .95f});
            GradientDrawable fg = new GradientDrawable();
            fg.setColor((tint & 0x00FFFFFF) | 0x33000000);
            fg.setCornerRadius(dp(12));
            h.frame.setBackground(fg);
            h.frame.setClipToOutline(true);
            h.letter.setTextColor(tint);
            h.letter.setText(e.title.isEmpty() ? "?" : e.title.substring(0, 1).toUpperCase(Locale.ROOT));
            h.title.setText(e.title);
            boolean saved = inLibrary.containsKey(FlashCatalog.normUrl(e.url));
            h.sub.setText(saved ? "In library" : (merged ? Uri.parse(e.url).getHost() : "Tap to get"));
            h.sub.setTextColor(saved ? ACCENT : MUTED);
            h.img.setImageBitmap(null);
            h.img.setTag(e.thumb);
            if (!e.thumb.isEmpty()) loadThumb(e.thumb, h.img, h.letter);
            h.itemView.setOnClickListener(v -> open(e));
        }

        @Override public int getItemCount() { return shown.size(); }
    }

    void loadThumb(final String url, final ImageView iv, final TextView letter) {
        Bitmap b = CACHE.get(url);
        if (b != null) { iv.setImageBitmap(b); letter.setVisibility(View.INVISIBLE); return; }
        letter.setVisibility(View.VISIBLE);
        POOL.execute(() -> {
            Bitmap bmp = null;
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) Mobile Safari/537.36");
                c.setRequestProperty("Referer", site.isEmpty() ? url : site);
                try (InputStream in = c.getInputStream()) {
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) != -1) { bo.write(buf, 0, n); if (bo.size() > 2500000) throw new Exception("big"); }
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inSampleSize = 2;
                    bmp = BitmapFactory.decodeByteArray(bo.toByteArray(), 0, bo.size(), o);
                } finally { c.disconnect(); }
            } catch (Exception ignored) { }
            final Bitmap fb = bmp;
            if (fb != null) CACHE.put(url, fb);
            runOnUiThread(() -> {
                if (fb != null && url.equals(iv.getTag())) { iv.setImageBitmap(fb); letter.setVisibility(View.INVISIBLE); }
            });
        });
    }
}
