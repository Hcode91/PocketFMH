package net.pocket.fmhy;

import android.content.Context;
import android.net.Uri;
import android.webkit.WebResourceResponse;
import java.io.*;
import java.util.HashMap;
import java.util.regex.Pattern;

/** Serves Ruffle and saved games to WebViews from a private https://ruffle.local origin, with no real network involved. */
final class FlashWeb {
    static final String HOST = "ruffle.local";
    /** Games often refuse mobile browsers ("WebGL not supported on mobile"), so the game browser and player present as desktop Chrome. */
    static final String DESKTOP_UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";
    static final String BASE = "https://ruffle.local/";
    private static final Pattern ID = Pattern.compile("[a-z0-9]{3,40}");

    /** Runs at document start in browse mode so pages that look for a Flash plugin find Ruffle. */
    static final String BOOT =
        "(function(){if(window.__ruffleBoot)return;window.__ruffleBoot=true;"
        + "window.RufflePlayer=window.RufflePlayer||{};"
        + "window.RufflePlayer.config={publicPath:'" + BASE + "',polyfills:true,autoplay:'auto',unmuteOverlay:'hidden',warnOnUnsupportedContent:false,contextMenu:'off',letterbox:'on'};"
        + "var s=document.createElement('script');s.src='" + BASE + "ruffle.js';(document.head||document.documentElement).appendChild(s);})();";

    /** Finds Flash embeds on the page and its title / preview image. */
    static final String SCAN =
        "(function(){var r=[];function add(u,v){if(!u)return;try{u=new URL(u,document.baseURI).href;}catch(e){return;}r.push({u:u,v:v||''});}"
        + "document.querySelectorAll('embed,ruffle-embed').forEach(function(e){add(e.getAttribute('src')||e.src,e.getAttribute('flashvars'));});"
        + "document.querySelectorAll('object,ruffle-object').forEach(function(o){var f=o.querySelector('param[name=flashvars]');var m=o.querySelector('param[name=movie]');"
        + "add(o.getAttribute('data')||(m&&m.getAttribute('value')),(f&&f.getAttribute('value'))||o.getAttribute('flashvars'));});"
        + "var og=document.querySelector('meta[property=\"og:image\"]');"
        + "return JSON.stringify({title:document.title,og:og?og.content:'',items:r});})()";

    private static final HashMap<String, String> MIME = new HashMap<>();
    static {
        MIME.put("js", "application/javascript");
        MIME.put("mjs", "application/javascript");
        MIME.put("wasm", "application/wasm");
        MIME.put("html", "text/html");
        MIME.put("map", "application/json");
        MIME.put("json", "application/json");
        MIME.put("swf", "application/x-shockwave-flash");
    }

    static String mime(String path) {
        int k = path.lastIndexOf('.');
        String m = k < 0 ? null : MIME.get(path.substring(k + 1).toLowerCase());
        return m == null ? "application/octet-stream" : m;
    }

    private static WebResourceResponse respond(String mime, int code, String reason, InputStream in) {
        HashMap<String, String> h = new HashMap<>();
        h.put("Access-Control-Allow-Origin", "*");
        h.put("Cross-Origin-Resource-Policy", "cross-origin");
        h.put("Cache-Control", "no-cache");
        return new WebResourceResponse(mime, "utf-8", code, reason, h, in);
    }

    /** Serves a saved game's file in answer to a request for its original address. */
    static WebResourceResponse serveGame(Context c, String id) {
        File f = FlashLib.swf(c, id);
        try {
            if (f.exists()) return respond("application/x-shockwave-flash", 200, "OK", new FileInputStream(f));
        } catch (IOException ignored) { }
        return respond("text/plain", 404, "Not Found", new ByteArrayInputStream(new byte[0]));
    }

    static WebResourceResponse serve(Context c, Uri uri) {
        String path = uri.getPath() == null ? "/" : uri.getPath();
        try {
            if (path.startsWith("/games/")) {
                String name = path.substring(7);
                String id = name.endsWith(".swf") ? name.substring(0, name.length() - 4) : "";
                if (ID.matcher(id).matches()) {
                    File f = FlashLib.swf(c, id);
                    if (f.exists()) return respond("application/x-shockwave-flash", 200, "OK", new FileInputStream(f));
                }
                return respond("text/plain", 404, "Not Found", new ByteArrayInputStream(new byte[0]));
            }
            String asset = path.equals("/player.html") ? "flash/player.html" : "ruffle" + path;
            if (asset.contains("..")) throw new IOException("bad path");
            return respond(mime(path), 200, "OK", c.getAssets().open(asset));
        } catch (IOException e) {
            return respond("text/plain", 404, "Not Found", new ByteArrayInputStream(new byte[0]));
        }
    }
}
