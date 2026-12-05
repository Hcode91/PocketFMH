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
    static final String JS = "(function(){if(window.__pfit)return;" + "var S=[],tgt=null,K=1;" + "function save(e){S.push([e,e.getAttribute('style')])}" + "function restore(){for(var i=S.length-1;i>=0;i--){var e=S[i][0],s=S[i][1];if(s===null)e.removeAttribute('style');else e.setAttribute('style',s)}S=[];tgt=null}" + "function ok(e){var r=e.getBoundingClientRect();if(r.width<160||r.height<120)return 0;" + "if(e.tagName=='IFRAME'&&/doubleclick|googlesyndication|adservice|\\/ads?\\//i.test(e.src||''))return 0;" + "for(var p=e;p&&p.nodeType==1;p=p.parentElement){var cs=getComputedStyle(p);if(cs.display=='none'||cs.visibility=='hidden'||parseFloat(cs.opacity)<0.05)return 0}" + "return r.width*r.height}" + "function list(){var q=document.querySelectorAll('canvas,iframe,embed,object,video,ruffle-player,ruffle-embed,ruffle-object');var a=[];" + "for(var i=0;i<q.length;i++){var s=ok(q[i]);if(s)a.push([s,q[i]])}a.sort(function(x,y){return y[0]-x[0]});" + "var out=[];for(var j=0;j<a.length;j++){var e=a[j][1],dup=false;for(var k=0;k<out.length;k++)if(out[k].contains(e)||e.contains(out[k]))dup=true;if(!dup)out.push(e)}return out}" + "function P(st,k,v){st.setProperty(k,v,'important')}" + "function place(){if(!tgt)return;var vv=window.visualViewport||{width:innerWidth,height:innerHeight,offsetLeft:0,offsetTop:0};" + "var W=tgt.__w,H=tgt.__h,s=Math.min(vv.width/W,vv.height/H)*K,st=tgt.style;" + "P(st,'position','fixed');P(st,'left',(vv.offsetLeft+vv.width/2)+'px');P(st,'top',(vv.offsetTop+vv.height/2)+'px');P(st,'right','auto');P(st,'bottom','auto');" + "P(st,'width',W+'px');P(st,'height',H+'px');P(st,'max-width','none');P(st,'max-height','none');P(st,'min-width','0');P(st,'min-height','0');P(st,'margin','0');" + "P(st,'transform','translate(-50%,-50%) scale('+s+')');P(st,'transform-origin','50% 50%');P(st,'z-index','2147483647');P(st,'visibility','visible');P(st,'display','block');P(st,'opacity','1')}" + "window.__pfit=function(on,k,n){K=k||1;n=n||0;window.__pfitOn=!!on;window.__pfitN=n;if(!on){restore();return 'off'}" + "if(tgt&&document.contains(tgt)&&tgt.__n===n){place();return 'ok'}restore();" + "var c=list();if(!c.length)return 'none';var e=c[n%c.length];var r=e.getBoundingClientRect();tgt=e;e.__n=n;" + "save(e);e.__w=Math.max(1,Math.round(r.width));e.__h=Math.max(1,Math.round(r.height));" + "var chain=[];for(var p=e.parentElement;p;p=p.parentElement)chain.push(p);" + "chain.forEach(function(p){save(p);var ps=p.style;" + "['transform','filter','backdrop-filter','perspective','clip-path','mask','-webkit-mask','box-shadow'].forEach(function(x){P(ps,x,'none')});" + "P(ps,'contain','none');P(ps,'will-change','auto');P(ps,'isolation','auto');P(ps,'mix-blend-mode','normal');P(ps,'opacity','1');" + "P(ps,'overflow','visible');P(ps,'visibility','visible');P(ps,'content-visibility','visible');P(ps,'background','transparent');P(ps,'border-color','transparent');" + "if(getComputedStyle(p).position!='static')P(ps,'z-index','2147483647')});" + "chain.concat([e]).forEach(function(p){var par=p.parentElement;if(!par)return;for(var c2=par.firstElementChild;c2;c2=c2.nextElementSibling){" + "if(c2===p||chain.indexOf(c2)>=0||/^(SCRIPT|STYLE|LINK|META|HEAD)$/.test(c2.tagName))continue;save(c2);P(c2.style,'visibility','hidden')}});" + "P(document.documentElement.style,'background','#000');P(document.documentElement.style,'overflow','hidden');P(document.body.style,'background','#000');P(document.body.style,'overflow','hidden');" + "place();if(!window.__pfitL){window.__pfitL=1;var rt=0;function refit(){if(!window.__pfitOn)return;restore();window.__pfit(true,K,window.__pfitN)}" + "function soon(){clearTimeout(rt);place();rt=setTimeout(refit,450)}" + "if(window.visualViewport){visualViewport.addEventListener('resize',soon);visualViewport.addEventListener('scroll',place)}window.addEventListener('resize',soon);window.addEventListener('orientationchange',soon);" + "setInterval(function(){if(!window.__pfitOn)return;if(!tgt||!document.contains(tgt)||getComputedStyle(tgt).position!=='fixed')refit()},1200)}" + "return 'ok:'+(n%c.length+1)+'/'+c.length}})();";

    final Activity act;
    final WebView web;
    final SharedPreferences prefs;
    final Handler ui = new Handler(Looper.getMainLooper());
    final TextView fit, minus, plus, next;
    int pick;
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
        next = c.addPill("Next", v -> { pick++; save(); apply(true); });
        style();
        web.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (!on || (r - l == or - ol && b - t == ob - ot)) return;
            final int sq = ++seq;
            for (int d : new int[]{350, 1000, 2200}) ui.postDelayed(() -> { if (sq == seq && on) refit(); }, d);
        });
    }

    /** Starts over: undo the fit and find the game again at the new screen size. */
    void refit() { web.evaluateJavascript(JS + "window.__pfit(false);window.__pfit(true," + k + "," + pick + ")", null); }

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
        next.setVisibility(on ? View.VISIBLE : View.GONE);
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
        prefs.edit().putBoolean("fit_" + key, on).putFloat("fitk_" + key, k).putInt("fitn_" + key, pick).apply();
    }

    void apply(boolean report) {
        web.evaluateJavascript(JS + "window.__pfit(" + on + "," + k + "," + pick + ")", r -> {
            if (report && on && r != null && r.contains("none"))
                Toast.makeText(act, "Couldn't find the game on this page yet. Start the game, then tap Fit game again.", Toast.LENGTH_LONG).show();
            else if (report && on && r != null && r.contains("ok:") && !r.contains("/1\""))
                Toast.makeText(act, "Showing item " + r.replaceAll(".*ok:([0-9]+/[0-9]+).*", "$1") + ". Wrong thing? Tap Next.", Toast.LENGTH_SHORT).show();
        });
    }

    /** Call when a page finishes loading: re-applies the remembered setting a few times, since games appear late. */
    void pageFinished() {
        String key = key();
        on = !key.isEmpty() && prefs.getBoolean("fit_" + key, false);
        k = prefs.getFloat("fitk_" + key, 1f);
        pick = prefs.getInt("fitn_" + key, 0);
        style();
        if (!on) return;
        final int s = ++seq;
        for (int d : new int[]{800, 2500, 5000, 9000, 15000}) ui.postDelayed(() -> { if (s == seq && on) apply(false); }, d);
    }

    void stop() { seq++; ui.removeCallbacksAndMessages(null); }
}
