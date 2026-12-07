// Service worker: la pagina funziona offline dopo la prima apertura (GitHub Pages).
// Rete prima (per avere subito le versioni nuove), cache se offline. Cambia VERSION a ogni rilascio.
const VERSION = 'moneysplit-web-1';
const FILES = ['./', 'index.html', 'style.css', 'icon.svg', 'js/main.js', 'js/invite.js', 'js/crypto.js', 'js/balances.js', 'js/model.js'];

self.addEventListener('install', (event) => {
  event.waitUntil(caches.open(VERSION).then((c) => c.addAll(FILES)).then(() => self.skipWaiting()));
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches.keys()
      .then((keys) => Promise.all(keys.filter((k) => k !== VERSION).map((k) => caches.delete(k))))
      .then(() => self.clients.claim()),
  );
});

self.addEventListener('fetch', (event) => {
  const req = event.request;
  if (req.method !== 'GET' || new URL(req.url).origin !== location.origin) return;
  event.respondWith(
    fetch(req)
      .then((res) => {
        if (res.ok) {
          const copy = res.clone();
          caches.open(VERSION).then((c) => c.put(req, copy));
        }
        return res;
      })
      .catch(() => caches.match(req, { ignoreSearch: true }).then((hit) => hit || caches.match('index.html'))),
  );
});
