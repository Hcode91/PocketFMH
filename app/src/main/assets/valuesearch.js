/* Value search for saved web games (like a memory scanner). Runs inside the game page.
 * Sources: the page's JavaScript objects reachable from window, localStorage (plain and JSON values),
 * and the memory of WebAssembly games (Unity/Emscripten: HEAP32 ints and HEAPF32 floats).
 * Every call returns a JSON string. */
(function () {
  if (window.__pvs) return;
  var SKIP = {window:1, self:1, top:1, parent:1, frames:1, opener:1, document:1, navigator:1, clientInformation:1, location:1,
    history:1, screen:1, performance:1, localStorage:1, sessionStorage:1, indexedDB:1, crypto:1, caches:1, visualViewport:1,
    customElements:1, speechSynthesis:1, external:1, chrome:1, styleMedia:1, __pvs:1, origin:1, name:1, status:1};
  var MAX_NODES = 300000, MAX_DEPTH = 8, MAX_HEAP = 8000000;
  var js = [], ls = [], hi = null, hf = null, nHi = 0, nHf = 0, mod = null, frozen = {}, timer = null, tooMany = false;

  function isNative(f) { try { return /\[native code\]\s*\}$/.test(Function.prototype.toString.call(f)); } catch (e) { return true; } }
  function matches(v, t) { return (typeof v === 'number' && v === t) || (typeof v === 'string' && v !== '' && v === String(t)); }

  function walk(t) {
    var out = [], seen = new WeakSet(), queue = [], count = 0;
    // Hidden game code first: names the app published from inside sealed script wrappers (window.__pocketScopes).
    try {
      (window.__pocketScopes || []).forEach(function (sc, si) {
        Object.keys(sc).forEach(function (k) {
          var v; try { v = sc[k]; } catch (e) { return; }
          var p = ['__pocketScopes', String(si), k];
          if (matches(v, t)) out.push({o: sc, k: k, p: p});
          else if (v && (typeof v === 'object' || (typeof v === 'function' && !isNative(v)))) queue.push([v, p, 1]);
        });
      });
    } catch (e) { }
    Object.keys(window).forEach(function (k) {
      if (SKIP[k] || k === '__pocketScopes' || /^on/.test(k) || /^webkit/.test(k)) return;
      var v; try { v = window[k]; } catch (e) { return; }
      if (matches(v, t)) out.push({o: window, k: k, p: [k]});
      if (v && (typeof v === 'object' || (typeof v === 'function' && !isNative(v)))) queue.push([v, [k], 1]);
    });
    while (queue.length && count < MAX_NODES) {
      var it = queue.shift(), o = it[0], path = it[1], d = it[2];
      if (seen.has(o)) continue;
      seen.add(o); count++;
      try {
        if (typeof Node !== 'undefined' && o instanceof Node) continue;
        if (o === window || ArrayBuffer.isView(o) || o instanceof ArrayBuffer) continue;
        if (typeof WebGLRenderingContext !== 'undefined' && (o instanceof WebGLRenderingContext || (typeof WebGL2RenderingContext !== 'undefined' && o instanceof WebGL2RenderingContext))) continue;
      } catch (e) { continue; }
      var keys; try { keys = Object.keys(o); } catch (e) { continue; }
      if (keys.length > 20000) continue;
      for (var i = 0; i < keys.length; i++) {
        var k = keys[i], desc;
        try { desc = Object.getOwnPropertyDescriptor(o, k); } catch (e) { continue; }
        if (!desc || !('value' in desc)) continue;  // never run getters
        var v = desc.value;
        if (matches(v, t)) { if (desc.writable !== false) out.push({o: o, k: k, p: path.concat(k)}); }
        else if (v && d < MAX_DEPTH && (typeof v === 'object' || (typeof v === 'function' && !isNative(v)))) queue.push([v, path.concat(k), d + 1]);
      }
    }
    return out;
  }

  function lsScan(t) {
    var out = [];
    try {
      for (var i = 0; i < localStorage.length; i++) {
        var key = localStorage.key(i), raw = localStorage.getItem(key);
        if (raw === String(t)) { out.push({key: key, p: []}); continue; }
        if (!raw || raw.length > 2000000 || (raw.charAt(0) !== '{' && raw.charAt(0) !== '[')) continue;
        var j; try { j = JSON.parse(raw); } catch (e) { continue; }
        (function rec(o, path, depth) {
          if (depth > 12 || !o || typeof o !== 'object') return;
          for (var k in o) { var v = o[k]; if (matches(v, t)) out.push({key: key, p: path.concat(k)}); else if (v && typeof v === 'object') rec(v, path.concat(k), depth + 1); }
        })(j, [], 0);
      }
    } catch (e) { }
    return out;
  }
  function lsGet(c) {
    try {
      var raw = localStorage.getItem(c.key);
      if (!c.p.length) return raw;
      var o = JSON.parse(raw); for (var i = 0; i < c.p.length; i++) o = o[c.p[i]]; return o;
    } catch (e) { return undefined; }
  }
  function lsSet(c, v) {
    try {
      if (!c.p.length) { localStorage.setItem(c.key, String(v)); return; }
      var j = JSON.parse(localStorage.getItem(c.key)), o = j;
      for (var i = 0; i < c.p.length - 1; i++) o = o[c.p[i]];
      var last = c.p[c.p.length - 1];
      o[last] = typeof o[last] === 'string' ? String(v) : v;
      localStorage.setItem(c.key, JSON.stringify(j));
    } catch (e) { }
  }

  function findModule() {
    var tries = [];
    try { if (window.unityInstance) tries.push(window.unityInstance.Module || window.unityInstance); } catch (e) { }
    try { if (window.gameInstance) tries.push(window.gameInstance.Module || window.gameInstance); } catch (e) { }
    try { if (window.Module) tries.push(window.Module); } catch (e) { }
    try { Object.keys(window).forEach(function (k) { try { var v = window[k]; if (v && typeof v === 'object') { tries.push(v); if (v.Module) tries.push(v.Module); } } catch (e) { } }); } catch (e) { }
    for (var i = 0; i < tries.length; i++) { try { if (tries[i] && tries[i].HEAP32 && tries[i].HEAP32.length) return tries[i]; } catch (e) { } }
    return null;
  }
  function heapScan(t) {
    hi = null; hf = null; nHi = 0; nHf = 0;
    mod = findModule();
    if (!mod) return;
    var H = mod.HEAP32, F = mod.HEAPF32, ft = Math.fround(t), isInt = t === Math.floor(t) && t >= -2147483648 && t <= 2147483647;
    var a = new Int32Array(1 << 16), b = new Int32Array(1 << 16);
    for (var i = 0, n = H.length; i < n; i++) {
      if (isInt && H[i] === t) { if (nHi === a.length) { if (a.length >= MAX_HEAP) { tooMany = true; continue; } var x = new Int32Array(a.length * 2); x.set(a); a = x; } a[nHi++] = i; }
      else if (F[i] === ft && t !== 0) { if (nHf === b.length) { if (b.length >= MAX_HEAP) { tooMany = true; continue; } var y = new Int32Array(b.length * 2); y.set(b); b = y; } b[nHf++] = i; }
    }
    hi = a; hf = b;
  }
  function heapFilter(t) {
    if (!mod) return;
    var H = mod.HEAP32, F = mod.HEAPF32, ft = Math.fround(t), m = 0;
    for (var i = 0; i < nHi; i++) if (H[hi[i]] === t) hi[m++] = hi[i];
    nHi = m; m = 0;
    for (var j = 0; j < nHf; j++) if (F[hf[j]] === ft) hf[m++] = hf[j];
    nHf = m;
  }

  function counts() { return {js: js.length, ls: ls.length, wasm: nHi + nHf, heap: !!mod, tooMany: tooMany, total: js.length + ls.length + nHi + nHf}; }

  function all() {
    var r = [];
    js.forEach(function (c, i) { r.push({id: 'j' + i, kind: 'js', label: c.p[0] === '__pocketScopes' ? 'hidden code › ' + c.p.slice(2).join('.') : c.p.join('.'), path: c.p}); });
    ls.forEach(function (c, i) { r.push({id: 'l' + i, kind: 'ls', label: 'save: ' + c.key + (c.p.length ? ' › ' + c.p.join('.') : ''), key: c.key, path: c.p}); });
    for (var i = 0; i < nHi && r.length < 400; i++) r.push({id: 'i' + i, kind: 'wasm', label: 'memory 0x' + (hi[i] * 4).toString(16) + ' (whole number)'});
    for (var j = 0; j < nHf && r.length < 400; j++) r.push({id: 'f' + j, kind: 'wasm', label: 'memory 0x' + (hf[j] * 4).toString(16) + ' (decimal)'});
    return r;
  }
  function get(id) {
    var n = +id.substring(1), c = id.charAt(0);
    if (c === 'j') { var x = js[n]; return x ? x.o[x.k] : undefined; }
    if (c === 'l') return ls[n] ? lsGet(ls[n]) : undefined;
    if (c === 'i') return mod ? mod.HEAP32[hi[n]] : undefined;
    if (c === 'f') return mod ? mod.HEAPF32[hf[n]] : undefined;
  }
  function set(id, v) {
    var n = +id.substring(1), c = id.charAt(0);
    if (c === 'j') { var x = js[n]; if (x) x.o[x.k] = typeof x.o[x.k] === 'string' ? String(v) : v; }
    else if (c === 'l') { if (ls[n]) lsSet(ls[n], v); }
    else if (c === 'i') { if (mod) mod.HEAP32[hi[n]] = v; }
    else if (c === 'f') { if (mod) mod.HEAPF32[hf[n]] = v; }
  }
  function tick() { for (var id in frozen) { try { if (get(id) != frozen[id]) set(id, frozen[id]); } catch (e) { } } }

  window.__pvs = {
    first: function (t) { tooMany = false; frozen = {}; js = walk(t); ls = lsScan(t); try { heapScan(t); } catch (e) { mod = null; } return JSON.stringify(counts()); },
    next: function (t) {
      js = js.filter(function (c) { try { return matches(c.o[c.k], t); } catch (e) { return false; } });
      ls = ls.filter(function (c) { return matches(lsGet(c), t); });
      try { heapFilter(t); } catch (e) { }
      return JSON.stringify(counts());
    },
    counts: function () { return JSON.stringify(counts()); },
    list: function () {
      var r = all().slice(0, 60);
      r.forEach(function (x) { var v = get(x.id); x.value = v === undefined ? null : v; x.frozen = x.id in frozen; });
      return JSON.stringify(r);
    },
    set: function (id, v) { set(id, v); return JSON.stringify({value: get(id)}); },
    freeze: function (id, v) { frozen[id] = v; set(id, v); if (!timer) timer = setInterval(tick, 100); return '{}'; },
    unfreeze: function (id) { delete frozen[id]; return '{}'; },
    setAll: function (v) { all().forEach(function (x) { set(x.id, v); }); return JSON.stringify(counts()); }
  };
})();
