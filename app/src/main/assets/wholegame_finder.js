(function(){window.__pocketList=null;var out={},info={engine:'',lists:false};
function add(u){try{if(typeof u==='string'&&u)out[new URL(u,location.href).href]=1}catch(e){}}
function done(){window.__pocketList=JSON.stringify({engine:info.engine,lists:info.lists,urls:Object.keys(out)})}
try{document.querySelectorAll('script[src],link[rel=stylesheet][href],link[rel=preload][href],link[rel=icon][href]').forEach(function(e){add(e.src||e.href)})}catch(e){}
var res='high',RES=[];try{performance.getEntriesByType('resource').some(function(e){var m=/\/res\/packed\/[^\/]+\/([a-z]+)\/[0-9a-f]{10}\.(png|json)/.exec(e.name);if(m){res=m[1];return true}})}catch(e){}
function scan(t,p){var d=0,q=null;for(var k=p;k<t.length;k++){var c=t[k];if(q){if(c==='\\'){k++;continue}if(c===q)q=null;continue}
if(c==='"'||c==="'"||c==='`'){q=c;continue}if(c==='('||c==='{'||c==='[')d++;else if(c===')'||c==='}'||c===']'){if(d===0)return k;d--}}return -1}
function hashes(v,n){if(typeof v==='string')return v.replace(/#/g,n);if(Array.isArray(v))return v.map(function(x){return hashes(x,n)});
if(v&&typeof v==='object'){var o={};for(var k in v)o[k]=(k==='data')?v[k]:hashes(v[k],n);return o}return v}
function bundles(o,base){for(var n in o){try{var b=hashes(o[n],n);
function ex(a){if(typeof a!=='string')return null;var c=a.charAt(0),r=a.substring(1);
if(c==='$')return base+'res/packed/sounds/'+r;if(c==='@'){RES.forEach(function(q){add(base+'res/packed/'+n+'/'+q+'/'+r)});return null}if(c==='~')return base+'res/packed/'+r;return /\.[a-z0-9]{2,5}$/i.test(a)?new URL(a,base).href:null}
function one(v){if(v&&typeof v==='object'){if(v.srcs){v.srcs.forEach(one);return}if(v.url)v=v.url}var u=ex(v);if(u)add(u)}
for(var k in (b.urls||{}))one(b.urls[k]);(b.plugins||[]).forEach(one);
['frames','jsons'].forEach(function(t){for(var k in (b[t]||{})){var v=b[t][k];if(v&&typeof v==='object'&&v.fromSource)one(v)}})}catch(e){}}}
function grab(txt,src){var key='BundleManifests.add(',i=0,base=new URL('.',src).href,found=0;
// Every image set the game can pick (it chooses one by screen size, so a phone turned sideways can need another).
var rk='resolutions={',rp=txt.indexOf(rk);if(rp>=0){var re=scan(txt,rp+rk.length);if(re>0){try{var R=(new Function('return {'+txt.substring(rp+rk.length,re)+'}'))();var ks=Object.keys(R);if(ks.length)RES=ks}catch(e){}}}
if(RES.indexOf(res)<0)RES.push(res);
while((i=txt.indexOf(key,i))>=0){var st=i+key.length,j=scan(txt,st);if(j<0)break;var arg=txt.substring(st,j);i=j;
if(arg.charAt(0)!=='{')continue;try{bundles((new Function('return ('+arg+')'))(),base);found++}catch(e){}}
if(found){info.lists=true;info.engine='CleverApps'}}
var srcs=[];try{[].slice.call(document.scripts).forEach(function(s){if(s.src&&srcs.indexOf(s.src)<0)srcs.push(s.src)})}catch(e){}
var left=srcs.length;if(!left)return done();
srcs.forEach(function(s){fetch(s).then(function(r){return r.text()}).then(function(t){if(t.indexOf('BundleManifests.add(')>=0)grab(t,s)}).catch(function(){}).then(function(){if(--left===0)done()})});
})()
