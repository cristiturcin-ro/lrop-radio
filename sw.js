/* Service worker: caches only the app shell so the radio installs and opens fast.
   Audio streams and other origins are never cached. Bump VERSION to force an update. */
const VERSION = 'v4';
const CACHE = 'lrop-radio-' + VERSION;
const SHELL = ['./mobile.html','./index.html','./channels.js','./sdr.js','./help.js','./keepalive.js',
               './eibi.js','./websw.js','./band.js','./sw-list.js','./dash.js','./lib/opus-decoder.min.js','./lib/flac-decoder.min.js',
               './manifest.webmanifest','./icon-192.png','./icon-512.png'];

self.addEventListener('install', e => {
  e.waitUntil(caches.open(CACHE).then(c => c.addAll(SHELL)).then(() => self.skipWaiting()));
});
self.addEventListener('activate', e => {
  e.waitUntil(caches.keys()
    .then(keys => Promise.all(keys.filter(k => k.startsWith('lrop-radio-') && k !== CACHE).map(k => caches.delete(k))))
    .then(() => self.clients.claim()));
});
self.addEventListener('fetch', e => {
  const req = e.request;
  const url = new URL(req.url);
  if (req.method !== 'GET' || url.origin !== location.origin) return;   // streams, fonts, APIs: straight to network
  // network first (always fresh when online), cache as fallback when offline
  e.respondWith(fetch(req).then(res => {
    if (res.ok) { const copy = res.clone(); caches.open(CACHE).then(c => c.put(req, copy)); }
    return res;
  }).catch(() => caches.match(req, {ignoreSearch: true})));
});
