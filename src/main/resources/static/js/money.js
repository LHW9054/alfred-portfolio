// 가계부: 2027 양식(고정 항목) / 2026 양식(자유 항목) 둘 다.
// 입력값만 저장하고 계산은 서버가 한다. 지난달보다 좋아진 칸은 밝게, 나빠진(지출·용돈이 늘어난) 칸은 어둡게.
const S = { year: null, view: null, data: null, pending: [] };
const SETUP = !!new URLSearchParams(location.search).get('setup');   // 초기 설정 → 가계부 설정
const pad = (n) => String(n).padStart(2, '0');
const entryId = (y, m, code) => `${y}-${pad(m)}-${code}`;
const is26 = () => S.data && S.data.form === '2026';

const CARRY_LABELS = [
  ['JS_CASH_LIFE', '엔화 생활안전금 모인돈', 'yen'], ['JS_CASH_EMERG', '엔화 비상사태용 모인돈', 'yen'],
  ['JS_STOCK', '엔화 주식 모인돈', 'yen'], ['JS_GOLD', '엔화 금 모인돈', 'yen'],
  ['KS_KAKAO', '원화 입출금통장 모인돈', 'won'], ['KS_YOUTH', '원화 적금A 모인돈', 'won'], ['KS_HOUSING', '원화 적금B 모인돈', 'won'],
  ['PREV_INVEST', '전년 12월 투자·저축', 'yen'], ['PREV_FX', '전년 12월 환전', 'yen'], ['PREV_UTIL', '전년 12월 공과금', 'yen'],
  ['PREV_LIFE', '전년 12월 생활비', 'yen'], ['PREV_GROC', '전년 12월 장보기', 'yen'], ['PREV_SPEC', '전년 12월 특별지출', 'yen'],
  ['PREV_ALLOW', '전년 12월 용돈', 'yen'],
];
const CARRY26 = [['S_SAVE1', '저축 1 (비상사태용/생활안전금) 이월', 'yen'], ['S_SAVE2', '저축 2 (현금) 이월', 'yen'],
  ['S_YOUTH', '적금A 이월', 'won'], ['S_HOUSING', '적금B 이월', 'won']];
const PCT_LABELS = [
  ['PCT_INVEST', '1월 투자·저축 전달대비'], ['PCT_FX', '1월 환전 전달대비'], ['PCT_UTIL', '1월 공과금 전달대비'], ['PCT_LIFE', '1월 생활비 전달대비'],
  ['PCT_GROC', '1월 장보기 전달대비'], ['PCT_SPEC', '1월 특별지출 전달대비'], ['PCT_ALLOW', '1월 용돈 전달대비'],
  ['GROWTH_CASH', '1월 현금 이달성장률'], ['GROWTH_STOCK', '1월 주식 이달성장률'], ['GROWTH_GOLD', '1월 금 이달성장률'],
];
// 지출·용돈은 늘면 나쁨, 투자·저축은 늘면 좋음
const MORE_GOOD = new Set(['INVEST', 'SAVE']);

function parseAmt(v) {
  const s = String(v).replace(/[^\d\-.]/g, '');
  if (s === '' || s === '-') return 0;
  return Math.round(parseFloat(s));
}

function growthCell(g, kind = 'more-bad') {
  if (g == null) return '';
  if (typeof g === 'string') return `<span class="new">${esc(g)}</span>`;
  return `<span>${g > 0 ? '▲' : g < 0 ? '▼' : ''}${fmt.pct(Math.abs(g))}</span>`;
}
const toneByChange = (change, key) => (change == null || change === 0 ? '' : (MORE_GOOD.has(key) ? change > 0 : change < 0) ? 'is-good' : 'is-bad');

// 첫 화면을 빨리: 연도 목록과 올해 가계부를 동시에 받고, 받기 전에는 지난번 값을 먼저 보여 줌
const FIRST_YEAR = Number(new URLSearchParams(location.search).get('year')) || new Date().getFullYear();
let FIRST = api.get('/api/money/' + FIRST_YEAR).catch(() => null);   // 처음 한 번만 씀
function cacheGet(y) { try { return JSON.parse(localStorage.getItem('ledger-' + y)); } catch (_) { return null; } }
function cacheSet(y, d) { try { localStorage.setItem('ledger-' + y, JSON.stringify(d)); } catch (_) {} }

async function loadYears() {
  // 연도 목록을 못 받아도 칸이 비지 않게 올해부터 넣어 둠
  const sel0 = document.getElementById('year');
  if (!sel0.options.length) sel0.innerHTML = `<option value="${FIRST_YEAR}">${FIRST_YEAR}년</option>`;
  const cached = cacheGet(FIRST_YEAR);
  if (cached) { S.year = FIRST_YEAR; S.data = cached; S.pending = []; pickView(); try { render(); } catch (_) {} }
  const y = await api.get('/api/money/years');
  const sel = document.getElementById('year');
  const years = [...new Set([...y.years, y.defaultYear])].sort();
  sel.innerHTML = years.map((v) => `<option value="${v}">${v}년</option>`).join('');
  S.year = Number(new URLSearchParams(location.search).get('year')) || y.defaultYear;
  sel.value = S.year;
  sel.onchange = () => { S.year = Number(sel.value); S.view = null; history.replaceState(null, '', '?year=' + S.year + (SETUP ? '&setup=1' : '')); load(); };
  document.getElementById('mail').onclick = async () => {
    const b = document.getElementById('mail'); b.disabled = true;
    try { const r = await api.post(`/api/mail/money?year=${S.year}`); toast(`${r.to} 로 ${r.files.length}개를 보냈어요 ✉️`); } catch (_) {}
    b.disabled = false;
  };
  document.getElementById('save-folder').onclick = async () => { try { toast((await api.post(`/api/money/${S.year}/save-folder`)).message); } catch (_) {} };
}

const baseMonth = () => (is26() ? S.data.baseMonth : S.data.overview.baseMonth);

function pickView() {
  if (!S.view) {
    const now = new Date();
    S.view = SETUP ? 'settings' : location.hash.slice(1) || (now.getFullYear() === S.year ? 'm' + (now.getMonth() + 1) : 'm' + baseMonth());
  }
}

async function load() {
  const first = FIRST && S.year === FIRST_YEAR ? await FIRST : null;
  FIRST = null;
  S.data = first || await api.get('/api/money/' + S.year);
  cacheSet(S.year, S.data);
  S.pending = (await sync.all()).filter((p) => p.kind.startsWith('money_') && p.data && Number(p.data.year) === S.year);
  pickView();
  render();
}

/** 아직 안 온 달 = 계획. 그달 1일이 되면 저절로 없어짐 (안 온 해의 1월도 · 12/8) */
const isPlan = (m) => !is26() && `${S.year}-${pad(m)}` > fmt.today().slice(0, 7);

/** 폰 앱: ‹ 12월 › 로 한 달씩. 12월 다음은 다음 해 1월 */
function monthStep(el) {
  const m = Number(S.view.slice(1)), years = [...document.getElementById('year').options].map((o) => Number(o.value));
  const to = (d) => (m + d < 1 ? [S.year - 1, 12] : m + d > 12 ? [S.year + 1, 1] : [S.year, m + d]);
  const can = (d) => to(d)[0] === S.year || years.includes(to(d)[0]);
  el.className = 'month-step';
  el.innerHTML = `<button data-step="-1" aria-label="앞 달" ${can(-1) ? '' : 'disabled'}>‹</button>
    <div><b>${S.year === new Date().getFullYear() ? '' : S.year + '년 '}${m}월</b>${isPlan(m) ? '<small>계획</small>' : ''}</div>
    <button data-step="1" aria-label="다음 달" ${can(1) ? '' : 'disabled'}>›</button>`;
  el.querySelectorAll('[data-step]').forEach((b) => (b.onclick = () => {
    const [y, mm] = to(Number(b.dataset.step)), other = y !== S.year;
    S.year = y; S.view = 'm' + mm; document.getElementById('year').value = y;
    history.replaceState(null, '', '?year=' + y + '#' + S.view);
    if (other) load(); else render();
  }));
}

/** 폰 앱: 표 한 줄 = 항목 + 금액. 분류 합계는 분류 이름 옆으로, 비율·성장률은 뺌 (맥과 엑셀에는 그대로) */
const SUM_COLS = ['항목총액', '총금액', '총액', '총저축액'], HIDE_COLS = ['지출률', '퍼센트', '전달대비', '이달성장률', '이달 전 남은 돈'];
function slimRows(v) {
  v.querySelectorAll('table.sheet tbody').forEach((b) => {
    let head = null;
    b.querySelectorAll('tr').forEach((tr) => {
      const cat = tr.querySelector('td.cat');
      if (cat && cat.textContent.trim()) head = cat;
      const cells = [...tr.querySelectorAll('td.num:not(:has(input))')];
      const sum = cells.find((c) => SUM_COLS.includes(c.dataset.label) && c.textContent.trim());
      if (sum && head) head.dataset.sum = sum.textContent.trim();
      cells.forEach((c) => { if (SUM_COLS.includes(c.dataset.label) || HIDE_COLS.includes(c.dataset.label)) c.classList.add('slim'); });
    });
    b.querySelectorAll('td.cat[data-sum]').forEach((c) => {
      const btn = c.querySelector('.add-row'), name = btn ? c.querySelector('.cat-in > span') : c;
      // 한 줄뿐인 분류는 금액과 합계가 같으니 합계를 안 보임. 저축처럼 첫 줄에 합계가 있는 표는 다음 줄이 이어지는지 봄
      const next = c.parentElement.nextElementSibling, more = next && !next.classList.contains('first');
      if (more) name.insertAdjacentHTML('beforeend', ` <span class="cat-sum">${c.dataset.sum}</span>`);
    });
  });
}

/** 폰 앱: 표를 제목 + 합계만 보이게 접음. 펼친 표는 저장하거나 달을 바꿔도 그대로 */
const OPEN = new Set();
function foldCards(v) {
  v.querySelectorAll('.cur > section.card').forEach((c) => {
    const head = c.querySelector('.card-head'), key = (c.closest('.cur').classList.contains('kr') ? 'kr ' : 'jp ') + head.querySelector('h2').textContent;
    c.classList.add('fold');
    c.classList.toggle('open', OPEN.has(key));
    head.querySelector('h2').insertAdjacentHTML('afterend', `<span class="sum">${c.dataset.sum || ''}</span>`);
    head.setAttribute('role', 'button');
    head.setAttribute('aria-expanded', OPEN.has(key));
    head.addEventListener('click', (e) => {
      if (e.target.closest('button')) return;   // + 추가
      const on = c.classList.toggle('open');
      on ? OPEN.add(key) : OPEN.delete(key);
      head.setAttribute('aria-expanded', on);
      fitLabels(v);
    });
  });
}

function renderTabs() {
  if (IN_APP && !SETUP) { if (!/^m\d+$/.test(S.view)) S.view = 'm' + baseMonth(); monthStep(document.getElementById('tabs')); return; }
  const tabs = [];
  for (let m = 1; m <= 12; m++) tabs.push([`m${m}`, `${m}월`, isPlan(m) ? 'plan' : '']);
  tabs.push(['overview', '📊 종합표', 'wide']);
  // 12월 다음은 다음 해 1월, 1월 앞은 전 해 12월 (12/1 후기: 가계부에서 2027년 1월로 못 넘어감)
  const years = [...document.getElementById('year').options].map((o) => Number(o.value));
  if (years.includes(S.year - 1)) tabs.push([`y${S.year - 1}:m12`, `‹ ${S.year - 1}년 12월`, 'half']);
  if (years.includes(S.year + 1)) tabs.push([`y${S.year + 1}:m1`, `${S.year + 1}년 1월 ›`, 'half' + (years.includes(S.year - 1) ? '' : ' push')]);
  if (SETUP) tabs.length = 0;   // 초기 설정에서 열었을 때는 설정만
  const el = document.getElementById('tabs');
  el.classList.add('month-grid');   // 4×3 + 종합표 (12/1 후기)
  el.innerHTML = tabs.map(([k, t, c]) => `<button class="chip ${c} ${S.view === k ? 'active' : ''}" data-tab="${k}">${t}</button>`).join('');
  el.querySelectorAll('[data-tab]').forEach((b) => (b.onclick = () => {
    const t = b.dataset.tab;
    if (t.startsWith('y')) {   // 다른 해로
      const [y, v] = t.slice(1).split(':');
      S.year = Number(y); S.view = v; document.getElementById('year').value = S.year;
      history.replaceState(null, '', '?year=' + S.year + '#' + v); load(); return;
    }
    S.view = t; history.replaceState(null, '', location.search + '#' + S.view); render();
  }));
  // 고른 달이 보이게 가로로만 옮김 (페이지 전체가 아래로 내려가지 않게)
  const act = el.querySelector('.active');
  if (act) el.scrollLeft = act.offsetLeft - el.clientWidth / 2 + act.clientWidth / 2;
}

function render() {
  // 표를 그리기 전에 정해야 버튼 표시와 내용이 같음. 예전에 잘못 저장된 값(yen/won)은 엔화로
  if (!S.cur) { try { S.cur = localStorage.getItem('ledger-cur'); } catch (_) {} }
  if (!['jp', 'kr'].includes(S.cur)) S.cur = 'jp';   // 모두 보기는 뺌 (12/8)
  const focus = document.activeElement?.dataset?.key;
  renderTabs();
  const v = document.getElementById('view');
  if (is26()) {
    if (S.view === 'overview') v.innerHTML = overview26();
    else if (S.view === 'settings') v.innerHTML = settings26();
    else v.innerHTML = month26(Number(S.view.slice(1)));
    bind26();
  } else {
    if (S.view === 'overview') v.innerHTML = overviewHtml();
    else if (S.view === 'settings') v.innerHTML = settingsHtml();
    else v.innerHTML = monthHtml(Number(S.view.slice(1)));
    bind();
  }
  v.dataset.cur = S.cur;
  bindDebts(v);
  labelCells(v);
  markWallet(v);
  if (IN_APP && !SETUP) { slimRows(v); foldCards(v); }
  fitLabels(v);
  if (focus) { const el = document.querySelector(`[data-key="${focus}"]`); if (el) el.focus(); }
}

/** 긴 항목 이름은 칸에 들어갈 때까지 글자를 줄임 (12/7 점검: '비상금대출이자 (카뱅 12/1)' 이 잘렸음) */
function fitLabels(v) {
  v.querySelectorAll('input.lbl').forEach((el) => {
    el.style.fontSize = '';
    if (!el.clientWidth) return;   // 안 보이는 쪽(엔화/원화)은 바꿔 볼 때
    for (let px = parseFloat(getComputedStyle(el).fontSize); px > 9.5 && el.scrollWidth > el.clientWidth; px -= 0.5) el.style.fontSize = px - 0.5 + 'px';
  });
}

/** 지갑(이번달 고정 지출 체크·지갑 지출)에서 자동으로 채운 칸: 직접 고치지 않게 잠그고 '지갑' 표시 */
function markWallet(root) {
  const m = S.view && S.view.startsWith('m') ? Number(S.view.slice(1)) : null;
  if (!m) return;
  (S.data.walletAuto || []).filter((a) => a.month === m).forEach((a) => {
    const el = root.querySelector(a.row ? `input[data-row="${a.row}"][data-field="amount"]` : `input[data-code="${a.code}"]`);
    if (!el) return;
    el.classList.add('wallet-auto');
    el.value = fmt.num(a.amount);
    if (a.fixedId) {
      // 공과금(관리비 등)은 여기서 고치면 그 달 고정 지출 금액이 바뀜 → 이번달 화면에서는 체크만 (12/1 후기)
      el.readOnly = false; el.classList.add('fixed-edit');
      el.title = '여기서 고치면 앱 고정지출 화면의 같은 항목 금액도 바뀌어요';
      el.addEventListener('change', async (ev) => {
        ev.stopImmediatePropagation();
        await api.post(`/api/money/fixed-amount?ym=${a.ym}&fixedId=${encodeURIComponent(a.fixedId)}&amount=${parseAmt(el.value)}`);
        saved(true); load();
      }, { capture: true });
    } else {
      el.readOnly = true;
      el.title = '지갑 기록에서 자동으로 채워요 (앱의 돈 → 고정지출 · 지출 내역에서 고치기)';
    }
    if (!el.parentElement.querySelector('.wallet-tag')) el.insertAdjacentHTML('afterend', '<span class="wallet-tag">지갑</span>');
  });
}

/** 폰에서 표를 두 줄로 보일 때 쓰는 칸 이름 (머리줄 글자를 각 칸에 붙여 둠) */
function labelCells(root) {
  root.querySelectorAll('table.sheet').forEach((t) => {
    const heads = [...t.querySelectorAll('thead th')].map((th) => th.textContent.trim());
    if (!heads.length) return;
    t.querySelectorAll('tbody tr').forEach((tr) => {
      tr.classList.toggle('multi', tr.querySelectorAll('input.amt').length > 1);
      let c = 0;
      [...tr.children].forEach((td) => { if (heads[c]) td.dataset.label = heads[c]; c += Number(td.getAttribute('colspan') || 1); });
    });
  });
}

function summaryCards(cards, status) {
  return `<div class="summary">${cards.map(([name, now, prev, kind]) => `<div class="stat ${tone(now, prev, kind)}"><span>${name}</span>
    <b>${fmt.yen(now)}</b><small>${prev != null ? '지난달 ' + (arrow(now, prev) || '같음') : ''}</small></div>`).join('')}
    </div>`;
}
const legend = '';

// ═════════ 2027 양식 ═════════
function pendingEntry(m, code) { return S.pending.find((p) => p.kind === 'money_entry' && p.id === entryId(S.year, m, code)); }

function amtInput(m, code, amount, cur = 'yen') {
  const p = pendingEntry(m, code);
  const v = p ? p.data.amount : amount;
  return `<input class="amt ${p ? 'dirty' : ''}" inputmode="numeric" data-key="a-${code}" data-code="${code}" data-cur="${cur}" value="${fmt.num(v)}" aria-label="${code} 금액">`;
}
function lblInput(m, code, label) {
  const p = pendingEntry(m, code);
  return `<input class="lbl" data-key="l-${code}" data-label="${code}" value="${esc(p ? p.data.label : label)}" aria-label="항목 이름">`;
}

function monthHtml(m) {
  const mo = S.data.months[m - 1];
  const prev = m > 1 ? S.data.months[m - 2].summary : null;
  const s = mo.summary;
  const base = S.data.overview.baseMonth;
  let h = '';

  h += summaryCards([['수입', s.income, prev?.income, 'more-good'], ['지출', s.spend, prev?.spend, 'more-bad'],
    ['저축', s.saving, prev?.saving, 'more-good'], ['용돈', s.allowance, prev?.allowance, 'more-bad']], s.status) + legend + curToggle();

  // 줄 추가 (12/1: 2027 양식도 2026 처럼) — 분류의 첫 줄에 '+ 추가', 사용자 항목(U_)은 ✕ 로 지우기
  const add27 = (sec, key) => `<button class="add-row" data-add27="${sec}|${key}">+ 추가</button>`;
  const catIn = (name, btn) => `<span class="cat-in"><span>${esc(name)}</span>${btn}</span>`;
  const endCell = (first, btn, code) => `<td class="end">${first ? `<span class="add-desk">${btn}</span>` : ''}${code.startsWith('U_') ? `<button class="icon-btn" data-del27="${esc(code)}" aria-label="지우기">✕</button>` : ''}</td>`;
  const inc = mo.income.map((r, i) => {
    const first = i === 0 || mo.income[i - 1].catKey !== r.catKey, btn = add27('INCOME', r.catKey);
    const last = i === mo.income.length - 1 || mo.income[i + 1].catKey !== r.catKey;   // 분류 합계는 그 분류 마지막 줄에 (12/2 점검)
    return `<tr class="${first ? 'first' : ''}"><td class="cat">${first ? catIn(r.catName, btn) : ''}</td><td>${lblInput(m, r.code, r.label)}</td>
    <td class="num">${amtInput(m, r.code, r.amount)}</td><td class="num">${last ? fmt.yen(r.catTotal) : ''}</td><td class="num">${last ? fmt.pct(r.pct) : ''}</td>${endCell(first, btn, r.code)}</tr>`;
  }).join('');
  const jpy = mo.jpy.map((r) => {
    const g = typeof r.growth === 'number' ? r.growth : null;
    return `<tr class="${r.firstOfCat ? 'first' : ''} ${g == null ? '' : g > 0 ? 'is-good' : g < 0 ? 'is-bad' : ''}"><td class="cat">${r.firstOfCat ? esc(r.catName) : ''}</td>
    <td>${lblInput(m, r.code, r.label)}</td><td class="num">${amtInput(m, r.code, r.invest)}</td><td class="num">${fmt.yen(r.cumulative)}</td>
    <td class="num">${r.firstOfCat ? fmt.yen(r.catTotal) : ''}</td><td class="num">${growthCell(r.growth)}</td></tr>`;
  }).join('');
  const canAdd = (k) => !['INVEST', 'ALLOW'].includes(k);
  const exp = mo.expense.map((c) => c.rows.map((r, i) => `<tr class="${i === 0 ? 'first' : ''} ${toneByChange(c.change, c.key)}"><td class="cat">${i === 0 ? (canAdd(c.key) ? catIn(c.name, add27('EXPENSE', c.key)) : esc(c.name)) : ''}</td>
    <td>${r.auto ? `<span class="auto">${esc(r.label)}</span>` : lblInput(m, r.code, r.label)}</td>
    <td class="num ${r.auto ? 'auto' : ''}">${r.auto ? `<span class="${r.amount < 0 ? 'down' : ''}">${fmt.yen(r.amount)}</span> <span class="muted">자동</span>` : amtInput(m, r.code, r.amount)}</td>
    <td class="num">${i === c.rows.length - 1 ? fmt.yen(c.total) : ''}</td><td class="num">${i === c.rows.length - 1 ? growthCell(c.change) : ''}</td>${endCell(i === 0 && canAdd(c.key), add27('EXPENSE', c.key), r.code)}</tr>`).join('')).join('');
  const krw = mo.krw.map((r) => `<tr class="${r.firstOfCat ? 'first' : ''}"><td class="cat">${r.firstOfCat ? esc(r.catName) : ''}</td>
    <td>${lblInput(m, r.code, r.label)}</td><td class="num">${amtInput(m, r.code, r.invest, 'won')}</td><td class="num">${fmt.won(r.cumulative)}</td>
    <td class="num">${r.firstOfCat ? fmt.won(r.catTotal) : ''}</td></tr>`).join('');

  return pendingNote() + h + `<div class="cur jp"><h2 class="cur-head">🇯🇵 일본 · 엔화 (¥)</h2>
    <section class="card t-in" data-sum="${fmt.yen(mo.incomeTotal)}"><div class="card-head"><h2>수입</h2><span class="muted">JPY</span></div><div class="scroll-x"><table class="sheet">
      <thead><tr><th></th><th>수입항목</th><th class="num">수입액</th><th class="num">총액</th><th class="num">퍼센트</th><th></th></tr></thead>
      <tbody>${inc}</tbody><tfoot><tr><td colspan="3">합계</td><td class="num">${fmt.yen(mo.incomeTotal)}</td><td></td><td></td></tr></tfoot></table></div></section>
    <section class="card" data-sum="${fmt.yen(s.saving)}"><div class="card-head"><h2>엔화저축</h2><span class="muted">JPY</span></div><div class="scroll-x"><table class="sheet">
      <thead><tr><th></th><th>저축항목</th><th class="num">이번달투자액</th><th class="num">모인돈</th><th class="num">총저축액</th><th class="num">이달성장률</th></tr></thead>
      <tbody>${jpy}</tbody></table></div></section>
    <section class="card t-out" data-sum="${fmt.yen(s.spend)}"><div class="card-head"><h2>지출</h2><span class="muted">투자·저축과 용돈은 자동</span></div><div class="scroll-x"><table class="sheet">
      <thead><tr><th></th><th>지출항목</th><th class="num">지출액</th><th class="num">총액</th><th class="num">전달대비</th><th></th></tr></thead>
      <tbody>${exp}</tbody></table></div></section>
    ${debtCard(m, 'JPY')}
    </div><div class="cur kr"><h2 class="cur-head">🇰🇷 한국 · 원화 (₩)</h2>
    <section class="card" data-sum="${fmt.won(mo.krwDeposit)}"><div class="card-head"><h2>원화저축</h2><span class="muted">KRW</span></div><div class="scroll-x"><table class="sheet">
      <thead><tr><th></th><th>저축항목</th><th class="num">이번달투자액</th><th class="num">모인돈</th><th class="num">총저축액</th></tr></thead>
      <tbody>${krw}</tbody>
      <tfoot><tr><td colspan="3">이달입금 ${fmt.won(mo.krwDeposit)}</td><td class="num">총금액</td><td class="num">${fmt.won(mo.krwTotal)}</td></tr></tfoot></table></div></section>
    ${debtCard(m, 'KRW')}</div>`;
}

function tableRows(rows, money = fmt.num) {
  return rows.map((r) => `<tr><td>${esc(r.name)}</td>${r.months.map((v) => `<td class="num">${money(v)}</td>`).join('')}<td class="num"><b>${r.total == null ? '' : money(r.total)}</b></td></tr>`).join('');
}
/** 12달 표를 옆으로 밀지 않고 위아래로: 항목마다 총합 + 달별 칸(4열) */
function vRows(rows, money = fmt.num) {
  return rows.map((r) => `<div class="vrow"><div class="vrow-head"><b>${esc(r.name)}</b><b>${r.total == null ? '' : money(r.total)}</b></div>
    <div class="vgrid">${r.months.map((v, i) => `<div><small>${i + 1}월</small><span>${v == null || v === 0 ? '—' : money(v)}</span></div>`).join('')}</div></div>`).join('');
}
const monthHead = () => Array.from({ length: 12 }, (_, i) => `<th class="num">${i + 1}월</th>`).join('');

/** 퍼센트 동그라미 (달성률) — 12/1 후기: 종합표에 설명 없는 막대 3줄 대신 */
function ring(rate, title, sub) {
  const p = Math.max(0, Math.min(100, Math.round((rate || 0) * 100)));
  const done = (rate || 0) >= 1;
  return `<div class="ring-item"><div class="ring ${done ? 'done' : ''}" style="--p:${p}"><span>${rate == null ? '—' : fmt.pct(rate)}</span></div>
    <b>${esc(title)}</b>${sub ? `<small class="muted">${sub}</small>` : ''}</div>`;
}

const GOAL_LINK = '<a class="muted" href="/money.html?setup=1">목표 고치기 ›</a>';

function overviewHtml() {
  const o = S.data.overview, g = o.glance, cash = (a) => (a.key === 'KRW' ? fmt.won : fmt.yen);
  return `
  <section class="card"><div class="card-head"><h2>올해 한눈에</h2><span class="muted">${S.year}년 · 기준 월 ${o.baseMonth}월</span></div>
    <div class="stats">
      <div class="stat"><span>총수입</span><b>${fmt.yen(g.totalIncome)}</b></div><div class="stat"><span>생활지출</span><b>${fmt.yen(g.livingSpend)}</b></div>
      <div class="stat"><span>엔화저축</span><b>${fmt.yen(g.jpySaving)}</b></div><div class="stat"><span>저축률</span><b>${fmt.pct(g.savingRate)}</b></div>
      <div class="stat"><span>용돈 합계</span><b>${fmt.yen(g.allowanceTotal)}</b></div><div class="stat"><span>원화저축</span><b>${fmt.won(g.krwSaving)}</b></div>
    </div></section>
  <section class="card"><div class="card-head"><h2>자산</h2><span class="muted">${o.baseMonth}월 기준 · ${GOAL_LINK}</span></div><div class="scroll-x"><table class="sheet">
    <thead><tr><th></th><th class="num">목표</th><th class="num">현상황</th><th class="num">부족한거</th><th class="num">달성율</th><th class="num">월필요액</th></tr></thead>
    <tbody>${o.assets.map((a) => `<tr><td>${esc(a.name)}</td><td class="num">${cash(a)(a.target)}</td><td class="num">${cash(a)(a.current)}</td>
      <td class="num">${cash(a)(a.shortfall)}</td><td class="num">${fmt.pct(a.rate)}</td><td class="num">${cash(a)(a.monthlyNeed)}</td></tr>`).join('')}</tbody></table></div>
    <div class="rings">${o.assets.map((a) => ring(a.rate, a.name, `${cash(a)(a.current)} / ${cash(a)(a.target)}`)).join('')}</div></section>
  <section class="card t-out"><div class="card-head"><h2>지출</h2><span class="muted">JPY</span></div>${vRows(o.expense)}</section>
  <section class="card t-in"><div class="card-head"><h2>수입</h2><span class="muted">JPY</span></div>${vRows(o.income)}</section>
  <div class="grid2">
    <section class="card"><div class="card-head"><h2>분기성장률</h2></div><div class="scroll-x"><table class="sheet">
      <thead><tr><th></th><th class="num">모은돈</th><th class="num">성장률</th><th class="num">달성율</th><th class="num">목표</th></tr></thead>
      <tbody>${o.quarters.map((q) => `<tr class="${q.growth == null ? '' : q.growth > 0 ? 'is-good' : 'is-bad'}"><td>${esc(q.name)}</td><td class="num">${fmt.yen(q.saved)}</td><td class="num">${growthCell(q.growth)}</td>
        <td class="num">${fmt.pct(q.rate)}</td><td class="num">${fmt.yen(q.target)}</td></tr>`).join('')}</tbody></table></div></section>
    <section class="card"><div class="card-head"><h2>원화저축🇰🇷</h2><span class="muted">${o.baseMonth}월 기준</span></div><table class="sheet">
      <thead><tr><th></th><th>저축항목</th><th class="num">모인돈</th><th class="num">총저축액</th></tr></thead>
      <tbody><tr class="first"><td class="cat">현금💴</td><td>입출금통장</td><td class="num">${fmt.won(o.krw.kakao)}</td><td class="num">${fmt.won(o.krw.kakao)}</td></tr>
      <tr class="first"><td class="cat">적금🪎</td><td>적금A</td><td class="num">${fmt.won(o.krw.youth)}</td><td class="num">${fmt.won(o.krw.savingsTotal)}</td></tr>
      <tr><td></td><td>적금B</td><td class="num">${fmt.won(o.krw.housing)}</td><td></td></tr></tbody></table></section>
  </div>`;
}

function settingsHtml() {
  const o = S.data.overview, goals = S.data.goals || {}, ca = S.data.carryAmount || {}, cp = S.data.carryPct || {};
  const goalField = (k, t) => `<label class="field">${t}<input class="amt" style="max-width:none" inputmode="numeric" data-goal="${k}" value="${fmt.num(goals[k] || 0)}"></label>`;
  return `
  <section class="card"><div class="card-head"><h2>설정</h2></div><div class="fields">
    <label class="field">빠듯 기준 (¥)<input class="amt" style="max-width:none" inputmode="numeric" id="tight" value="${fmt.num(o.tightThreshold)}"></label></div></section>
  <section class="card"><div class="card-head"><h2>연간 자산 목표</h2></div><div class="fields">${goalField('CASH', '🇯🇵엔화현금')}${goalField('STOCK', '🇯🇵주식💹')}${goalField('GOLD', '🇯🇵금🪎')}${goalField('KRW', '🇰🇷원화 모인돈 (₩)')}</div></section>
  <section class="card"><div class="card-head"><h2>분기 저축 목표</h2></div><div class="fields">${goalField('Q1', '1분기')}${goalField('Q2', '2분기')}${goalField('Q3', '3분기')}${goalField('Q4', '4분기')}</div></section>
  <section class="card"><div class="card-head"><h2>연초 이월값</h2></div>
    <div class="fields">${CARRY_LABELS.map(([k, t, c]) => `<label class="field">${t}${c === 'won' ? ' (₩)' : ' (¥)'}
      <input class="amt" style="max-width:none" inputmode="numeric" data-carry="${k}" value="${fmt.num(ca[k] || 0)}"></label>`).join('')}</div>
    <details style="margin-top:10px"><summary>고정 퍼센트 (비우면 계산)</summary>
      <div class="fields" style="margin-top:8px">${PCT_LABELS.map(([k, t]) => `<label class="field">${t} (%)
        <input inputmode="decimal" data-pct="${k}" value="${cp[k] == null ? '' : +(cp[k] * 100).toFixed(4)}" placeholder="계산"></label>`).join('')}</div></details></section>`;
}

async function saved(ok) {
  if (ok) await load();
  else {
    S.pending = (await sync.all()).filter((p) => p.kind.startsWith('money_') && p.data && Number(p.data.year) === S.year); render();
    toast('📱 폰에 저장했어요. 맥에 연결되면 자동으로 올라가요');
  }
}

function bindCommon(v) {
  v.querySelectorAll('input.amt').forEach((el) => {
    el.addEventListener('focus', () => el.select());
    el.addEventListener('keydown', (e) => { if (e.key === 'Enter') el.blur(); });
  });
  const setting = async () => saved(await sync.save('money_setting', String(S.year), {
    year: S.year, base_month: baseMonth(), tight_threshold: parseAmt(document.getElementById('tight').value) }));
  document.getElementById('tight')?.addEventListener('change', setting);
  v.querySelectorAll('[data-goal]').forEach((el) => el.addEventListener('change', async () => {
    saved(await sync.save('money_goal', `${S.year}-${el.dataset.goal}`, { year: S.year, gkey: el.dataset.goal, target: parseAmt(el.value) }));
  }));
  v.querySelectorAll('[data-carry]').forEach((el) => el.addEventListener('change', async () => {
    const k = el.dataset.carry;
    saved(await sync.save('money_carryover', `${S.year}-${k}`, { year: S.year, ckey: k, amount: parseAmt(el.value), pct: null }));
  }));
}

function bind() {
  const v = document.getElementById('view');
  const m = S.view.startsWith('m') ? Number(S.view.slice(1)) : null;
  bindCommon(v);
  if (m) {
    v.querySelectorAll('input[data-code]').forEach((el) => el.addEventListener('change', async () => {
      const code = el.dataset.code;
      const amount = parseAmt(el.value);
      const lbl = v.querySelector(`[data-label="${code}"]`);
      saved(await sync.save('money_entry', entryId(S.year, m, code), { year: S.year, month: m, code, label: lbl ? lbl.value : null, amount }));
    }));
    v.querySelectorAll('input[data-label]').forEach((el) => el.addEventListener('change', async () => {
      const code = el.dataset.label;
      const amt = v.querySelector(`[data-code="${code}"]`);
      saved(await sync.save('money_entry', entryId(S.year, m, code), { year: S.year, month: m, code, label: el.value.trim() || '-', amount: parseAmt(amt.value) }));
    }));
  }
  v.querySelectorAll('[data-pct]').forEach((el) => el.addEventListener('change', async () => {
    const k = el.dataset.pct;
    const val = el.value.trim() === '' ? null : Number(el.value) / 100;
    if (val === null) saved(await sync.remove('money_carryover', `${S.year}-${k}`, { year: S.year, ckey: k, amount: null, pct: null }));
    else saved(await sync.save('money_carryover', `${S.year}-${k}`, { year: S.year, ckey: k, amount: null, pct: val }));
  }));
}

// ═════════ 2026 양식 ═════════
const rowById = (id) => S.data.rows.find((r) => r.id === id);
const pendRow = (id) => S.pending.find((p) => p.kind === 'money_row' && p.id === id);

function in26(id, field, value, cur = 'yen', extraCls = '') {
  const p = id && pendRow(id);
  const v = p ? (field === 'amount' ? p.data.amount : field === 'qty' ? p.data.qty : p.data.total) : value;
  return `<input class="amt ${p ? 'dirty' : ''} ${extraCls}" inputmode="decimal" data-key="${field}-${id}" data-row="${id || ''}" data-field="${field}"
    value="${v == null ? '' : field === 'qty' ? v : fmt.num(v)}">`;
}
function lb26(id, label) {
  const p = id && pendRow(id);
  return `<input class="lbl" data-key="lb-${id}" data-row="${id || ''}" data-field="label" value="${esc(p ? p.data.label : label)}">`;
}
const del26 = (id) => (id ? `<button class="icon-btn" data-del-row="${id}" title="삭제">✕</button>` : '');
const add26 = (m, tbl, cat, text = '+ 추가') => `<button class="add-row" data-add="${tbl}|${cat}|${m}">${text}</button>`;

const THANKS = '마음의 빚';   // 안 갚아도 되지만 드리고 싶은 돈 · 받은 고마운 돈: 기록만 하고 갚을 돈·총자산에 안 넣음 (서버 MoneyService.THANKS)
const DEBT_CATS = ['가족', '친구', '은행·대출', '카드', '기타', THANKS];

/** 금액 칸: 숫자만 받고 쉼표 넣기 (마이너스는 맨 앞 하나만) — 12/1 후기 */
function moneyText(v) {
  const neg = /^\s*-/.test(v);
  const d = String(v).replace(/[^0-9]/g, '').slice(0, 10);   // 열 자리까지
  return d ? (neg ? '-' : '') + Number(d).toLocaleString('ja-JP') : (neg ? '-' : '');
}
document.addEventListener('input', (e) => {
  const el = e.target;
  if (!(el instanceof HTMLInputElement)) return;
  if (!(el.classList.contains('num-in') || (el.classList.contains('amt') && el.dataset.field !== 'qty'))) return;
  const before = el.value, pos = el.selectionStart ?? before.length;
  const digitsBefore = before.slice(0, pos).replace(/[^0-9-]/g, '').length;
  el.value = moneyText(before);
  // 커서는 같은 숫자 뒤에 두기
  let n = 0, i = 0;
  while (i < el.value.length && n < digitsBefore) { if (/[0-9-]/.test(el.value[i])) n++; i++; }
  try { el.setSelectionRange(i, i); } catch (_) {}
  // 칸을 벗어나지 않고 화면을 닫아도 저장되게: 입력이 1초 멈추면 저장 (12/1: 폰에서 1만 엔 넣었는데 0 으로 남음)
  clearTimeout(el._saveT);
  el._saveT = setTimeout(() => el.dispatchEvent(new Event('change', { bubbles: true })), 1000);
});

/** 부채 카드: 달을 넘겨도 이어짐 (money_debt · 그 달 갚은 돈 money_debt_pay). 2026·2027 공통 (12/1 후기) */
function debtCard(m, cur) {
  const all = ((S.data.debts || {})[m] || []).filter((d) => (d.currency === 'KRW' ? 'KRW' : 'JPY') === cur);
  const list = all.filter((d) => d.category !== THANKS), thanks = all.filter((d) => d.category === THANKS);
  const money = (v) => (cur === 'KRW' ? fmt.won(v) : fmt.yen(v));
  const ym = `${S.year}-${String(m).padStart(2, '0')}`;
  return `<section class="card" data-sum="${money(list.reduce((a, d) => a + d.remain, 0))}"><div class="card-head"><h2>부채</h2><button class="add-row" data-debt-open="${cur}">+ 추가</button></div>
    <form class="inline debt-form" data-debt-form="${cur}|${ym}" hidden><div class="fields">
      <label class="field">누구에게<input name="name" required maxlength="50" placeholder="예: 가족"></label>
      <label class="field">분류<select name="category">${DEBT_CATS.map((c) => `<option>${c}</option>`).join('')}</select></label>
      <label class="field">메모<input name="memo" maxlength="200" placeholder="예: 25년 2월"></label>
      <label class="field">금액 (${cur === 'KRW' ? '₩' : '¥'})<input name="total" class="num-in" inputmode="numeric" required placeholder="0"></label>
    </div><div class="row-actions"><button class="btn">추가</button></div></form>
    ${list.length ? `<table class="sheet"><thead><tr><th></th><th>항목</th><th class="num">이달 전 남은 돈</th><th class="num">이달 갚은 돈</th><th class="num">남은 돈</th><th></th></tr></thead><tbody>
    ${list.map((d) => `<tr><td class="cat">${esc(d.category || '')}</td><td>${esc(d.name)}</td><td class="num">${money(d.before)}</td>
      <td class="num"><input class="amt" inputmode="numeric" data-debt-pay="${esc(d.payId)}" data-debt="${esc(d.id)}" data-month="${d.month}" value="${d.pay ? fmt.num(d.pay) : ''}" aria-label="${esc(d.name)} 이달 갚은 돈"></td>
      <td class="num">${d.remain <= 0 ? '<span class="up">✅ 다 갚음</span>' : money(d.remain)}</td><td><button class="icon-btn" data-debt-del="${esc(d.id)}" aria-label="지우기">✕</button></td></tr>`).join('')}</tbody>
    <tfoot><tr><td colspan="4">남은 돈 합계</td><td class="num">${money(list.reduce((a, d) => a + d.remain, 0))}</td><td></td></tr></tfoot></table>`
      : '<p class="muted" style="margin:4px 0 0">부채 없음</p>'}
    ${thanks.length ? `<details style="margin-top:10px"><summary><b>💝 마음의 빚</b> · ${money(thanks.reduce((a, d) => a + d.remain, 0))} <span class="muted">갚을 돈·총자산에 안 넣음</span></summary>
      <table class="sheet" style="margin-top:8px"><thead><tr><th>누가 · 무엇</th><th class="num">받은 돈</th><th class="num">이달 드린 돈</th><th class="num">남은 마음</th><th></th></tr></thead><tbody>
      ${thanks.map((d) => `<tr><td>${esc(d.name)}${d.memo ? `<br><small class="muted">${esc(d.memo)}</small>` : ''}</td><td class="num">${money(d.total)}</td>
        <td class="num"><input class="amt" inputmode="numeric" data-debt-pay="${esc(d.payId)}" data-debt="${esc(d.id)}" data-month="${d.month}" value="${d.pay ? fmt.num(d.pay) : ''}" aria-label="${esc(d.name)} 이달 드린 돈"></td>
        <td class="num">${d.remain <= 0 ? '💝' : money(d.remain)}</td><td><button class="icon-btn" data-debt-del="${esc(d.id)}" aria-label="지우기">✕</button></td></tr>`).join('')}</tbody></table></details>` : ''}</section>`;
}

/** 한 달 화면을 엔화/원화로 나눠 보기 (12/1 후기: 너무 길어서) */
function curToggle() {
  const c = S.cur || 'jp';
  return `<div class="seg cur-toggle">${[['jp', '🇯🇵 엔화'], ['kr', '🇰🇷 원화']].map(([k, t]) => `<button class="${c === k ? 'on' : ''}" data-cur="${k}">${t}</button>`).join('')}</div>`;
}

function bindDebts(v) {
  v.querySelectorAll('[data-debt-open]').forEach((b) => (b.onclick = () => {
    const f = b.closest('section').querySelector('[data-debt-form]'); f.hidden = !f.hidden; if (!f.hidden) f.querySelector('input').focus();
  }));
  v.querySelectorAll('[data-debt-form]').forEach((f) => (f.onsubmit = async (e) => {
    e.preventDefault();
    const [cur, ym] = f.dataset.debtForm.split('|');
    const d = formData(f), total = parseAmt(d.total);
    if (!d.name.trim() || !total) return;
    saved(await sync.save('money_debt', uuid(), { name: d.name.trim(), category: d.category, currency: cur, total, start_month: ym, sort: 0, memo: (d.memo || '').trim() || null })); load();
  }));
  v.querySelectorAll('[data-debt-pay]').forEach((i) => (i.onchange = async () => {
    saved(await sync.save('money_debt_pay', i.dataset.debtPay, { month: i.dataset.month, debt_id: i.dataset.debt, amount: parseAmt(i.value) || 0 })); load();
  }));
  v.querySelectorAll('[data-debt-del]').forEach((b) => (b.onclick = async () => {
    if (!confirm('이 부채를 지울까요? (갚은 기록도 함께 안 보여요)')) return;
    saved(await sync.save('money_debt', b.dataset.debtDel, { name: '-', category: null, currency: 'JPY', total: 0, start_month: '2000-01', sort: 0, memo: null }, true)); load();
  }));
  v.querySelectorAll('[data-add27]').forEach((b) => (b.onclick = async () => {
    const [section, cat] = b.dataset.add27.split('|');
    const label = prompt('항목 이름 (올해부터 다음 해에도 이어져요)'); if (!label || !label.trim()) return;
    const code = 'U_' + uuid().replace(/-/g, '').slice(0, 10);
    saved(await sync.save('money_item', code, { year: S.year, section, cat_key: cat, label: label.trim(), sort: Date.now() % 100000 })); load();
  }));
  v.querySelectorAll('[data-del27]').forEach((b) => (b.onclick = async () => {
    const code = b.dataset.del27;
    if (!confirm('이 항목을 지울까요? (올해 모든 달에서 빠져요)')) return;
    // 지운 해부터 안 보이게 (그 전 해들은 그대로 남음)
    const it = (S.data.userItems || []).find((x) => x.id === code); if (!it) return;
    saved(await sync.save('money_item', code, { year: it.year, section: it.section, cat_key: it.cat_key, label: it.label, end_year: S.year - 1, sort: it.sort })); load();
  }));
  // button 만: 2027 금액 칸에도 data-cur(yen/won) 이 있어서, 칸을 누르면 엔화/원화 나눠 보기가 풀렸음 (12/7 점검)
  v.querySelectorAll('button[data-cur]').forEach((b) => (b.onclick = () => {
    S.cur = b.dataset.cur; try { localStorage.setItem('ledger-cur', S.cur); } catch (_) {}
    v.dataset.cur = S.cur; v.querySelectorAll('button[data-cur]').forEach((x) => x.classList.toggle('on', x === b));
    fitLabels(v);
  }));
}

function freeRows(m, cats, tbl, cur, opts = {}) {
  return cats.map((c) => {
    const lines = c.lines.length ? c.lines : [];
    const canAdd = !(lines.length && lines.every((l) => l.auto));
    // 분류 칸 안에 이름 + 오른쪽에 '+ 추가' (12/1 후기: 추가 버튼이 따로 한 줄을 차지했음)
    const addBtn = canAdd ? add26(m, tbl, opts.catKey ? opts.catKey(c) : c.key) : '';
    const head = (i) => (i === 0 ? `<span class="cat-in"><span>${esc(c.name)}</span>${addBtn}</span>` : '');
    const t = opts.tone ? toneByChange(c.change, c.key) : '';
    const body = lines.map((l, i) => `<tr class="${i === 0 ? 'first' : ''} ${t}"><td class="cat">${head(i)}</td>
      <td>${l.auto ? `<span class="auto">${esc(l.label)}</span>` : lb26(l.id, l.label)}</td>
      <td class="num">${l.auto ? `<span class="${l.amount < 0 ? 'down' : ''}">${cur === 'won' ? fmt.won(l.amount) : fmt.yen(l.amount)}</span> <span class="muted">자동</span>` : in26(l.id, 'amount', l.amount, cur)}</td>
      <td class="num">${i === lines.length - 1 ? (cur === 'won' ? fmt.won(c.total) : fmt.yen(c.total)) : ''}</td>
      ${opts.rate ? `<td class="num">${i === lines.length - 1 ? fmt.pct(c.rate) : ''}</td>` : ''}<td class="end">${i === 0 && addBtn ? `<span class="add-desk">${addBtn}</span>` : ''}${l.auto ? '' : del26(l.id)}</td></tr>`).join('');
    return body + (lines.length ? '' : `<tr class="first"><td class="cat">${head(0)}</td><td colspan="${opts.rate ? 4 : 3}" class="muted">—</td><td class="end"><span class="add-desk">${addBtn}</span></td></tr>`);
  }).join('');
}

/** 맥에 아직 못 보낸(폰에만 있는) 새 칸·지운 칸을 이 달 표에 바로 겹쳐 보여 준다.
 *  (예전에는 맥에 닿아야 새 항목이 보여서 '입력이 안 된다'고 느꼈음) 합계는 맥에 올라가면 다시 계산 */
function withPending(mo, m) {
  const rows = S.pending.filter((p) => p.kind === 'money_row' && p.data && Number(p.data.month) === m);
  if (!rows.length) return mo;
  const c = JSON.parse(JSON.stringify(mo));
  const gone = new Set(rows.filter((p) => p.deleted).map((p) => p.id));
  const strip = (cats) => cats.forEach((k) => (k.lines = k.lines.filter((l) => !gone.has(l.id))));
  strip(c.income); strip(c.jpyExp); strip(c.krw);
  c.assets = c.assets.filter((a) => !gone.has(a.id));
  c.debts = c.debts.filter((d) => !gone.has(d.id));
  for (const p of rows) {
    if (p.deleted || rowById(p.id)) continue;   // 이미 맥에 있는 칸은 in26/lb26 가 대기 값을 보여 줌
    const d = p.data;
    const line = { id: p.id, label: d.label, amount: d.amount || 0, qty: d.qty, total: d.total, auto: false };
    const cats = d.tbl === 'INCOME' ? c.income : d.tbl === 'JPY_EXP' ? c.jpyExp : d.tbl === 'KRW' ? c.krw : null;
    if (cats) {
      let cat = cats.find((k) => k.key === d.cat);
      if (!cat) cats.push((cat = { key: d.cat, name: d.cat, lines: [], total: 0 }));
      cat.lines.push(line);
    } else if (d.tbl === 'ASSET') c.assets.push({ ...line, label: (d.cat ? d.cat + '|' : '') + d.label });
    else if (d.tbl === 'DEBT') c.debts.push({ id: p.id, label: d.label, amount: d.amount || 0, repaid: d.qty || 0, remain: (d.amount || 0) - (d.qty || 0), yen: d.cat === 'DEBT_JPY' });
  }
  return c;
}

function pendingNote() {
  const n = S.pending.length;
  if (!n) return '';
  return `<div class="pending-note">📱 이 폰에만 저장된 기록 ${n}건 — 표에는 바로 보이고, 맥에 연결되면 자동으로 올라가서 합계가 다시 계산돼요.</div>`;
}

function month26(m) {
  const mo = withPending(S.data.months[m - 1], m);
  const p = m > 1 ? S.data.months[m - 2].summary : null;
  const s = mo.summary;
  let h = '';

  // 이달 저축 + 지금까지 모인 돈(저금 누적)을 용돈 옆에 (후기 12/1)
  const pm = m > 1 ? S.data.months[m - 2] : null;
  // 순서: 수입·생활비 / 이달 저축·모인 돈 / 용돈·예상외 지출 (폰에서 두 칸씩 짝이 맞게 · 12/1 후기)
  h += summaryCards([['수입', s.income, p?.income, 'more-good'], ['생활비', s.life, p?.life, 'more-bad'], ['이달 저축', s.save, p?.save, 'more-good'],
    ['모인 돈', mo.saveTotal, pm?.saveTotal, 'more-good'], ['용돈', s.allowance, p?.allowance, 'more-bad'], ['예상외 지출', s.extra, p?.extra, 'more-bad']], s.status) + legend + curToggle();

  const income = freeRows(m, mo.income, 'INCOME', 'yen', { catKey: (c) => c.key });
  const jexp = freeRows(m, mo.jpyExp, 'JPY_EXP', 'yen', { rate: true, tone: true });
  const saveRow = (l, i) => {
    const won = i >= 2;
    const id = l.id || `${S.year}-${pad(m)}-SAVE-${l.slot}`;
    return `<tr class="${i === 0 || i === 2 ? 'first' : ''}"><td>${lb26(id, l.label)}</td>
      <td class="num">${in26(id, 'amount', l.amount, won ? 'won' : 'yen')}</td><td class="num">${won ? fmt.won(l.cumulative) : fmt.yen(l.cumulative)}</td></tr>`;
  };
  const save = mo.save.map(saveRow).filter((_, i) => i < 2).join('');
  const saveWon = mo.save.map(saveRow).filter((_, i) => i >= 2).join('');
  // 원화: 수입(IN)과 지출(OUT)을 다른 카드로 (예전엔 '지출' 카드 안에 수입이 섞여 있었음)
  const krwIn = freeRows(m, mo.krw.filter((c) => c.key === 'IN'), 'KRW', 'won');
  const krwOut = freeRows(m, mo.krw.filter((c) => c.key !== 'IN'), 'KRW', 'won');
  const assets = mo.assets.map((a) => {
    const [cat, label] = a.label.includes('|') ? a.label.split('|') : ['', a.label];
    return `<tr><td class="cat">${esc(cat)}</td><td>${lb26(a.id, label)}</td><td class="num">${in26(a.id, 'amount', a.amount, 'won')}</td>
      <td class="num">${in26(a.id, 'qty', a.qty)}</td><td class="num">${in26(a.id, 'total', a.total, 'won')}</td><td>${del26(a.id)}</td></tr>`;
  }).join('');
  const debtRow = (d) => { const u = d.yen ? 'yen' : 'won';
    return `<tr><td>${lb26(d.id, d.label)}</td><td class="num">${in26(d.id, 'amount', d.amount, u)}</td>
    <td class="num">${in26(d.id, 'qty', d.repaid, u)}</td><td class="num">${fmt[u](d.remain)}</td><td>${del26(d.id)}</td></tr>`; };
  const debts = mo.debts.filter((d) => !d.yen).map(debtRow).join('');

  // 엔화 따로 · 원화 따로 (위아래로, 옆으로 밀지 않게)
  return pendingNote() + h + `<div class="cur jp"><h2 class="cur-head">🇯🇵 일본 · 엔화 (¥)</h2>
    <section class="card t-in" data-sum="${fmt.yen(mo.incomeTotal)}"><div class="card-head"><h2>수입</h2></div><table class="sheet">
      <thead><tr><th></th><th>수입항목</th><th class="num">수입금</th><th class="num">항목총액</th><th></th></tr></thead><tbody>${income}</tbody>
      <tfoot><tr><td colspan="3">총금액</td><td class="num">${fmt.yen(mo.incomeTotal)}</td><td></td></tr></tfoot></table></section>
    ${debtCard(m, 'JPY')}
    <section class="card" data-sum="${fmt.yen(mo.monthSave)}"><div class="card-head"><h2>저금</h2></div><table class="sheet">
      <thead><tr><th>저금항목</th><th class="num">저금액</th><th class="num">모인돈</th></tr></thead><tbody>${save}</tbody>
      <tfoot><tr><td>이달 저축액</td><td class="num">${fmt.yen(mo.monthSave)}</td><td class="num">${fmt.yen(mo.saveTotal)}</td></tr></tfoot></table></section>
    <section class="card t-out" data-sum="${fmt.yen(s.life + s.extra)}"><div class="card-head"><h2>지출</h2><span class="muted">저축·용돈은 자동</span></div><table class="sheet">
      <thead><tr><th></th><th>지출항목</th><th class="num">지출금액</th><th class="num">총금액</th><th class="num">지출률</th><th></th></tr></thead><tbody>${jexp}</tbody></table></section>
    </div><div class="cur kr"><h2 class="cur-head">🇰🇷 한국 · 원화 (₩)</h2>
    <section class="card" data-sum="${fmt.won(mo.save.slice(2).reduce((a, l) => a + (l.amount || 0), 0))}"><div class="card-head"><h2>적금</h2></div><table class="sheet">
      <thead><tr><th>적금항목</th><th class="num">이달</th><th class="num">모인돈</th></tr></thead><tbody>${saveWon}</tbody>
      <tfoot><tr><td colspan="2">원화 적금 합계</td><td class="num">${fmt.won(mo.krwSaveTotal)}</td></tr></tfoot></table></section>
    <section class="card t-in" data-sum="${fmt.won(mo.krwIn)}"><div class="card-head"><h2>수입</h2></div><table class="sheet">
      <thead><tr><th></th><th>항목</th><th class="num">금액</th><th class="num">총액</th><th></th></tr></thead><tbody>${krwIn}</tbody>
      <tfoot><tr><td colspan="3">수입 합계</td><td class="num">${fmt.won(mo.krwIn)}</td><td></td></tr></tfoot></table></section>
    <section class="card t-out" data-sum="${fmt.won(mo.krwOut)}"><div class="card-head"><h2>지출</h2><span class="muted">적금은 자동</span></div><table class="sheet">
      <thead><tr><th></th><th>항목</th><th class="num">금액</th><th class="num">총액</th><th></th></tr></thead><tbody>${krwOut}</tbody>
      <tfoot><tr><td colspan="3">지출 합계</td><td class="num">${fmt.won(mo.krwOut)}</td><td></td></tr></tfoot></table></section>
    <section class="card"><div class="card-head"><h2>자산</h2>${add26(m, 'ASSET', '투자')}</div><table class="sheet">
      <thead><tr><th></th><th>항목</th><th class="num">이달 입금액</th><th class="num">보유량</th><th class="num">총합</th><th></th></tr></thead>
      <tbody>${assets}</tbody></table></section>
    ${debts ? `<section class="card"><div class="card-head"><h2>부채 (예전 표)</h2><span class="muted">남은금 = 금액 − 반환액</span></div><table class="sheet">
      <thead><tr><th>항목</th><th class="num">금액</th><th class="num">반환액</th><th class="num">남은금</th><th></th></tr></thead>
      <tbody>${debts}</tbody>
      <tfoot><tr><td colspan="3">총액</td><td class="num">${fmt.won(mo.debtRemain)}</td><td></td></tr></tfoot></table></section>` : ''}
    ${debtCard(m, 'KRW')}</div>`;
}

function overview26() {
  const y = S.data;
  return `
  <section class="card"><div class="card-head"><h2>올해자산목표</h2><span class="muted">${S.year}년 · ${GOAL_LINK}</span></div>
    <div class="rings">${y.goals.map((g) => ring(g.rate, g.name, `${g.key === 'KRW' ? fmt.won(g.current) : fmt.yen(g.current)} / ${g.key === 'KRW' ? fmt.won(g.target) : fmt.yen(g.target)}`)).join('')}</div></section>
  <section class="card"><div class="card-head"><h2>지출표</h2><span class="muted">JPY</span></div>${vRows(y.expense)}</section>
  <section class="card"><div class="card-head"><h2>￥총합표</h2><span class="muted">원화변동 = 원화적금 + 현금 자산</span></div>${vRows(y.totals)}</section>
  ${y.social.length ? `<section class="card"><details><summary><b>모임비</b> · 원화 ${fmt.won(y.socialKrw)} / 엔화 ${fmt.yen(y.socialJpy)}</summary>
    <table class="sheet" style="margin-top:8px"><thead><tr><th>월</th><th class="num">원화</th><th class="num">엔화</th></tr></thead>
    <tbody>${y.social.map((l) => `<tr><td>${l.month}월</td><td class="num">${fmt.won(l.krw)}</td><td class="num">${fmt.yen(l.jpy)}</td></tr>`).join('')}</tbody></table></details></section>` : ''}`;
}

function settings26() {
  const y = S.data, g = y.goalTargets || {}, ca = y.carryAmount || {};
  const goalField = (k, t) => `<label class="field">${t}<input class="amt" style="max-width:none" inputmode="numeric" data-goal="${k}" value="${fmt.num(g[k] || 0)}"></label>`;
  return `

  <section class="card"><div class="card-head"><h2>설정</h2></div><div class="fields">
    <label class="field">빠듯 기준 (¥)<input class="amt" style="max-width:none" inputmode="numeric" id="tight" value="${fmt.num(y.tightThreshold)}"></label></div></section>
  <section class="card"><div class="card-head"><h2>올해 목표</h2></div><div class="fields">${goalField('INCOME', '수입 (¥)')}${goalField('SAVE', '저금 (¥)')}${goalField('KRW', '원화 모인돈 (₩)')}${goalField('JPY', '엔화 모인돈 (¥)')}</div></section>
  <section class="card"><div class="card-head"><h2>연초 이월값</h2></div><div class="fields">${CARRY26.map(([k, t]) => `<label class="field">${t}
    <input class="amt" style="max-width:none" inputmode="numeric" data-carry="${k}" value="${fmt.num(ca[k] || 0)}"></label>`).join('')}</div></section>`;
}

function rowData(id, m) {
  const r = rowById(id);
  if (r) return { year: S.year, month: r.month, tbl: r.tbl, cat: r.cat, label: r.label, amount: r.amount, qty: r.qty, total: r.total, sort: r.sort };
  const pr = pendRow(id);   // 폰에만 있는(아직 맥에 안 올라간) 새 칸
  if (pr && pr.data.tbl) return { ...pr.data };
  // 저금 칸이 아직 없을 때 (예: 새 달)
  const slot = id.split('-SAVE-')[1];
  return { year: S.year, month: m, tbl: 'SAVE', cat: slot, label: null, amount: 0, qty: null, total: null, sort: 0 };
}

function bind26() {
  const v = document.getElementById('view');
  const m = S.view.startsWith('m') ? Number(S.view.slice(1)) : null;
  bindCommon(v);
  if (!m) return;
  v.querySelectorAll('input[data-row]').forEach((el) => el.addEventListener('change', async () => {
    const id = el.dataset.row, f = el.dataset.field;
    const d = { ...rowData(id, m), ...(pendRow(id)?.data || {}) };
    if (f === 'label') d.label = el.value.trim() || '-';
    else if (f === 'qty') d.qty = el.value.trim() === '' ? null : Number(el.value.replace(/,/g, ''));
    else if (f === 'total') d.total = el.value.trim() === '' ? null : parseAmt(el.value);
    else d.amount = parseAmt(el.value);
    if (d.tbl === 'SAVE' && !d.label) d.label = ({ S_SAVE1: '생활안전금', S_SAVE2: '현금', S_YOUTH: '적금A', S_HOUSING: '적금B' })[d.cat];
    saved(await sync.save('money_row', id, d));
  }));
  v.querySelectorAll('[data-add]').forEach((b) => (b.onclick = async () => {
    const [tbl, cat, mm] = b.dataset.add.split('|');
    const label = prompt('항목 이름', tbl === 'DEBT' ? '빌린 곳' : '');
    if (label == null) return;
    const sort = Math.max(0, ...S.data.rows.map((r) => r.sort)) + 1;
    saved(await sync.save('money_row', uuid(), { year: S.year, month: Number(mm), tbl, cat, label: label.trim() || '-', amount: 0, qty: null, total: null, sort }));
  }));
  v.querySelectorAll('[data-del-row]').forEach((b) => (b.onclick = async () => {
    const id = b.dataset.delRow, d = rowData(id, m);
    if (!confirm(`'${d.label}' 항목을 지울까요?`)) return;
    saved(await sync.remove('money_row', id, d));
  }));
}

if (SETUP) { document.getElementById('ledger-title').textContent = '가계부 설정 · 목표'; }
// 폴더 저장·메일은 맥에서만 (12/8 후기)
if (!SETUP && ON_MAC) ['save-folder', 'mail'].forEach((id) => (document.getElementById(id).hidden = false));
if (!SETUP) document.body.classList.add('money-page');   // 앱 안에서는 '내 돈' 칸 숨김 (CSS)
loadYears().then(load);
