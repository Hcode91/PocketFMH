package net.pocket.fmhy;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.provider.Settings;
import android.webkit.WebResourceResponse;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Cheats for saved web games, applied only in the saved-game player:
 *  - Time skip: the page's clock runs ahead by a stored amount, so build and production timers finish.
 *  - Infinite gems / lots of coins: the game's script is patched as it's served (CleverApps engine games).
 *  - Custom patches: plain find-and-replace on the game's text files.
 * Cheats need the game cut off from the internet ("blocked"), so its servers never see the changes.
 */
final class Cheats {
    final SharedPreferences prefs;
    final String id;
    /** How many times each built-in patch matched since the player opened (to tell whether a game is supported). */
    final HashMap<String, Integer> hits = new HashMap<>();

    Cheats(SharedPreferences prefs, String id) { this.prefs = prefs; this.id = id; }

    /** Saved games are cut off from the internet unless the player allows it (progress stays on the phone). */
    boolean blocked() { return prefs.getBoolean("offline_" + id, true); }
    /** Publish names hidden inside the game's script wrappers so Value search can reach them (on unless turned off). */
    boolean expose() { return prefs.getBoolean("expose_" + id, true); }
    void setExpose(boolean b) { prefs.edit().putBoolean("expose_" + id, b).apply(); }
    void setBlocked(boolean b) { prefs.edit().putBoolean("offline_" + id, b).apply(); }
    long offset() { return prefs.getLong("timeoff_" + id, 0); }
    void addOffset(long ms) { prefs.edit().putLong("timeoff_" + id, offset() + ms).apply(); }
    boolean gems() { return prefs.getBoolean("gems_" + id, false); }
    boolean coins() { return prefs.getBoolean("coins_" + id, false); }
    void setGems(boolean b) { prefs.edit().putBoolean("gems_" + id, b).apply(); }
    void setCoins(boolean b) { prefs.edit().putBoolean("coins_" + id, b).apply(); }

    JSONArray custom() {
        try { return new JSONArray(prefs.getString("patches_" + id, "[]")); } catch (Exception e) { return new JSONArray(); }
    }
    void setCustom(JSONArray a) { prefs.edit().putString("patches_" + id, a.toString()).apply(); }

    /** Values frozen with Value search that are re-applied on every load: [{kind:"js"|"ls", key, path:[...], value}]. */
    JSONArray freezes() {
        try { return new JSONArray(prefs.getString("freezes_" + id, "[]")); } catch (Exception e) { return new JSONArray(); }
    }
    void setFreezes(JSONArray a) { prefs.edit().putString("freezes_" + id, a.toString()).apply(); }

    private static boolean same(JSONObject f, String kind, String key, JSONArray path) {
        return f != null && kind.equals(f.optString("kind")) && (kind.equals("js") || key.equals(f.optString("key")))
            && String.valueOf(f.optJSONArray("path")).equals(String.valueOf(path));
    }
    void addFreeze(String kind, String key, JSONArray path, String num, boolean asString) {
        removeFreeze(kind, key, path);
        try {
            JSONObject f = new JSONObject().put("kind", kind).put("key", key).put("path", path == null ? new JSONArray() : path);
            if (asString) f.put("value", num);
            else if (num.contains(".")) f.put("value", Double.parseDouble(num));
            else f.put("value", Long.parseLong(num));
            JSONArray a = freezes();
            a.put(f);
            setFreezes(a);
        } catch (Exception ignored) { }
    }
    void removeFreeze(String kind, String key, JSONArray path) {
        JSONArray a = freezes(), n = new JSONArray();
        for (int i = 0; i < a.length(); i++) if (!same(a.optJSONObject(i), kind, key, path)) n.put(a.opt(i));
        setFreezes(n);
    }

    Runnable valueSearch;

    boolean anyPatch() { return gems() || coins() || custom().length() > 0; }

    static boolean phoneOnline(Context c) {
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network n = cm.getActiveNetwork();
            NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
            return nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Exception e) { return true; }
    }

    /** Script run at the start of every page: no live connections when blocked, and the shifted clock. */
    String pageScript() {
        StringBuilder sb = new StringBuilder("(function(){");
        if (blocked()) sb.append("try{var WS=function(){var o={readyState:3,bufferedAmount:0,send:function(){},close:function(){},addEventListener:function(){},removeEventListener:function(){}};")
            .append("setTimeout(function(){try{o.onerror&&o.onerror({type:'error'});o.onclose&&o.onclose({type:'close',code:1006})}catch(e){}},0);return o};")
            .append("WS.CONNECTING=0;WS.OPEN=1;WS.CLOSING=2;WS.CLOSED=3;window.WebSocket=WS;window.EventSource=function(){return {close:function(){},addEventListener:function(){}}};")
            .append("if(navigator.sendBeacon)navigator.sendBeacon=function(){return true}}catch(e){}");
        JSONArray fz = freezes();
        if (fz.length() > 0) sb.append("try{var FZ=").append(fz.toString()).append(";")
            // Save-data values are written before the game reads them; game-object values are re-applied while it runs.
            .append("FZ.forEach(function(f){if(f.kind!=='ls')return;try{if(!f.path.length){localStorage.setItem(f.key,String(f.value));return}")
            .append("var j=JSON.parse(localStorage.getItem(f.key)),o=j;for(var i=0;i<f.path.length-1;i++)o=o[f.path[i]];o[f.path[f.path.length-1]]=f.value;localStorage.setItem(f.key,JSON.stringify(j))}catch(e){}});")
            .append("setInterval(function(){FZ.forEach(function(f){if(f.kind!=='js')return;try{var o=window;for(var i=0;i<f.path.length-1;i++){o=o[f.path[i]];if(o==null)return}")
            .append("var k=f.path[f.path.length-1];if(o[k]!==f.value)o[k]=f.value}catch(e){}})},200)}catch(e){}");
        long off = offset();
        if (off != 0) sb.append("try{var OFF=").append(off).append(";var RD=Date,now=RD.now.bind(RD);")
            .append("var D=function(a,b,c,d,e,f,g){if(!(this instanceof D))return new RD(now()+OFF).toString();var n=arguments.length;")
            .append("return n===0?new RD(now()+OFF):n===1?new RD(a):new RD(a,b,n>2?c:1,n>3?d:0,n>4?e:0,n>5?f:0,n>6?g:0)};")
            .append("D.prototype=RD.prototype;D.now=function(){return now()+OFF};D.parse=RD.parse;D.UTC=RD.UTC;")
            .append("try{Object.defineProperty(RD.prototype,'constructor',{value:D,configurable:true,writable:true})}catch(e){}window.Date=D}catch(e){}");
        return sb.append("})()").toString();
    }

    /** Built-in patches for games on the CleverApps engine (Fairyland and others on CrazyGames). */
    private static final String[][] GEMS = {
        {"canTakeHard=function\\((\\w)\\)\\{return this\\.gold>=\\1\\}", "canTakeHard=function($1){return!0}"},
        {"this\\.gold=(\\w)\\.gold\\|\\|0", "this.gold=Math.max($1.gold||0,99999)"},
        {"this\\.gold-=(\\w);", "this.gold-=0;"},
    };
    private static final String[][] COINS = {
        {"canTakeSoft=function\\((\\w)\\)\\{return this\\.soft>=\\1\\}", "canTakeSoft=function($1){return!0}"},
        {"this\\.soft=(\\w)\\.soft\\|\\|0", "this.soft=Math.max($1.soft||0,99999)"},
    };

    /** Applies active patches to a text file from the saved copy; returns the original if nothing changes. */
    WebResourceResponse patch(WebResourceResponse x) {
        if (x == null || !(anyPatch() || expose())) return x;
        String mime = x.getMimeType() == null ? "" : x.getMimeType().toLowerCase(Locale.ROOT);
        boolean js = mime.contains("javascript") || mime.contains("ecmascript");
        boolean html = mime.contains("html");
        boolean text = js || mime.startsWith("text/") || mime.contains("json");
        if (!text) return x;
        try {
            InputStream in = x.getData();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[65536];
            int n;
            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
            in.close();
            byte[] raw = bo.toByteArray();
            String s = new String(raw, "UTF-8"), orig = s;
            if (js && gems()) s = apply(s, GEMS, "gems");
            if (js && coins()) s = apply(s, COINS, "coins");
            if (js && expose()) { String t = ScopeExpose.transform(s); if (t != null) { s = t; count("expose"); } }
            if (html && expose()) s = ScopeExpose.stripIntegrity(s);
            JSONArray c = custom();
            for (int i = 0; i < c.length(); i++) {
                JSONObject p = c.optJSONObject(i);
                if (p == null || p.optString("find").isEmpty()) continue;
                if (s.contains(p.optString("find"))) { s = s.replace(p.optString("find"), p.optString("replace")); count("custom" + i); }
            }
            byte[] out = s.equals(orig) ? raw : s.getBytes("UTF-8");
            return new WebResourceResponse(x.getMimeType(), x.getEncoding(), x.getStatusCode(), x.getReasonPhrase() == null || x.getReasonPhrase().isEmpty() ? "OK" : x.getReasonPhrase(),
                x.getResponseHeaders(), new ByteArrayInputStream(out));
        } catch (Exception e) { return x; }
    }

    private String apply(String s, String[][] rules, String key) {
        for (String[] r : rules) {
            Matcher m = Pattern.compile(r[0]).matcher(s);
            if (m.find()) { s = m.replaceAll(r[1]); count(key); }
        }
        return s;
    }

    private synchronized void count(String k) { hits.put(k, (hits.containsKey(k) ? hits.get(k) : 0) + 1); }
    synchronized boolean matched(String k) { return hits.containsKey(k); }

    /** Answer for anything not in the saved copy while the game is cut off: looks like no connection. */
    static WebResourceResponse refuse(android.webkit.WebResourceRequest r) {
        HashMap<String, String> h = new HashMap<>();
        String origin = r.getRequestHeaders() == null ? null : r.getRequestHeaders().get("Origin");
        h.put("Access-Control-Allow-Origin", origin != null ? origin : "*");
        return new WebResourceResponse("text/plain", "utf-8", 503, "Offline", h, new ByteArrayInputStream(new byte[0]));
    }

    static String span(long ms) {
        long m = ms / 60000;
        if (m < 60) return m + " min";
        long h = m / 60;
        if (h < 48) return h + " h " + (m % 60) + " min";
        return (h / 24) + " days " + (h % 24) + " h";
    }

    interface Changed { void reload(); }

    /** The Cheats menu. Asks to cut the game off from the internet first. */
    void show(Activity a, Changed changed) {
        if (!blocked()) {
            boolean online = phoneOnline(a);
            AlertDialog.Builder d = new AlertDialog.Builder(a).setTitle("Cheats need offline play")
                .setMessage((online ? "Your phone is online. " : "Your phone is offline. ")
                    + "You allowed this game online. So its servers never see your changes (they could overwrite or flag your progress), cheats only work with it cut off from the internet again. Your progress is kept on the phone either way.\n\n"
                    + "Blocking stops this game reaching the internet, whatever your phone's connection. Android doesn't let apps turn off your phone's Wi-Fi or data, "
                    + "but you can do that too from the internet panel.")
                .setPositiveButton("Block internet for this game", (x, w) -> { setBlocked(true); changed.reload(); show(a, changed); })
                .setNegativeButton("Cancel", null);
            if (online) d.setNeutralButton("Open internet panel", (x, w) -> openInternetPanel(a));
            d.show();
            return;
        }
        String gemsLabel = "Infinite gems: " + (gems() ? "ON" + (matched("gems") ? "" : " (not found in this game yet)") : "off");
        String coinsLabel = "Lots of coins: " + (coins() ? "ON" + (matched("coins") ? "" : " (not found in this game yet)") : "off");
        String[] items = {
            "Internet for this game: BLOCKED (tap to allow)",
            "Skip time: +10 minutes", "Skip time: +1 hour", "Skip time: +1 day",
            gemsLabel, coinsLabel,
            "Search hidden game code: " + (expose() ? "ON" + (matched("expose") ? "" : " (nothing hidden found)") : "off (tap if a game won't load)"),
            "Value search (find and change any number)…" + (freezes().length() > 0 ? " · " + freezes().length() + " frozen" : ""),
            "Custom patches (" + custom().length() + ")…",
        };
        new AlertDialog.Builder(a).setTitle("Cheats" + (offset() > 0 ? " · clock ahead " + span(offset()) : ""))
            .setItems(items, (d, w) -> {
                if (w == 0) {
                    new AlertDialog.Builder(a).setTitle("Allow internet?")
                        .setMessage("Gem and coin cheats, frozen values and custom patches will be turned off first, so the game's servers don't see them. "
                            + "Skipped time stays: the game has already saved timestamps in the future, and winding the clock back would break its timers.")
                        .setPositiveButton("Turn cheats off and allow", (x, y) -> { setGems(false); setCoins(false); setCustom(new JSONArray()); setFreezes(new JSONArray()); setBlocked(false); changed.reload(); })
                        .setNegativeButton("Cancel", null).show();
                } else if (w >= 1 && w <= 3) {
                    long ms = w == 1 ? 10 * 60000L : w == 2 ? 3600000L : 86400000L;
                    addOffset(ms);
                    Toast.makeText(a, "Clock moved ahead " + span(ms) + " (" + span(offset()) + " in total). Reloading…", Toast.LENGTH_SHORT).show();
                    changed.reload();
                } else if (w == 4) { setGems(!gems()); changed.reload(); show(a, changed); }
                else if (w == 5) { setCoins(!coins()); changed.reload(); show(a, changed); }
                else if (w == 6) { setExpose(!expose()); changed.reload(); show(a, changed); }
                else if (w == 7) { if (valueSearch != null) valueSearch.run(); }
                else editPatches(a, changed);
            })
            .setNegativeButton("Close", null).show();
    }

    static void openInternetPanel(Activity a) {
        try {
            if (Build.VERSION.SDK_INT >= 29) a.startActivity(new Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY));
            else a.startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS));
        } catch (Exception e) { Toast.makeText(a, "Couldn't open the internet settings", Toast.LENGTH_SHORT).show(); }
    }

    void editPatches(Activity a, Changed changed) {
        JSONArray c = custom();
        ArrayList<String> rows = new ArrayList<>();
        rows.add("+ Add a patch");
        for (int i = 0; i < c.length(); i++) {
            JSONObject p = c.optJSONObject(i);
            String f = p == null ? "" : p.optString("find");
            rows.add((matched("custom" + i) ? "✓ " : "· ") + (f.length() > 40 ? f.substring(0, 40) + "…" : f) + "  (tap to remove)");
        }
        new AlertDialog.Builder(a).setTitle("Custom patches")
            .setItems(rows.toArray(new String[0]), (d, w) -> {
                if (w == 0) addPatch(a, changed);
                else {
                    JSONArray n = new JSONArray();
                    for (int i = 0; i < c.length(); i++) if (i != w - 1) n.put(c.opt(i));
                    setCustom(n);
                    changed.reload();
                }
            })
            .setNegativeButton("Back", (d, w) -> show(a, changed)).show();
    }

    void addPatch(Activity a, Changed changed) {
        int p = (int) (16 * a.getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(p, p / 2, p, 0);
        EditText find = new EditText(a), rep = new EditText(a);
        find.setHint("Find (exact text in the game's files)");
        rep.setHint("Replace with");
        box.addView(find);
        box.addView(rep);
        new AlertDialog.Builder(a).setTitle("Add a patch")
            .setMessage("Changes the game's scripts and data files as they load. ✓ in the list means the text was found.")
            .setView(box)
            .setPositiveButton("Add", (d, w) -> {
                if (find.getText().length() == 0) return;
                try {
                    JSONArray c = custom();
                    c.put(new JSONObject().put("find", find.getText().toString()).put("replace", rep.getText().toString()));
                    setCustom(c);
                } catch (Exception ignored) { }
                changed.reload();
            })
            .setNegativeButton("Cancel", null).show();
    }
}
