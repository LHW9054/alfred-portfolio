// Alfred 서비스 워커: 화면 파일을 폰에 저장해 두어 맥이 꺼져 있어도 앱이 열리게 한다.
// - 화면(html/css/js): 네트워크 먼저, 실패하면 저장본
// - /api/ GET: 네트워크 먼저, 실패하면 마지막 응답 (저장(POST)은 페이지가 IndexedDB 에 쌓았다가 보냄)
const CACHE = 'alfred-v25';
const SHELL = ['/', '/index.html', '/money.html', '/bjj.html', '/body.html', '/today.html', '/wallet.html', '/guide.html', '/study.html', '/schedule.html', '/insights.html', '/quotes.html', '/db.html', '/more.html',
  '/setup.html', '/css/app.css', '/js/api.js', '/js/money-top.js', '/js/setup.js', '/js/home.js', '/js/money.js', '/js/bjj.js', '/js/body.js', '/js/today.js', '/js/wallet.js',
  '/js/i18n.js', '/js/i18n-ja.js', '/js/study.js', '/js/schedule.js', '/js/insights.js', '/js/quotes.js', '/js/db.js', '/js/more.js', '/js/guide.js',
  '/manifest.webmanifest', '/icons/icon-192.png', '/icons/icon-512.png'];

self.addEventListener('install', (e) => {
  e.waitUntil(caches.open(CACHE).then((c) => c.addAll(SHELL)).then(() => self.skipWaiting()));
});
self.addEventListener('activate', (e) => {
  e.waitUntil(caches.keys().then((ks) => Promise.all(ks.filter((k) => k !== CACHE).map((k) => caches.delete(k)))).then(() => self.clients.claim()));
});
self.addEventListener('fetch', (e) => {
  const req = e.request;
  const url = new URL(req.url);
  if (req.method !== 'GET' || url.origin !== location.origin) return;
  if (url.pathname.startsWith('/cal/') || url.pathname.endsWith('.xlsx')) return;
  e.respondWith(
    fetch(req).then((res) => {
      if (res.ok) { const copy = res.clone(); caches.open(CACHE).then((c) => c.put(req, copy)); }
      return res;
    }).catch(() => caches.match(req, { ignoreSearch: !url.pathname.startsWith('/api/') }).then((r) => {
      if (!r) return caches.match('/');
      const h = new Headers(r.headers);
      h.set('X-Alfred-Offline', '1'); // 페이지가 '오프라인' 배지를 띄우도록
      return new Response(r.body, { status: r.status, headers: h });
    }))
  );
});
