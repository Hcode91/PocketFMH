package net.pocket.fmhy;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputType;
import android.webkit.ValueCallback;
import android.webkit.WebView;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Value search (like a memory scanner) for saved web games: type a number you see in the game, change it in the
 * game, type the new number, and repeat until only the real place is left; then set it or freeze it.
 * The search itself runs in the page (assets/valuesearch.js). Frozen game-object and save values are kept per
 * game and re-applied on every load (see Cheats.pageScript); WebAssembly memory addresses change between loads,
 * so those freezes only last until the game is closed.
 */
final class ValueSearch {
    final Activity a;
    final WebView web;
    final Cheats cheats;
    final Runnable reload;
    boolean searched;
    String lastText = "";

    ValueSearch(Activity a, WebView web, Cheats cheats, Runnable reload) { this.a = a; this.web = web; this.cheats = cheats; this.reload = reload; }

    static String asset(Activity a, String name) {
        try (InputStream in = a.getAssets().open(name)) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            int n;
            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
            return bo.toString("UTF-8");
        } catch (Exception e) { return ""; }
    }

    static String unwrap(String res) {
        try { if (res != null && res.startsWith("\"")) return new JSONArray("[" + res + "]").getString(0); } catch (Exception ignored) { }
        return res;
    }

    /** Runs a __pvs call (loading the search code into the page first if needed) and hands back its JSON. */
    void call(String expr, ValueCallback<String> cb) {
        String js = asset(a, "valuesearch.js") + ";(function(){try{return " + expr + "}catch(e){return JSON.stringify({error:String(e)})}})()";
        web.evaluateJavascript(js, res -> cb.onReceiveValue(unwrap(res)));
    }

    /** Parses what was typed into a JavaScript number literal, or null. */
    static String number(String s) {
        try {
            double d = Double.parseDouble(s.trim().replace(",", ""));
            if (Double.isNaN(d) || Double.isInfinite(d)) return null;
            return d == Math.rint(d) && Math.abs(d) < 9e15 ? String.valueOf((long) d) : String.valueOf(d);
        } catch (Exception e) { return null; }
    }

    void show() {
        call("__pvs.counts()", res -> {
            JSONObject c = parse(res);
            searched = c != null && c.optInt("total") > 0 && searched;
            showSearch(searched ? status(c) : "Type a number you can see in the game right now, like your gems.");
        });
    }

    static JSONObject parse(String s) { try { return new JSONObject(s); } catch (Exception e) { return null; } }

    String status(JSONObject c) {
        if (c == null) return "The search didn't run. Make a debug report so it can be looked at.";
        if (c.has("error")) return "The search failed: " + c.optString("error");
        int total = c.optInt("total");
        if (total == 0) return "Nothing found with that number.\n\nCheck the number, or the game hides it inside its code (CleverApps games: use Infinite gems / Lots of coins instead). Start over to try again.";
        StringBuilder sb = new StringBuilder(total + " place" + (total == 1 ? "" : "s") + " found: ");
        sb.append(c.optInt("js")).append(" in game objects, ").append(c.optInt("ls")).append(" in save data");
        if (c.optBoolean("heap")) sb.append(", ").append(c.optInt("wasm")).append(" in game memory");
        sb.append(".");
        if (c.optBoolean("tooMany")) sb.append("\n\nThat number is very common in memory, so not every match could be kept. Start over with a less common number if the real one doesn't turn up.");
        if (total > 30) sb.append("\n\nNow change the number in the game (spend or earn some), type the new number and tap Search again.");
        else sb.append("\n\nTap Results to see them, or change the number in the game and search again to narrow it down.");
        return sb.toString();
    }

    void showSearch(String msg) {
        int p = (int) (16 * a.getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(p, p / 2, p, 0);
        TextView t = new TextView(a);
        t.setText(msg);
        t.setTextSize(15);
        box.addView(t);
        EditText in = new EditText(a);
        in.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
        in.setHint(searched ? "New value" : "Value to find");
        box.addView(in);
        AlertDialog.Builder b = new AlertDialog.Builder(a).setTitle("Value search").setView(box)
            .setPositiveButton(searched ? "Search again" : "Search", (d, w) -> scan(in.getText().toString(), !searched));
        if (searched) {
            b.setNeutralButton("Start over", (d, w) -> scan(in.getText().toString(), true));
            b.setNegativeButton("Results", (d, w) -> results());
        } else b.setNegativeButton("Close", null);
        b.show();
    }

    void scan(String text, boolean first) {
        String n = number(text);
        if (n == null) { Toast.makeText(a, "Type a number", Toast.LENGTH_SHORT).show(); showSearch(searched ? "Type the number the game shows now." : "Type a number you can see in the game."); return; }
        Toast.makeText(a, first ? "Searching… (a big game can take a few seconds)" : "Narrowing down…", Toast.LENGTH_SHORT).show();
        call(first ? "__pvs.first(" + n + ")" : "__pvs.next(" + n + ")", res -> {
            JSONObject c = parse(res);
            searched = c != null && c.optInt("total") > 0;
            if (searched && c.optInt("total") <= 8) results();
            else showSearch(status(c));
        });
    }

    void results() {
        call("__pvs.list()", res -> {
            JSONArray r;
            try { r = new JSONArray(res); } catch (Exception e) { r = new JSONArray(); }
            final JSONArray list = r;
            ArrayList<String> rows = new ArrayList<>();
            if (list.length() > 1 && list.length() <= 20) rows.add("Set all of these to…");
            for (int i = 0; i < list.length(); i++) {
                JSONObject x = list.optJSONObject(i);
                rows.add((x.optBoolean("frozen") ? "🔒 " : "") + x.optString("label") + "  =  " + x.opt("value"));
            }
            if (rows.isEmpty()) { showSearch("No results yet. Type a number you can see in the game."); return; }
            final int head = list.length() > 1 && list.length() <= 20 ? 1 : 0;
            new AlertDialog.Builder(a).setTitle(list.length() >= 60 ? "First 60 results" : "Results")
                .setItems(rows.toArray(new String[0]), (d, w) -> {
                    if (w < head) ask("Set all to", "", v -> call("__pvs.setAll(" + v + ")", x -> { Toast.makeText(a, "Done", Toast.LENGTH_SHORT).show(); results(); }));
                    else act(list.optJSONObject(w - head));
                })
                .setNeutralButton("Search", (d, w) -> showSearch("Type the number the game shows now to narrow it down."))
                .setNegativeButton("Close", null).show();
        });
    }

    interface Num { void got(String v); }

    void ask(String title, String current, Num cb) {
        EditText in = new EditText(a);
        in.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
        in.setText(current);
        in.setSelectAllOnFocus(true);
        int p = (int) (16 * a.getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(a);
        box.setPadding(p, p / 2, p, 0);
        box.addView(in, new LinearLayout.LayoutParams(-1, -2));
        new AlertDialog.Builder(a).setTitle(title).setView(box)
            .setPositiveButton("OK", (d, w) -> { String n = number(in.getText().toString()); if (n != null) cb.got(n); })
            .setNegativeButton("Cancel", null).show();
    }

    void act(JSONObject x) {
        if (x == null) return;
        String id = x.optString("id"), kind = x.optString("kind");
        boolean frozen = x.optBoolean("frozen");
        boolean keepable = kind.equals("js") || kind.equals("ls");
        String cur = String.valueOf(x.opt("value"));
        String[] items = {"Set to…", frozen ? "Unfreeze" : "Freeze at…"};
        new AlertDialog.Builder(a).setTitle(x.optString("label")).setMessage("Now: " + cur
                + (kind.equals("ls") ? "\n\nThis is in the game's save data. Games usually read it when they start, so the change shows after Restart game." : "")
                + (kind.equals("wasm") ? "\n\nGame memory: a freeze here lasts until you close the game." : "")
                + (keepable ? "\n\nA freeze here is kept: it's re-applied every time you open the game." : ""))
            .setItems(items, (d, w) -> {
                if (w == 0) ask("Set to", cur, v -> call("__pvs.set('" + id + "'," + v + ")", r -> results()));
                else if (frozen) {
                    call("__pvs.unfreeze('" + id + "')", r -> results());
                    if (keepable) cheats.removeFreeze(kind, x.optString("key"), x.optJSONArray("path"));
                } else ask("Freeze at", cur, v -> call("__pvs.freeze('" + id + "'," + v + ")", r -> {
                    if (keepable) cheats.addFreeze(kind, x.optString("key"), x.optJSONArray("path"), v, x.opt("value") instanceof String);
                    results();
                }));
            }).setNegativeButton("Back", (d, w) -> results()).show();
    }
}
