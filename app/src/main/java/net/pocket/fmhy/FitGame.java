package net.pocket.fmhy;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.webkit.WebView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * "Fit game": finds the game on the page (largest canvas, frame, Flash player or video), blacks out the rest and
 * scales the game to fill what is on screen while keeping its shape. Remembered per site, with a manual zoom.
 */
final class FitGame {
    static final String JS = "(function(){if(window.__pfit)return;"
        + "var S=[],tgt=null,K=1;"
        + "function save(e){S.push([e,e.getAttribute('style')])}"
        + "function restore(){for(var i=S.length-1;i>=0;i--){var e=S[i][0],s=S[i][1];if(s===null)e.removeAttribute('style');else e.setAttribute('style',s)}S=[];var b=document.getElementById('__pfitbg');if(b)b.remove();tgt=null}"
        + "function find(){var q=document.querySelectorAll('canvas,iframe,embed,object,video,ruffle-player,ruffle-embed,ruffle-object');var best=null,ba=0;"
        + "for(var i=0;i<q.length;i++){var e=q[i],r=e.getBoundingClientRect();if(r.width<160||r.height<120)continue;"
        + "if(e.tagName=='IFRAME'&&/doubleclick|googlesyndication|adservice|\\/ads?\\//i.test(e.src||''))continue;"
        + "var cs=getComputedStyle(e);if(cs.visibility=='hidden'||cs.display=='none')continue;var a=r.width*r.height;if(a>ba){ba=a;best=e}}return best}"
        + "function place(){if(!tgt)return;var vv=window.visualViewport||{width:innerWidth,height:innerHeight,offsetLeft:0,offsetTop:0};"
        + "var W=tgt.__w,H=tgt.__h,s=Math.min(vv.width/W,vv.height/H)*K,st=tgt.style;"
        + "function p(k,v){st.setProperty(k,v,'important')}"
        + "p('position','fixed');p('left',(vv.offsetLeft+vv.width/2)+'px');p('top',(vv.offsetTop+vv.height/2)+'px');p('right','auto');p('bottom','auto');"
        + "p('width',W+'px');p('height',H+'px');p('max-width','none');p('max-height','none');p('min-width','0');p('min-height','0');p('margin','0');"
        + "p('transform','translate(-50%,-50%) scale('+s+')');p('transform-origin','50% 50%');p('z-index','2147483647');p('visibility','visible');p('display','block')}"
        + "window.__pfit=function(on,k){K=k||1;if(!on){restore();return 'off'}if(tgt&&document.contains(tgt)){place();return 'ok'}restore();"
        + "var e=find();if(!e)return 'none';var r=e.getBoundingClientRect();tgt=e;save(e);e.__w=Math.max(1,Math.round(r.width));e.__h=Math.max(1,Math.round(r.height));"
        + "for(var p=e.parentElement;p&&p!==document.documentElement;p=p.parentElement){save(p);var ps=p.style;"
        + "ps.setProperty('transform','none','important');ps.setProperty('filter','none','important');ps.setProperty('perspective','none','important');"
        + "ps.setProperty('contain','none','important');ps.setProperty('will-change','auto','important');ps.setProperty('overflow','visible','important');"
        + "if(getComputedStyle(p).position!='static')ps.setProperty('z-index','2147483647','important')}"
        + "save(document.documentElement);save(document.body);document.documentElement.style.setProperty('overflow','hidden','important');document.body.style.setProperty('overflow','hidden','important');"
        + "var bg=document.createElement('div');bg.id='__pfitbg';bg.setAttribute('style','position:fixed!important;left:-100vw;top:-100vh;width:400vw;height:400vh;background:#000;z-index:2147483646');document.body.appendChild(bg);"
        + "place();if(!window.__pfitL){window.__pfitL=1;if(window.visualViewport){visualViewport.addEventListener('resize',place);visualViewport.addEventListener('scroll',place)}window.addEventListener('resize',place)}"
        + "return 'ok'}})();";

    final Activity act;
    final WebView web;
    final SharedPreferences prefs;
    final Handler ui = new Handler(Looper.getMainLooper());
    final TextView fit, minus, plus;
    final String fixedKey;
    boolean on;
    float k = 1f;
    int seq;

    /** fixedKey: remember per game (player) instead of per site (browser) when not null. */
    FitGame(Activity act, WebView web, Controls c, String fixedKey) {
        this.act = act;
        this.web = web;
        this.fixedKey = fixedKey;
        prefs = act.getSharedPreferences("pocket", 0);
        fit = c.addPill("Fit game", v -> toggle());
        minus = c.addPill("−", v -> zoom(1 / 1.15f));
        plus = c.addPill("+", v -> zoom(1.15f));
        style();
    }

    String key() {
        if (fixedKey != null) return fixedKey;
        String u = web.getUrl();
        String h = u == null ? null : Uri.parse(u).getHost();
        return h == null ? "" : h.replaceFirst("^www\\.", "");
    }

    void style() {
        GradientDrawable g = new GradientDrawable();
        g.setColor(on ? 0xCC35E8DA : 0x66000000);
        g.setCornerRadius(act.getResources().getDisplayMetrics().density * 20);
        fit.setBackground(g);
        fit.setTextColor(on ? 0xFF06121A : 0xFFFFFFFF);
        minus.setVisibility(on ? View.VISIBLE : View.GONE);
        plus.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    void toggle() {
        on = !on;
        save();
        style();
        apply(true);
    }

    void zoom(float f) {
        k = Math.max(0.3f, Math.min(4f, k * f));
        save();
        apply(false);
    }

    void save() {
        String key = key();
        if (key.isEmpty()) return;
        prefs.edit().putBoolean("fit_" + key, on).putFloat("fitk_" + key, k).apply();
    }

    void apply(boolean report) {
        web.evaluateJavascript(JS + "window.__pfit(" + on + "," + k + ")", r -> {
            if (report && on && r != null && r.contains("none"))
                Toast.makeText(act, "Couldn't find the game on this page yet. Start the game, then tap Fit game again.", Toast.LENGTH_LONG).show();
        });
    }

    /** Call when a page finishes loading: re-applies the remembered setting a few times, since games appear late. */
    void pageFinished() {
        String key = key();
        on = !key.isEmpty() && prefs.getBoolean("fit_" + key, false);
        k = prefs.getFloat("fitk_" + key, 1f);
        style();
        if (!on) return;
        final int s = ++seq;
        for (int d : new int[]{800, 2500, 5000, 9000, 15000}) ui.postDelayed(() -> { if (s == seq && on) apply(false); }, d);
    }

    void stop() { seq++; ui.removeCallbacksAndMessages(null); }
}
