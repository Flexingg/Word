/* Word service worker. Generated at build time from src/lib/pwa/sw.template.js (see vite-plugin.mjs). Never in dev.
 *
 *  - App shell (built JS/CSS/wasm/icons/fonts/index.html): precached per build, served cache-first.
 *  - Navigations: network first (3 s), then the cached index.html, so the SPA opens offline.
 *  - /content/**: cache-first (URLs carry ?v=<content version>, older versions are pruned); meta.json is network first.
 *    Requests with ?offline=1 (the offline download) bypass it: IndexedDB holds those. search.db is excluded: the search worker keeps its own copy in OPFS.
 *  - Fonts (own /fonts and Google Fonts hosts): stale-while-revalidate.
 *  - Notifications (reminders shown by the page while Word is open): a tap focuses an open Word window and asks it to
 *    navigate (postMessage WORD_OPEN), or opens one. There is no push: nothing is received while Word is closed.
 *  - Never touched: /__/auth/** (sign-in handler), Firebase / Google APIs, audio hosts, anything non-GET.
 */
const VERSION = '__VERSION__';
const SHELL = 'word-shell-' + VERSION;
const CONTENT = 'word-content-v1';
const FONTS = 'word-fonts-v1';
const PRECACHE = __PRECACHE__;
const FONT_HOSTS = ['fonts.googleapis.com', 'fonts.gstatic.com'];
const NAV_TIMEOUT_MS = 3000;
// Servers may send `Vary: Origin`; precache fetches carry no Origin but module scripts do, so ignore Vary when matching.
const MATCH = { ignoreVary: true };

self.addEventListener('install', (event) => {
  // No skipWaiting here: the page offers "Update available, reload" and asks us to activate (message below).
  event.waitUntil(caches.open(SHELL).then((cache) => cache.addAll(PRECACHE.map((u) => new Request(u, { cache: 'reload' })))));
});

self.addEventListener('message', (event) => {
  if (event.data && event.data.type === 'SKIP_WAITING') self.skipWaiting();
});

self.addEventListener('notificationclick', (event) => {
  event.notification.close();
  const data = event.notification.data || {};
  const url = typeof data.url === 'string' && data.url.startsWith('/') ? data.url : '/';
  event.waitUntil(
    (async () => {
      const windows = await self.clients.matchAll({ type: 'window', includeUncontrolled: true });
      const open = windows.find((c) => new URL(c.url).origin === self.location.origin);
      if (open) {
        try {
          await open.focus();
          open.postMessage({ type: 'WORD_OPEN', url });
          return;
        } catch (err) {
          /* fall through to a new window */
        }
      }
      await self.clients.openWindow(url);
    })(),
  );
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    (async () => {
      for (const key of await caches.keys()) {
        if (key.startsWith('word-shell-') && key !== SHELL) await caches.delete(key);
      }
      await self.clients.claim();
    })(),
  );
});

let prunedFor = '';

async function putContent(cache, request, response) {
  await cache.put(request, response);
  const v = new URL(request.url).searchParams.get('v');
  if (v && v !== prunedFor) {
    prunedFor = v;
    for (const key of await cache.keys()) {
      const kv = new URL(key.url).searchParams.get('v');
      if (kv && kv !== v) await cache.delete(key);
    }
  }
}

const cacheable = (res) => res && res.status === 200 && (res.type === 'basic' || res.type === 'cors');

async function cacheFirst(request, cacheName) {
  const cache = await caches.open(cacheName);
  const hit = await cache.match(request, MATCH);
  if (hit) return hit;
  const res = await fetch(request);
  if (cacheable(res)) await (cacheName === CONTENT ? putContent(cache, request, res.clone()) : cache.put(request, res.clone()));
  return res;
}

async function networkFirst(request, cacheName, timeoutMs) {
  const cache = await caches.open(cacheName);
  const net = fetch(request).then(async (res) => {
    if (cacheable(res)) await cache.put(request, res.clone());
    return res;
  });
  try {
    if (!timeoutMs) return await net;
    return await Promise.race([net, new Promise((_, reject) => setTimeout(() => reject(new Error('timeout')), timeoutMs))]);
  } catch (err) {
    const hit = await cache.match(request, MATCH);
    if (hit) return hit;
    net.catch(() => undefined);
    throw err;
  }
}

async function staleWhileRevalidate(request, cacheName) {
  const cache = await caches.open(cacheName);
  const hit = await cache.match(request, MATCH);
  const refresh = fetch(request).then(async (res) => {
    if (cacheable(res)) await cache.put(request, res.clone());
    return res;
  });
  if (hit) {
    refresh.catch(() => undefined);
    return hit;
  }
  return refresh;
}

async function navigate(request) {
  try {
    const res = await Promise.race([fetch(request), new Promise((_, reject) => setTimeout(() => reject(new Error('timeout')), NAV_TIMEOUT_MS))]);
    if (res.ok) return res;
    throw new Error('bad status');
  } catch (err) {
    const shell = await caches.open(SHELL);
    return (await shell.match('/index.html', MATCH)) || (await shell.match('/', MATCH)) || Response.error();
  }
}

self.addEventListener('fetch', (event) => {
  const request = event.request;
  if (request.method !== 'GET') return;
  const url = new URL(request.url);

  if (url.origin !== self.location.origin) {
    if (FONT_HOSTS.includes(url.hostname)) event.respondWith(staleWhileRevalidate(request, FONTS));
    return; // Firebase, Google APIs, audio CDN: straight to the network
  }
  const path = url.pathname;
  if (path.startsWith('/__/') || path === '/sw.js') return; // auth handler, the worker itself

  if (path.startsWith('/content/')) {
    if (path === '/content/search.db') return;
    if (request.headers.has('range')) return;
    if (url.searchParams.has('offline')) return; // bulk "download the Bible": IndexedDB already stores it, skip the second copy
    event.respondWith(path === '/content/meta.json' ? networkFirst(request, CONTENT, 0) : cacheFirst(request, CONTENT));
    return;
  }
  if (request.mode === 'navigate') {
    event.respondWith(navigate(request));
    return;
  }
  if (path.startsWith('/fonts/')) {
    event.respondWith(
      caches.open(SHELL).then(async (shell) => (await shell.match(request, MATCH)) || staleWhileRevalidate(request, FONTS)),
    );
    return;
  }
  // Built assets and other shell files: precached, network as a fallback.
  event.respondWith(
    caches.open(SHELL).then(async (shell) => (await shell.match(request, MATCH)) || fetch(request)),
  );
});
