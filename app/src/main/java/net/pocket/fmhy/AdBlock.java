package net.pocket.fmhy;

import android.net.Uri;
import android.webkit.WebResourceResponse;
import java.io.ByteArrayInputStream;
import java.util.*;

/**
 * Keeps ads out of game pages. Ad networks are refused, and the ad scripts that games call (Poki, CrazyGames,
 * GameDistribution, GameMonetize, Google's game ads) are swapped for stand-ins that report "ad finished"
 * straight away, so the game carries on instead of waiting for a video that never comes.
 */
final class AdBlock {
    private static final String[] HOSTS = {
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "imasdk.googleapis.com", "adservice.google.com", "2mdn.net",
        "google-analytics.com", "googletagmanager.com", "googletagservices.com", "adnxs.com", "rubiconproject.com", "pubmatic.com", "openx.net",
        "criteo.com", "criteo.net", "taboola.com", "outbrain.com", "amazon-adsystem.com", "adsafeprotected.com", "moatads.com", "casalemedia.com",
        "indexww.com", "sovrn.com", "lijit.com", "33across.com", "teads.tv", "adform.net", "smartadserver.com", "advertising.com", "adsrvr.org",
        "bidswitch.net", "contextweb.com", "yieldmo.com", "media.net", "adcolony.com", "applovin.com", "unityads.unity3d.com", "vungle.com",
        "chartboost.com", "ironsrc.com", "supersonicads.com", "adinplay.com", "venatus.media", "a-ads.com", "popads.net", "popcash.net",
        "exoclick.com", "juicyads.com", "trafficjunky.net", "adsterra.com", "highperformanceformat.com", "profitablecpmrate.com", "an.yandex.ru",
        "yandexadexchange.net", "adsco.re", "quantserve.com", "scorecardresearch.com", "hotjar.com", "mathtag.com", "everesttech.net", "tapad.com",
        "bluekai.com", "demdex.net", "agkn.com", "rlcdn.com", "krxd.net", "adition.com", "playwire.com", "adx.ws", "inmobi.com", "mopub.com",
        "smaato.net", "tremorhub.com", "springserve.com", "spotxchange.com", "stickyadstv.com", "freewheel.tv", "innovid.com", "connatix.com",
        "primis.tech", "minute.ly", "gumgum.com", "triplelift.com", "sharethrough.com", "undertone.com", "adskeeper.com", "mgid.com", "revcontent.com",
        "zemanta.com", "onetag-sys.com", "ad-score.com", "adnium.com", "admixer.net", "richaudience.com", "improvedigital.com", "e-planning.net",
        "gamemonetize.com/ads", "ads.pubmatic.com", "pagead2.googlesyndication.com"
    };

    private static final HashSet<String> SET = new HashSet<>(Arrays.asList(HOSTS));

    /**
     * Pages that are only ever meant to live inside an ad's hidden frame (ad clicks, Google's ad and anti-bot
     * helpers). If one of them tries to replace the whole page, that's an ad taking over, never something to show.
     */
    static boolean adOnlyPage(android.net.Uri u) {
        String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
        String path = u.getPath() == null ? "" : u.getPath().toLowerCase(Locale.ROOT);
        if (blockedHost(host)) return true;
        if (host.endsWith("googlesyndication.com") || host.endsWith("doubleclick.net") || host.endsWith("adtrafficquality.google")
            || host.endsWith("googleadservices.com") || host.equals("imasdk.googleapis.com")) return true;
        // Analytics and ad-matching frames (Yandex Metrika, cookie-sync and pixel pages of any ad company).
        if (host.startsWith("mc.yandex.") || host.endsWith("webvisor.org") || host.endsWith("safeframe.googlesyndication.com")) return true;
        String hp = host + path;
        if (hp.matches(".*(cookie[-_]?sync|usersync|user[-_]sync|/sync[-_]?iframe|/cksync|/getuid|/pixel(\\?|/|\\.gif|$)|/match\\.html|/cs(\\?|$)|/usync|/dsp_match|/pug(\\?|$)|/setuid|/ecm3|/iu3).*")
            || host.matches("^(cs|cm|sync|csync|ssum|dsum|match|pixel|usersync|ups|ib|ssbsync)[-.].*")) return true;
        if ((host.endsWith("google.com") || host.matches(".*google\\.[a-z.]+$"))
            && (path.startsWith("/recaptcha/api2/aframe") || path.startsWith("/recaptcha/api2/bframe") || path.startsWith("/pagead/")
                || path.startsWith("/ads/") || path.startsWith("/rmkt/") || path.startsWith("/ccm/") || path.startsWith("/aclk"))) return true;
        return false;
    }

    static boolean blockedHost(String host) {
        if (host == null) return false;
        host = host.toLowerCase(Locale.ROOT);
        while (true) {
            if (SET.contains(host)) return true;
            int d = host.indexOf('.');
            if (d < 0 || host.indexOf('.', d + 1) < 0) return false;
            host = host.substring(d + 1);
        }
    }

    private static final String N = "var n=function(){},P=function(v){return Promise.resolve(v)};";

    static final String POKI = "(function(){" + N
        + "window.PokiSDK={init:function(){return P()},initWithVideoHB:function(){return P()},gameLoadingStart:n,gameLoadingFinished:n,gameLoadingProgress:n,gameInteractive:n,"
        + "roundStart:n,roundEnd:n,customEvent:n,gameplayStart:n,gameplayStop:n,commercialBreak:function(cb){try{cb&&cb()}catch(e){}return P()},"
        + "rewardedBreak:function(cb){try{cb&&cb()}catch(e){}return P(true)},displayAd:n,destroyAd:n,captureError:n,happyTime:n,muteAd:n,setDebug:n,"
        + "setDebugTouchOverlayController:n,enableEventTracking:n,setPlayerAge:n,logError:n,measure:n,sendHighscore:n,isAdBlocked:function(){return false},"
        + "getUserId:function(){return P('')},shareableURL:function(){return P('')},getURLParam:function(k){try{return new URLSearchParams(location.search).get(k)||''}catch(e){return ''}}};"
        + "try{window.PokiSDK=new Proxy(window.PokiSDK,{get:function(t,k){if(k in t)return t[k];if(typeof k==='symbol'||k==='then'||k==='toJSON'||k==='nodeType')return undefined;return function(){return P()}}})}catch(e){}})();";

    static final String CRAZY = "(function(){" + N
        + "var ad={requestAd:function(t,cb){cb=cb||{};try{cb.adStarted&&cb.adStarted()}catch(e){}try{cb.adFinished&&cb.adFinished()}catch(e){}},hasAdblock:function(){return P(false)},"
        + "prefetchAd:n,requestResponsiveBanner:n};"
        + "var game={gameplayStart:n,gameplayStop:n,loadingStart:n,loadingStop:n,happytime:n,sdkGameLoadingStart:n,sdkGameLoadingStop:n,inviteLink:function(){return ''},showInviteButton:function(){return ''},hideInviteButton:n,"
        + "getInviteParam:function(){return null},link:function(){return ''}};"
        + "var banner={requestBanner:function(){return P()},requestResponsiveBanner:function(){return P()},clearBanner:n,clearAllBanners:n};"
        + "var user={isUserAccountAvailable:true,getUserToken:function(){return P(null)},getUser:function(){return P(null)},showAuthPrompt:function(){return P(null)},showAccountLinkPrompt:function(){return P(null)},"
        + "addAuthListener:n,removeAuthListener:n,addScore:n,addScoreEncrypted:n,submitScore:n,systemInfo:{countryCode:'GB',locale:'en-GB',device:{type:'desktop'},browser:{name:'Chrome',version:'124'},os:{name:'Linux'}}};"
        + "var data={getItem:function(k){try{return localStorage.getItem(k)}catch(e){return null}},setItem:function(k,v){try{localStorage.setItem(k,v)}catch(e){}},removeItem:function(k){try{localStorage.removeItem(k)}catch(e){}},clear:n,syncUnityGameData:n};"
        + "window.CrazyGames=window.CrazyGames||{};window.CrazyGames.SDK={init:function(){return P()},environment:'crazygames',isQaTool:false,ad:ad,game:game,banner:banner,user:user,data:data,"
        + "addInitCallback:function(cb){try{cb&&cb()}catch(e){}}};})();";

    /** CrazyGames SDK v3 for games played offline: no ads (ad calls finish at once), saves kept on the phone, anything unknown is a harmless no-op. */
    static final String CRAZY_OFFLINE = "(function(){var P=function(v){return Promise.resolve(v)},n=function(){};"
        + "function deep(o){return new Proxy(o,{get:function(t,k){if(k in t){var v=t[k];return (v&&typeof v==='object'&&!Array.isArray(v)&&!(v instanceof Promise))?deep(v):v}"
        + "if(typeof k==='symbol'||k==='then'||k==='toJSON'||k==='nodeType'||k==='$$typeof'||k==='asymmetricMatch')return undefined;return function(){return P()}}})}"
        + "var settings={disableChat:false,muteAudio:false};"
        + "var ad={isAdPlaying:false,requestAd:function(t,cb){cb=cb||{};try{cb.adStarted&&cb.adStarted()}catch(e){}try{cb.adFinished&&cb.adFinished()}catch(e){}return P()},"
        + "hasAdblock:function(){return P(false)},prefetchAd:n,addAdblockPopupListener:n,removeAdblockPopupListener:n};"
        + "var game={settings:settings,isInstantMultiplayer:false,inviteParams:null,gameplayStart:n,gameplayStop:n,loadingStart:n,loadingStop:n,happytime:n,"
        + "sdkGameLoadingStart:n,sdkGameLoadingStop:n,addSettingsChangeListener:n,removeSettingsChangeListener:n,inviteLink:function(){return ''},"
        + "showInviteButton:function(){return ''},hideInviteButton:n,getInviteParam:function(){return null},addJoinRoomListener:n,removeJoinRoomListener:n};"
        + "var banner={requestBanner:function(){return P()},requestResponsiveBanner:function(){return P()},prefetchBanner:function(){return P()},"
        + "prefetchResponsiveBanner:function(){return P()},renderPrefetchedBanner:function(){return P()},clearBanner:n,clearAllBanners:n};"
        + "var user={isUserAccountAvailable:true,systemInfo:{countryCode:'GB',locale:'en-GB',device:{type:'mobile'},browser:{name:'Chrome',version:'124'},os:{name:'Android'},applicationType:'web'},"
        + "getUserToken:function(){return P(null)},getUser:function(){return P(null)},showAuthPrompt:function(){return P(null)},showAccountLinkPrompt:function(){return P({response:'no'})},"
        + "getXsollaUserToken:function(){return P(null)},addAuthListener:n,removeAuthListener:n,addScore:n,addScoreEncrypted:n,submitScore:n};"
        + "var L='pocket_cg_';var data={getItem:function(k){try{return localStorage.getItem(L+k)}catch(e){return null}},setItem:function(k,v){try{localStorage.setItem(L+k,String(v))}catch(e){}},"
        + "removeItem:function(k){try{localStorage.removeItem(L+k)}catch(e){}},clear:function(){try{Object.keys(localStorage).forEach(function(k){if(k.indexOf(L)==0)localStorage.removeItem(k)})}catch(e){}},syncUnityGameData:n};"
        + "var sdk={init:function(){return P()},environment:'crazygames',isQaTool:false,ad:ad,game:game,banner:banner,user:user,data:data,analytics:{trackOrder:n},"
        + "addInitCallback:function(cb){try{cb&&cb({})}catch(e){}}};"
        + "window.CrazyGames=window.CrazyGames||{};window.CrazyGames.SDK=deep(sdk);})();";

    /**
     * GameMonetize's ad SDK (old and new addresses): the game calls sdk.showBanner() for an ad and waits for
     * SDK_GAME_START; the stand-in skips the ad and sends it at once. Its preloader and stats script do nothing.
     */
    static WebResourceResponse gameMonetize(String host, String url) {
        if (!(host.equals("api.gamemonetize.com") || host.equals("html5.api.gamemonetize.com") || host.equals("gamemonetize.com"))) return null;
        if (url.contains("sdk_preload") || url.contains("/ga.js")) return js("");
        if (url.contains("sdk")) return js(GAMEMONETIZE);
        return null;
    }

    /** For offline play: the CrazyGames SDK is always answered with the offline version, and GameMonetize ads are skipped. */
    static WebResourceResponse offline(Uri u) {
        String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
        String url = u.toString().toLowerCase(Locale.ROOT);
        WebResourceResponse gm = gameMonetize(host, url);
        if (gm != null) return gm;
        if ((host.equals("sdk.crazygames.com") && url.contains(".js")) || url.contains("crazygames-sdk")) return js(CRAZY_OFFLINE);
        return null;
    }

    static final String GD = "(function(){" + N
        + "window.gdsdk={showAd:function(){return P()},preloadAd:function(){return P()},cancelAd:n,openConsole:n,addEventListener:n};window.gdApi=window.gdsdk;"
        + "setTimeout(function(){try{var o=window.GD_OPTIONS;if(o&&o.onEvent){o.onEvent({name:'SDK_READY'});o.onEvent({name:'SDK_GAME_START'})}}catch(e){}},50);})();";

    static final String GAMEMONETIZE = "(function(){" + N
        + "function ev(x){try{var o=window.SDK_OPTIONS;o&&o.onEvent&&o.onEvent({name:x})}catch(e){}}"
        + "window.sdk={showBanner:function(){ev('SDK_GAME_PAUSE');setTimeout(function(){ev('SDK_GAME_START')},30)},customLog:n,getSDKVersion:function(){return '1'}};"
        + "setTimeout(function(){ev('SDK_READY');ev('SDK_GAME_START')},50);})();";

    static final String H5ADS = "(function(){"
        + "function h(o){if(!o)return;try{if(o.type==='reward'){try{o.beforeReward&&o.beforeReward(function(){})}catch(e){}try{o.adViewed&&o.adViewed()}catch(e){}}"
        + "else{try{o.beforeBreak&&o.beforeBreak()}catch(e){}}try{o.afterBreak&&o.afterBreak()}catch(e){}"
        + "try{o.adBreakDone&&o.adBreakDone({breakType:o.type,breakName:o.name,breakFormat:'interstitial',breakStatus:'frequencyCapped'})}catch(e){}}catch(e){}}"
        + "var q=window.adsbygoogle;var s={loaded:true,push:h};window.adsbygoogle=s;"
        + "if(q&&q.length)for(var i=0;i<q.length;i++)h(q[i]);})();";

    private static WebResourceResponse js(String code) {
        HashMap<String, String> h = new HashMap<>();
        h.put("Access-Control-Allow-Origin", "*");
        h.put("Cross-Origin-Resource-Policy", "cross-origin");
        h.put("Cache-Control", "no-cache");
        try { return new WebResourceResponse("application/javascript", "utf-8", 200, "OK", h, new ByteArrayInputStream(code.getBytes("UTF-8"))); }
        catch (Exception e) { return null; }
    }

    private static WebResourceResponse refuse() {
        HashMap<String, String> h = new HashMap<>();
        h.put("Access-Control-Allow-Origin", "*");
        return new WebResourceResponse("text/plain", "utf-8", 404, "Blocked", h, new ByteArrayInputStream(new byte[0]));
    }

    /** Returns a replacement response for ad scripts and ad networks, or null to let the request through. */
    static WebResourceResponse intercept(Uri u) {
        String url = u.toString().toLowerCase(Locale.ROOT);
        String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
        if (url.contains("poki-sdk") || host.equals("game-cdn.poki.com") && url.contains("/scripts/")) return js(POKI);
        // CrazyGames: the real SDK is kept (games need its settings, saves and user calls); its ads fail because the ad networks below are blocked.
        if (host.equals("html5.api.gamedistribution.com") && url.contains(".js")) return js(GD);
        WebResourceResponse gm = gameMonetize(host, url);
        if (gm != null) return gm;
        if (url.contains("adsbygoogle.js")) return js(H5ADS);
        if (blockedHost(host)) return refuse();
        return null;
    }
}
