/* Runs in a comic reader page. Finds the address of every page image and hands the list to the app
   (PocketComic.result). Handles two layouts: all pages on one long page (lazy loaded or not), and one
   page per address with a page dropdown or a "next" link. */
(function () {
  var BR = window.PocketComic;
  if (!BR) return;
  var JUNK = /(logo|avatar|banner|icon|sprite|favicon|loading|spinner|placeholder|blank|emoji|button|\/ads?\/|advert)/i;
  function log(s) { try { console.log('[comic] ' + s); } catch (e) { } }
  function abs(u, base) { try { return new URL(u, base || location.href).href; } catch (e) { return ''; } }
  function done(pages, how) {
    log(how + ': ' + pages.length + ' pages');
    BR.result(JSON.stringify({ title: document.title || '', url: location.href, pages: pages, how: how }));
  }
  function progress(i, n) { try { BR.progress(i, n); } catch (e) { } }

  var ATTRS = ['data-src', 'data-original', 'data-lazy-src', 'data-lazy', 'data-url', 'data-full', 'data-echo', 'data-img', 'src'];
  function pick(img, base) {
    var a = [], v, i;
    if (img.complete && img.naturalWidth >= 200 && img.currentSrc) a.push(img.currentSrc);
    for (i = 0; i < ATTRS.length; i++) { v = img.getAttribute && img.getAttribute(ATTRS[i]); if (v) a.push(v); }
    var ss = img.getAttribute && (img.getAttribute('data-srcset') || img.getAttribute('srcset'));
    if (ss) {
      var best = '', bw = 0;
      ss.split(',').forEach(function (p) { var t = p.trim().split(/\s+/); var w = parseFloat(t[1]) || 1; if (t[0] && w >= bw) { bw = w; best = t[0]; } });
      if (best) a.push(best);
    }
    for (i = 0; i < a.length; i++) {
      v = String(a[i]).trim();
      if (/^data:image\//i.test(v)) { if (v.length > 3000) return v; continue; }
      var u = abs(v, base);
      if (/^https?:/i.test(u) && !JUNK.test(u) && !/\.svg(\?|#|$)/i.test(u)) return u;
    }
    return '';
  }
  function hostOf(u) { try { return new URL(u).host; } catch (e) { return ''; } }
  // Pages of one comic share a "shape": same host and same address layout, even when every page sits in its own
  // folder with a long unique id (blogger-style) or has a different page number in its name.
  function dirOf(u) {
    if (/^data:/i.test(u)) return '';
    var path;
    try { path = new URL(u).pathname; } catch (e) { path = u.split(/[?#]/)[0]; }
    return hostOf(u) + path.replace(/[A-Za-z0-9_\-]{20,}/g, 'X').replace(/\d+/g, '0');
  }

  // ---- the images already on this page
  var items = [];
  [].slice.call(document.images).forEach(function (im) {
    var u = pick(im, location.href);
    if (!u) return;
    var loaded = im.complete && im.naturalWidth > 0;
    if (loaded && (im.naturalWidth < 200 || im.naturalHeight < 200)) return;
    items.push({ el: im, u: u, area: loaded ? im.naturalWidth * im.naturalHeight : 90000 });
  });
  var groups = {};
  var notCover = items.filter(function (x) { return !/(cover|thumb|poster)/i.test(x.u); });
  (notCover.length ? notCover : items).forEach(function (x) { var d = dirOf(x.u); groups[d] = (groups[d] || 0) + x.area; });
  var mainDir = null, top = -1;
  Object.keys(groups).forEach(function (d) { if (groups[d] > top) { top = groups[d]; mainDir = d; } });
  var live = [], seen = {};
  items.forEach(function (x) { if (dirOf(x.u) === mainDir && !seen[x.u]) { seen[x.u] = 1; live.push(x.u); } });
  log('on this page: ' + live.length + ' images, ' + items.length + ' candidates in ' + Object.keys(groups).length + ' groups, main ' + mainDir);

  // ---- last resort: image addresses written anywhere in the page (hidden items, inline data)
  function sourceScan() {
    var ref = mainEl ? pick(mainEl, location.href) : (items[0] ? items[0].u : '');
    if (!ref) return [];
    var key = dirOf(ref), host = hostOf(ref), text = '';
    try { text = document.documentElement.outerHTML.replace(/\\\//g, '/').replace(/&amp;/g, '&'); } catch (e) { return []; }
    var m = text.match(/https?:\/\/[^\s"'<>\\)]+/g) || [], out = [], got = {};
    m.forEach(function (u) { if (!got[u] && hostOf(u) === host && dirOf(u) === key && !JUNK.test(u)) { got[u] = 1; out.push(u); } });
    return out;
  }

  // ---- a page's main image, found in HTML fetched from another address. Some sites put every page image in its
  // own folder, so the match is by host, id/class and folder together rather than folder alone.
  var PAGEISH = /(page|scan|comic|chapter|reader|manga|ppp|photo|image)/i;
  var mainEl = null;
  items.forEach(function (x) { if (!mainEl && dirOf(x.u) === mainDir) mainEl = x.el; });
  var mainHost = mainEl ? hostOf(pick(mainEl, location.href)) : '';
  var mainId = mainEl ? (mainEl.id || '') : '', mainCls = mainEl ? (mainEl.getAttribute('class') || '') : '';
  function mainOf(doc, base) {
    var imgs = [].slice.call(doc.querySelectorAll('img')), best = '', bs = -1;
    imgs.forEach(function (im) {
      var u = pick(im, base);
      if (!u) return;
      var s = 0, cls = im.getAttribute('class') || '';
      if (mainDir && dirOf(u) === mainDir) s += 6;
      if (mainHost && hostOf(u) === mainHost) s += 4;
      if (mainId && im.id === mainId) s += 3;
      if (mainCls && cls === mainCls) s += 3;
      if (PAGEISH.test((im.id || '') + ' ' + cls)) s += 1;
      if (/(cover|thumb|poster)/i.test(u)) s -= 3;
      if (s > bs) { bs = s; best = u; }
    });
    return bs >= 3 ? best : '';
  }
  function fetchDoc(u) {
    var ac = window.AbortController ? new AbortController() : null;
    var t = ac ? setTimeout(function () { ac.abort(); }, 25000) : 0;
    return fetch(u, { credentials: 'include', signal: ac ? ac.signal : undefined }).then(function (r) {
      if (t) clearTimeout(t);
      if (!r.ok) throw new Error('HTTP ' + r.status);
      return r.text();
    }).then(function (h) { return new DOMParser().parseFromString(h, 'text/html'); });
  }

  // ---- a page dropdown (1, 2, 3 … or addresses)
  function selectUrls() {
    var best = [], sels = document.querySelectorAll('select');
    for (var s = 0; s < sels.length; s++) {
      var opts = [].slice.call(sels[s].options), urls = [], ok = 0;
      for (var i = 0; i < opts.length; i++) {
        var v = (opts[i].value || '').trim(), t = (opts[i].textContent || '').trim(), u = '';
        if (/^https?:|^\//.test(v) || /\//.test(v)) u = abs(v);
        else if (!/^#\d+$/.test(location.hash) && /^\d+$/.test(v) && /\/\d+\/?$/.test(location.pathname)) u = abs(location.href.replace(/\/\d+(\/?)(?=[?#]|$)/, '/' + v + '$1'));
        else if (!/^#\d+$/.test(location.hash) && /^\d+$/.test(t) && /\/\d+\/?$/.test(location.pathname)) u = abs(location.href.replace(/\/\d+(\/?)(?=[?#]|$)/, '/' + t + '$1'));
        if (u && u.indexOf(location.origin) === 0) { urls.push(u); ok++; }
      }
      var uniq = urls.filter(function (x, k) { return urls.indexOf(x) === k; });
      if (uniq.length >= 3 && uniq.length >= opts.length * 0.8 && uniq.length > best.length) best = uniq;
    }
    return best;
  }

  // ---- fetch a list of page addresses, a few at a time, keeping their order
  function viaPages(urls, how) {
    var out = new Array(urls.length), next = 0, active = 0, finished = 0, failed = 0;
    function step() {
      while (active < 4 && next < urls.length) {
        (function (k) {
          active++;
          fetchDoc(urls[k]).then(function (d) { out[k] = mainOf(d, urls[k]); }).catch(function (e) { out[k] = ''; failed++; log('page ' + (k + 1) + ' failed: ' + e); })
            .then(function () { active--; finished++; progress(finished, urls.length); step(); });
        })(next++);
      }
      if (finished === urls.length) {
        var pages = [], got = {};
        out.forEach(function (u) { if (u && !got[u]) { got[u] = 1; pages.push(u); } });
        done(pages, how + (failed ? ' (' + failed + ' pages failed to load)' : ''));
      }
    }
    step();
  }

  // ---- follow "next" links one by one
  function nextUrl(doc, base) {
    var a = doc.querySelector('a[rel~="next"], link[rel~="next"]');
    if (a && a.getAttribute('href')) return abs(a.getAttribute('href'), base);
    var links = doc.querySelectorAll('a[href]');
    for (var i = 0; i < links.length; i++) {
      var l = links[i], t = ((l.textContent || '') + ' ' + (l.title || '') + ' ' + (l.className || '') + ' ' + (l.id || '')).toLowerCase();
      var h = l.getAttribute('href');
      if (!h || h.charAt(0) === '#' || /^javascript:/i.test(h)) continue;
      if (/\bnext\b|›|»|→/.test(t)) return abs(h, base);
    }
    return '';
  }
  function crawl() {
    var pages = [], got = {}, visited = {}, cur = location.href, doc = document, n = 0;
    var first = mainDir ? (live[0] || '') : '';
    if (first) { pages.push(first); got[first] = 1; }
    visited[cur] = 1;
    (function go() {
      var nx = nextUrl(doc, cur);
      if (!nx || visited[nx] || nx.indexOf(location.origin) !== 0 || n++ > 400) { return done(pages, 'following next links'); }
      visited[nx] = 1;
      fetchDoc(nx).then(function (d) {
        var u = mainOf(d, nx);
        if (!u || got[u]) return done(pages, 'following next links');
        got[u] = 1; pages.push(u); cur = nx; doc = d; progress(pages.length, 0);
        go();
      }).catch(function (e) { log('next link failed: ' + e); done(pages, 'following next links'); });
    })();
  }

  try {
    var sel = selectUrls();
    log('dropdown pages: ' + sel.length);
    if (live.length <= 1) {
      var scan = sourceScan();
      log('addresses found in page source: ' + scan.length);
      if (scan.length > live.length && scan.length >= 2) return done(scan, 'page source');
    }
    if (sel.length > live.length) viaPages(sel, 'page dropdown');
    else if (live.length >= 2) done(live, 'images on the page');
    else if (live.length === 1) crawl();
    else done([], 'no page images found');
  } catch (e) { log('error ' + e); BR.result(JSON.stringify({ title: document.title || '', url: location.href, pages: live, how: 'error ' + e })); }
})();
