package net.pocket.fmhy;

import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import androidx.webkit.ServiceWorkerClientCompat;
import androidx.webkit.ServiceWorkerControllerCompat;
import androidx.webkit.WebViewFeature;

/**
 * Many web games register a service worker that keeps its own copy of the game's scripts. Files it answers
 * never reach shouldInterceptRequest, so the recorder can't save them and the saved-game player only works
 * while that hidden copy survives. This removes service workers on pages where that matters (recording and
 * playing saved games) and routes any service-worker network traffic through the same handler as the page.
 */
final class NoServiceWorker {
    /** Document-start script: unregister existing service workers and refuse new ones. */
    static final String JS = "(function(){try{var s=navigator.serviceWorker;if(!s)return;"
        + "try{s.getRegistrations().then(function(rs){rs.forEach(function(r){try{r.unregister()}catch(e){}})}).catch(function(){})}catch(e){}"
        + "var no=function(){return Promise.reject(new DOMException('Service workers are turned off for offline play','SecurityError'))};"
        + "try{Object.defineProperty(s,'register',{value:no,configurable:true})}catch(e){s.register=no}}catch(e){}})()";

    interface Handler { WebResourceResponse handle(WebResourceRequest r); }

    private static volatile Handler current;
    private static boolean installed;

    /** Sends service-worker network requests to h (the most recently opened screen wins). */
    static void route(Handler h) {
        current = h;
        if (installed) return;
        try {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE)
                || !WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_SHOULD_INTERCEPT_REQUEST)) return;
            ServiceWorkerControllerCompat.getInstance().setServiceWorkerClient(new ServiceWorkerClientCompat() {
                @Override public WebResourceResponse shouldInterceptRequest(WebResourceRequest r) {
                    Handler x = current;
                    return x == null ? null : x.handle(r);
                }
            });
            installed = true;
        } catch (Throwable ignored) { }
    }

    static void release(Handler h) { if (current == h) current = null; }
}
