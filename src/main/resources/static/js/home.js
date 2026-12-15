// Alfred 첫 화면 (맥 앱 · 브라우저): 날짜·남은 날·D-day · 하루 4가지 · 하루 용돈 · 이번 달 가계부
const WEEK = '일월화수목금토';
const HAB = [['smoke', '🚭', '금연'], ['drink', '🍺', '금주'], ['saving', '💰', '절약'], ['bjj', '🥋', '주짓수']];
let D = null;

async function load() {
  D = await api.get('/api/home');
  const t = new Date(D.today + 'T00:00:00');
  const hb = D.habits || { items: {} };
  const dark = (() => { const h = new Date().getHours(); return h >= 17 || h < 5; })();

  const chips = [
    hb.smokeDays != null ? ['🚭 금연', `${hb.smokeDays}일째`] : null,
    hb.drinkDays != null ? ['🍺 금주', `${hb.drinkDays}일째`] : null,
    ...D.ddays.map((x) => [x.repeat_type === 'PAY15' ? '💴 ' + x.title : x.title, x.dday, x.source === 'dday' ? x.id : null]),
  ].filter(Boolean);
  const day = document.getElementById('day');
  day.className = 'day-card ' + (dark ? 'night' : new Date().getHours() < 11 ? 'morning' : 'noon');
  day.innerHTML = `<div class="date">${t.getMonth() + 1}월 ${t.getDate()}일 ${WEEK[t.getDay()]}요일</div>
    <div class="left">올해 남은 날 ${D.body.yearDaysLeft}일</div>
    <div class="dchips">${chips.map(([a, b, id]) => `<div class="dchip">${id ? `<button class="x" data-del="${esc(id)}" aria-label="지우기">✕</button>` : ''}<span>${esc(a)}</span><b>${esc(b)}</b></div>`).join('')}
      <button class="dchip add" id="add-dday" aria-label="D-day 추가">＋</button></div>
    <div class="mark">AL</div>`;

  document.getElementById('habits').innerHTML = HAB.map(([k, i, n]) => `<a href="/today.html" class="${hb.items[k] ? 'on' : ''}" title="${n}">${i}</a>`).join('');

  const w = D.wallet || {}, b = w.budget, wk = w.week;
  const max = wk ? Math.max(1, ...wk.days.map((x) => x.spend), b ? b.daily : 0) : 1;
  const cls = (g) => (g?.startsWith('🌟') || g?.startsWith('🟢') ? 'st-good' : g?.startsWith('🟡') ? 'st-warn' : g ? 'st-bad' : '');
  document.getElementById('wallet').innerHTML = `<div class="money-hero">
    <div class="label"><span class="dot-st ${b ? cls(b.grade) : ''}"></span>하루 용돈${b ? `<span class="muted" style="margin-left:auto">/ ${fmt.yen(b.daily)}</span>` : ''}</div>
    <div class="big ${b && b.daily - b.spend < 0 ? 'neg' : ''}">${b ? fmt.yen(b.daily - b.spend) : '¥ —'}</div>
    ${wk ? `<div class="week-left"><span class="muted">이번 주</span><b class="${wk.budget - wk.spend < 0 ? 'neg' : ''}">${fmt.yen(wk.budget - wk.spend)}</b></div>
      <div class="week-bars">${wk.days.map((x) => `<div class="wb ${x.today ? 'today' : ''} ${x.future ? 'future' : ''}"><i style="height:${Math.round((x.spend / max) * 100)}%" class="${b && b.daily && x.spend > b.daily ? 'over' : ''}"></i><span>${x.dow}</span></div>`).join('')}</div>` : ''}</div>`;

  const m = D.money, s = m.summary, p = m.prev || {};
  const cell = (name, now, prev, kind) => `<div class="stat ${tone(now, prev, kind)}"><span>${name}</span><b>${fmt.yen(now)}</b></div>`;
  document.getElementById('money').innerHTML = `<div class="card-head"><h2>${m.month}월 가계부</h2><span class="dot-st ${fmt.status(s.status)}" title="${esc(s.status || '')}"></span></div>
    <div class="mini" style="grid-template-columns:repeat(2,1fr)">${cell('수입', s.income, p.income, 'more-good')}${cell('지출', s.spend, p.spend, 'more-bad')}
      ${cell('저축', s.saving, p.saving, 'more-good')}${cell('용돈', s.allowance, p.allowance, 'more-bad')}</div>`;
  bind();
}

function bind() {
  document.getElementById('add-dday').onclick = async (e) => {
    e.preventDefault();
    const title = prompt('D-day 이름');
    if (!title) return;
    const date = prompt('날짜 (예: 2026-12-06)');
    if (!/^\d{4}-\d{2}-\d{2}$/.test(date || '')) return toast('날짜는 2026-12-06 처럼');
    await sync.save('schedule_dday', uuid(), { title: title.trim(), target_date: date, category: 'ETC', repeat_type: 'NONE', pinned: false, memo: null });
    load();
  };
  document.querySelectorAll('[data-del]').forEach((btn) => (btn.onclick = async (e) => {
    e.preventDefault();
    const x = D.ddays.find((d) => d.id === btn.dataset.del);
    if (!confirm(`'${x.title}' D-day 를 지울까요?`)) return;
    await sync.remove('schedule_dday', x.id, { title: x.title, target_date: x.target_date, category: x.category, repeat_type: x.repeat_type, pinned: !!x.pinned, memo: x.memo });
    load();
  }));
}

load();
