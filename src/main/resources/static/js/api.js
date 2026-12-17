// Alfred 공통: 서버 통신 + 폰 오프라인 저장(IndexedDB) + 자동 동기화 + 화면 틀(메뉴)
// 저장 규칙: 모든 저장은 먼저 이 기기(IndexedDB)에 쌓고 → 맥에 보내고 → 성공하면 지운다.
// 맥이 꺼져 있으면 쌓인 채로 "동기화 대기 N건" 을 보여 주고, 다시 연결되면 자동으로 보낸다.
// 같은 칸을 양쪽에서 고쳤으면 수정 시각(updatedAt)이 늦은 쪽이 이긴다 (서버가 비교).

const NAV = [
  ['/', '🏠', '홈'], ['/today.html', '✅', '오늘'], ['/wallet.html', '💳', '지갑'], ['/money.html', '💴', '가계부'], ['/bjj.html', '🥋', '운동'],
  ['/study.html', '📚', '공부'], ['/schedule.html', '🗓', '일정'], ['/insights.html', '📊', '분석'], ['/more.html', '⋯', '더보기'],
];
const TABS = ['/', '/today.html', '/wallet.html', '/bjj.html', '/more.html'];   // 폰 너비에서는 다섯 개만, 나머지는 더보기 안에
const SETUP_LINK = ['/setup.html', '⚙️', '초기 설정'];   // 폰 앱 설정에서는 뺌 (12/8): 맥 화면 위쪽 메뉴에서만
const GUIDE_LINK = ['/guide.html', '📖', '설명서'];   // 12/13 사용 설명서: 맥 화면 위쪽 메뉴에서만

const IN_APP = /AlfredApp/.test(navigator.userAgent); // 아이폰 앱 안에서 열렸는지
const ON_MAC = !IN_APP && ['localhost', '127.0.0.1'].includes(location.hostname); // 이 맥에서 열렸는지 (폴더 저장·메일 버튼)

// 테스트 기간 기록: 화면 열기·오류만 맥에 남김 (내용·금액은 안 남김) → /api/log/report
const applog = (() => {
  const device = IN_APP ? 'phone-web' : /AlfredMac/.test(navigator.userAgent) ? 'mac' : 'web';
  let buf = [], timer = null;
  const send = () => {
    timer = null; if (!buf.length) return;
    const entries = buf; buf = [];
    fetch('/api/log', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ entries }), keepalive: true }).catch(() => {});
  };
  const add = (level, event, detail) => {
    buf.push({ at: Date.now(), device, level, event, detail: detail ? String(detail).slice(0, 300) : null });
    if (!timer) timer = setTimeout(send, 3000);
  };
  window.addEventListener('error', (e) => add('error', 'js_error', `${location.pathname} ${e.message} @${(e.filename || '').split('/').pop()}:${e.lineno}`));
  window.addEventListener('unhandledrejection', (e) => add('error', 'js_promise', `${location.pathname} ${e.reason && (e.reason.message || e.reason)}`));
  window.addEventListener('pagehide', send);
  add('info', 'page' + (location.pathname.replace(/\.html$/, '').replace(/\/$/, '/home') || '/home'));
  return { info: (e, d) => add('info', e, d), warn: (e, d) => add('warn', e, d), error: (e, d) => add('error', e, d) };
})();

function renderShell() {
  if (IN_APP) document.documentElement.classList.add('in-app');
  if (/AlfredMac/.test(navigator.userAgent)) document.documentElement.classList.add('in-mac');
  const path = location.pathname === '/index.html' ? '/' : location.pathname;
  const on = (href) => (href === path || (href === '/bjj.html' && path === '/body.html') ? 'active' : '');   // 몸무게도 운동 안에
  const links = NAV.map(([href, i, t]) => `<a href="${href}" class="${on(href)}">${t}</a>`).join('');
  const tabs = NAV.filter(([h]) => TABS.includes(h)).map(([href, i, t]) => `<a href="${href}" class="${on(href)}"><span class="i">${i}</span>${t}</a>`).join('');
  document.body.insertAdjacentHTML('afterbegin',
    `<header class="topbar"><a class="logo" href="/"><span class="al">AL</span> Alfred</a><nav class="topnav">${links}</nav>
      <span class="top-tools"><button id="cmdk" title="⌘K" aria-label="검색">🔍</button><button id="lang" aria-label="언어">${window.ALFRED_JA_ON ? '한' : '日'}</button><button id="theme" aria-label="밝기">${document.documentElement.dataset.theme === 'light' ? '🌙' : '☀️'}</button></span>
     <button class="sync-badge" id="sync-badge" aria-label="맥에 보내기"></button></header>`);
  document.body.insertAdjacentHTML('beforeend', `<nav class="tabbar">${tabs}</nav><div id="toast" class="toast" hidden></div>`);
  document.getElementById('sync-badge').onclick = () => sync.flush(true);
  document.getElementById('cmdk').onclick = () => palette.open();
  document.getElementById('lang').onclick = () => { localStorage.setItem('alfred-lang', window.ALFRED_JA_ON ? 'ko' : 'ja'); location.reload(); };
  document.getElementById('theme').onclick = (e) => {
    const light = document.documentElement.dataset.theme !== 'light';
    if (light) document.documentElement.dataset.theme = 'light'; else delete document.documentElement.dataset.theme;
    localStorage.setItem('alfred-theme', light ? 'light' : 'dark');
    e.currentTarget.textContent = light ? '🌙' : '☀️';
  };
  // 운동: 주짓수 | 몸무게 (아이폰 앱은 자기 버튼이 있음)
  if (!IN_APP && ['/bjj.html', '/body.html'].includes(path)) document.querySelector('main').insertAdjacentHTML('afterbegin',
    `<nav class="sport-seg">${[['/bjj.html', '🥋 주짓수'], ['/body.html', '⚖️ 몸무게']].map(([h, n]) => `<a href="${h}" class="${h === path ? 'on' : ''}">${n}</a>`).join('')}</nav>`);
}

// ───────── ⌘K 통합 검색: 화면 이동 + 기록 전체에서 찾기 ─────────
const palette = {
  rows: [], at: 0, timer: null,
  pages: () => [...NAV, ['/body.html', '⚖️', '몸무게'], ['/quotes.html', '💬', '나의 문장'], ['/db.html', '🗄', 'DB 보기'], SETUP_LINK, GUIDE_LINK].map(([page, icon, title]) => ({ page, icon, title, kind: '화면' })),
  open() {
    let d = document.getElementById('palette');
    if (!d) {
      document.body.insertAdjacentHTML('beforeend', `<dialog id="palette" class="palette"><input type="search" placeholder="화면 이름이나 기록을 찾아보세요" aria-label="검색"><div class="plist"></div></dialog>`);
      d = document.getElementById('palette');
      const inp = d.querySelector('input');
      inp.oninput = () => { clearTimeout(palette.timer); palette.timer = setTimeout(() => palette.find(inp.value), 150); };
      inp.onkeydown = (e) => {
        if (e.isComposing) return;
        if (e.key === 'ArrowDown' || e.key === 'ArrowUp') { e.preventDefault(); palette.at = Math.max(0, Math.min(palette.rows.length - 1, palette.at + (e.key === 'ArrowDown' ? 1 : -1))); palette.draw(); }
        if (e.key === 'Enter' && palette.rows[palette.at]) location.href = palette.rows[palette.at].page;
      };
      d.onclick = (e) => { if (e.target === d) d.close(); };
    }
    d.querySelector('input').value = '';
    d.showModal();
    palette.find('');
  },
  async find(q) {
    const w = q.trim().toLowerCase(), name = (p) => (window.tr ? tr(p.title) : p.title) + p.title;
    const pages = palette.pages().filter((p) => !w || name(p).toLowerCase().includes(w));
    let found = [];
    if (w) try { found = await (await fetch('/api/search?q=' + encodeURIComponent(q))).json(); } catch (_) { /* 오프라인이면 화면 이름만 */ }
    palette.rows = [...pages, ...found];
    palette.at = 0;
    palette.draw();
  },
  draw() {
    const box = document.querySelector('#palette .plist');
    box.innerHTML = palette.rows.length ? palette.rows.map((x, i) => `<a href="${x.page}" class="${i === palette.at ? 'on' : ''}"><span class="k">${x.icon || ''} ${esc(x.kind)}</span><b>${esc(x.title)}</b><small>${esc([x.day && x.day.slice(0, 10), x.sub].filter(Boolean).join(' · '))}</small></a>`).join('') : '<p class="empty">찾은 기록이 없어요</p>';
    box.querySelector('.on')?.scrollIntoView({ block: 'nearest' });
  },
};
addEventListener('keydown', (e) => { if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'k') { e.preventDefault(); palette.open(); } });

/** 숫자가 0에서 올라가는 효과 (움직임을 줄이라고 설정한 기기에서는 바로 보여 줌) */
const calm = matchMedia('(prefers-reduced-motion: reduce)').matches;
function countUp(root = document) {
  root.querySelectorAll('[data-count]').forEach((el) => {
    const to = Number(el.dataset.count), f = fmt[el.dataset.fmt] || ((n) => Math.round(n).toLocaleString('ja-JP'));
    if (calm || document.hidden) return (el.textContent = f(to));
    const t0 = performance.now();
    const step = (t) => { const p = Math.min(1, (t - t0) / 700); el.textContent = f(to * (1 - (1 - p) ** 3)); if (p < 1) requestAnimationFrame(step); };
    requestAnimationFrame(step);
  });
}

/** 하루 6가지를 다 지킨 날: 색종이 */
function confetti() {
  if (calm) return;
  const c = Object.assign(document.createElement('canvas'), { className: 'confetti', width: innerWidth, height: innerHeight });
  document.body.append(c);
  const g = c.getContext('2d'), colors = ['#8ca3cf', '#5cc497', '#e6b04f', '#f07f86', '#c9a7eb'];
  const ps = Array.from({ length: 140 }, (_, i) => ({ x: innerWidth / 2, y: innerHeight * 0.35, vx: (Math.random() - 0.5) * 16, vy: -Math.random() * 13 - 3, r: 4 + Math.random() * 5, a: Math.random() * 6, c: colors[i % 5] }));
  let n = 0;
  (function tick() {
    g.clearRect(0, 0, c.width, c.height);
    for (const p of ps) { p.x += p.vx; p.y += p.vy; p.vy += 0.32; p.a += 0.15; g.save(); g.translate(p.x, p.y); g.rotate(p.a); g.fillStyle = p.c; g.fillRect(-p.r / 2, -p.r / 2, p.r, p.r * 0.6); g.restore(); }
    if (++n < 130) requestAnimationFrame(tick); else c.remove();
  })();
}

function toast(msg, ms = 2600) {
  const el = document.getElementById('toast');
  if (!el) return;
  el.textContent = msg;
  el.hidden = false;
  clearTimeout(toast._t);
  toast._t = setTimeout(() => (el.hidden = true), ms);
}

// 사용자 입력을 innerHTML 에 넣을 때 반드시 사용
function esc(s) {
  return String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]);
}

// crypto.randomUUID 는 https 에서만 되므로 직접 만든다 (폰에서 http 로 열어도 동작)
function uuid() {
  const b = crypto.getRandomValues(new Uint8Array(16));
  b[6] = (b[6] & 0x0f) | 0x40; b[8] = (b[8] & 0x3f) | 0x80;
  const h = [...b].map((x) => x.toString(16).padStart(2, '0')).join('');
  return `${h.slice(0, 8)}-${h.slice(8, 12)}-${h.slice(12, 16)}-${h.slice(16, 20)}-${h.slice(20)}`;
}

/** 'YYYY-MM' 에 n 달 더하기 */
const ymAdd = (ym, n) => { const [y, m] = ym.split('-').map(Number); const t = y * 12 + (m - 1) + n; return `${Math.floor(t / 12)}-${String((t % 12) + 1).padStart(2, '0')}`; };
/** 달 넘기기 버튼 (‹ 12월 ›): 다음 달은 이번 달까지만 */
const monthNav = (id, ym, today) => `<div class="row-actions month-nav"><button class="btn small ghost" data-mnav="${id}" data-d="-1" aria-label="지난달">‹</button>
  <b>${ym.slice(0, 4) !== today.slice(0, 4) ? ym.slice(0, 4) + '년 ' : ''}${Number(ym.slice(5))}월</b>
  <button class="btn small ghost" data-mnav="${id}" data-d="1" aria-label="다음 달" ${ym >= today.slice(0, 7) ? 'disabled' : ''}>›</button></div>`;

const fmt = {
  yen: (n) => (n == null ? '' : (n < 0 ? '-¥' : '¥') + Math.abs(Math.round(n)).toLocaleString('ja-JP')),
  won: (n) => (n == null ? '' : (n < 0 ? '-₩' : '₩') + Math.abs(Math.round(n)).toLocaleString('ko-KR')),
  num: (n) => (n == null ? '' : Math.round(n).toLocaleString('ja-JP')),
  pct: (v, d = 1) => (v == null || v === '' ? '' : typeof v === 'string' ? v : (v * 100).toFixed(d).replace(/\.0$/, '') + '%'),
  today: () => { const d = new Date(); d.setMinutes(d.getMinutes() - d.getTimezoneOffset()); return d.toISOString().slice(0, 10); },
  date: (s) => { if (!s) return ''; const d = new Date(s.slice(0, 10) + 'T00:00:00'); return `${d.getMonth() + 1}/${d.getDate()}(${'일월화수목금토'[d.getDay()]})`; },
  status: (s) => (!s ? 'st-none' : s.startsWith('🟢') ? 'st-good' : s.startsWith('🟡') ? 'st-warn' : s.startsWith('🔴') ? 'st-bad' : 'st-none'),
};

// ───────── 서버 읽기 (실패하면 마지막으로 받은 값을 보여 줌) ─────────
const api = {
  online: true,
  async get(url) {
    try {
      const res = await fetch(url, { cache: 'no-store' });
      if (!res.ok) throw new Error((await res.json().catch(() => ({}))).error || `요청 실패 (${res.status})`);
      const data = await res.json();
      if (res.headers.get('X-Alfred-Offline')) { api.setOnline(false); return data; }
      try { localStorage.setItem('cache:' + url, JSON.stringify(data)); } catch (_) {}
      api.setOnline(true);
      return data;
    } catch (e) {
      if (e instanceof TypeError) { // 네트워크 오류 = 맥에 연결 안 됨
        api.setOnline(false);
        const c = localStorage.getItem('cache:' + url);
        if (c) return JSON.parse(c);
      }
      applog.warn('api_fail', `${url} ${e.message || ''}`);
      toast(e.message || '불러오지 못했어요');
      throw e;
    }
  },
  async post(url, body) {
    const res = await fetch(url, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: body ? JSON.stringify(body) : undefined });
    const data = await res.json().catch(() => null);
    if (!res.ok) { const m = (data && data.error) || `요청 실패 (${res.status})`; toast(m); throw new Error(m); }
    return data;
  },
  setOnline(v) { api.online = v; sync.badge(); },
};

// ───────── 오프라인 저장함 (IndexedDB) ─────────
const sync = {
  _db: null,
  count: 0,
  open() {
    if (sync._db) return sync._db;
    sync._db = new Promise((resolve, reject) => {
      const r = indexedDB.open('alfred', 1);
      r.onupgradeneeded = () => r.result.createObjectStore('outbox', { keyPath: 'key' });
      r.onsuccess = () => resolve(r.result);
      r.onerror = () => reject(r.error);
    });
    return sync._db;
  },
  async tx(mode, fn) {
    const db = await sync.open();
    return new Promise((resolve, reject) => {
      const t = db.transaction('outbox', mode);
      const st = t.objectStore('outbox');
      const out = fn(st);
      t.oncomplete = () => resolve(out && out.result !== undefined ? out.result : undefined);
      t.onerror = () => reject(t.error);
    });
  },
  all: () => sync.tx('readonly', (s) => s.getAll()),
  /** 저장: kind=표 종류, id=기록 id, data=칸 값들 */
  async save(kind, id, data, deleted = false) {
    const rec = { key: kind + ':' + id, kind, id, updatedAt: Date.now(), deleted, data };
    applog.info((deleted ? 'delete_' : 'save_') + kind);
    await sync.tx('readwrite', (s) => s.put(rec));
    await sync.badge();
    return sync.flush();
  },
  remove: (kind, id, data) => sync.save(kind, id, data, true),
  /** 쌓인 변경을 맥으로 보낸다. 성공하면 true */
  async flush(manual = false) {
    if (sync._flushing) return sync._flushing;
    sync._flushing = (async () => {
      const items = await sync.all();
      if (!items.length) { if (manual) await sync.ping(); return true; }
      try {
        const res = await fetch('/api/sync/push', {
          method: 'POST', headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ changes: items.map(({ kind, id, updatedAt, deleted, data }) => ({ kind, id, updatedAt, deleted, data })) }),
        });
        if (!res.ok) {
          const m = (await res.json().catch(() => ({}))).error || `저장 실패 (${res.status})`;
          toast(m);
          if (res.status === 400) await sync.dropInvalid(items); // 잘못된 값이 계속 막지 않도록
          return false;
        }
        const rejected = (await res.json().catch(() => ({}))).rejected || [];   // 값이 잘못돼 저장 못 한 것
        // 보내는 사이에 다시 고친 건 남겨 둔다
        const now = await sync.all();
        await sync.tx('readwrite', (s) => {
          for (const it of items) {
            const cur = now.find((x) => x.key === it.key);
            if (cur && cur.updatedAt === it.updatedAt) s.delete(it.key);
          }
        });
        api.setOnline(true);
        if (rejected.length) { applog.error('sync_rejected', rejected.map((r) => r.kind).join(',')); toast(`저장하지 못했어요: ${rejected[0].error}`, 5000); return false; }
        if (manual || items.length > 1) toast(`맥에 ${items.length}건 저장했어요`);
        return true;
      } catch (e) {
        api.setOnline(false);
        if (manual) toast('맥에 연결되지 않아요. 이 폰에 보관했다가 나중에 보낼게요.');
        return false;
      } finally {
        await sync.badge();
      }
    })();
    try { return await sync._flushing; } finally { sync._flushing = null; }
  },
  async dropInvalid(items) {
    // 하나씩 보내 보고 거절된 것만 버린다
    for (const it of items) {
      const res = await fetch('/api/sync/push', { method: 'POST', headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ changes: [{ kind: it.kind, id: it.id, updatedAt: it.updatedAt, deleted: it.deleted, data: it.data }] }) });
      if (res.ok || res.status === 400) await sync.tx('readwrite', (s) => s.delete(it.key));
    }
  },
  async ping() {
    try { await fetch('/api/sync/ping', { cache: 'no-store' }); api.setOnline(true); toast('맥과 연결되어 있어요'); }
    catch (_) { api.setOnline(false); toast('맥에 연결되지 않아요'); }
  },
  async badge() {
    const el = document.getElementById('sync-badge');
    let n = 0;
    try { n = (await sync.all()).length; } catch (_) {}
    sync.count = n;
    // 앱(아이폰)에게도 알려 줌 → 오늘 화면 AL 옆 색 점
    try { window.webkit?.messageHandlers?.alfred?.postMessage({ pending: n, online: api.online }); } catch (_) {}
    if (!el) return;
    el.className = 'sync-badge ' + (n ? 'pending' : api.online ? 'ok' : 'offline');
    el.textContent = n ? String(n) : '';
    el.title = n ? `맥에 안 올라간 기록 ${n}건` : api.online ? '맥에 다 올라갔어요' : '맥에 연결 안 됨';
  },
  /** 서버 목록에 아직 못 보낸 내 변경을 겹쳐서 보여 준다 */
  async merge(kind, rows) {
    const pend = (await sync.all()).filter((x) => x.kind === kind);
    if (!pend.length) return rows;
    const map = new Map(rows.map((r) => [r.id, r]));
    for (const p of pend) {
      if (p.deleted) map.delete(p.id);
      else map.set(p.id, { ...(map.get(p.id) || {}), ...p.data, id: p.id, _pending: true });
    }
    return [...map.values()];
  },
};

window.addEventListener('online', () => sync.flush());
document.addEventListener('visibilitychange', () => { if (!document.hidden) sync.flush(); });
setInterval(() => sync.flush(), 30000);

// 홈 화면 설치(PWA)용 서비스 워커 — https 또는 localhost 에서만 동작
if ('serviceWorker' in navigator && (location.protocol === 'https:' || location.hostname === 'localhost')) {
  navigator.serviceWorker.register('/sw.js').catch(() => {});
}

/** 좋음/나쁨 색: kind = 'more-good'(수입·저축) | 'more-bad'(지출·용돈) */
function tone(now, prev, kind) {
  if (prev == null || now == null || now === prev) return '';
  const up = now > prev;
  return (kind === 'more-good' ? up : !up) ? 'is-good' : 'is-bad';
}
function arrow(now, prev) {
  if (prev == null || now == null || now === prev) return '';
  const d = now - prev;
  return `<span class="arrow">${d > 0 ? '▲' : '▼'}${Math.abs(Math.round(d)).toLocaleString('ja-JP')}</span>`;
}

// 폼 → 객체
function formData(form) {
  const o = {};
  for (const el of form.elements) {
    if (!el.name) continue;
    if (el.type === 'checkbox') o[el.name] = el.checked;
    else if (el.type === 'radio') { if (el.checked) o[el.name] = el.value; }
    else o[el.name] = el.value === '' ? null : el.value;
  }
  return o;
}

renderShell();
sync.badge();
sync.flush();
