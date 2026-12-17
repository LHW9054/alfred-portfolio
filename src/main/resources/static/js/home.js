// Alfred 첫 화면 (맥 앱 · 브라우저): 날짜·오늘의 문장·D-day · 하루 6가지 · 하루 용돈 · 이번 달 가계부 · 몸무게/공부/일정
const WEEK = '일월화수목금토';
const HAB = [['sleep', '😴', '수면'], ['smoke', '🚭', '금연'], ['drink', '🍺', '금주'], ['saving', '💰', '절약'], ['bjj', '🥋', '주짓수'], ['study', '📚', '공부']];
let D = null;

/** 오늘 지킨 개수를 둥근 고리로 */
function ring(n, of) {
  const c = 2 * Math.PI * 46;
  return `<svg class="bigring" viewBox="0 0 120 120" role="img" aria-label="${n}/${of}"><circle class="bg" cx="60" cy="60" r="46"/><circle class="fg" cx="60" cy="60" r="46" transform="rotate(-90 60 60)" stroke-dasharray="${c}" stroke-dashoffset="${c * (1 - n / of)}"/>
    <text x="60" y="69" text-anchor="middle" font-size="27">${n}/${of}</text></svg>`;
}

/** 축 없는 작은 선 그래프 */
function spark(v) {
  if (v.length < 2) return '';
  const lo = Math.min(...v), hi = Math.max(...v), x = (i) => 3 + (i / (v.length - 1)) * 194, y = (k) => 40 - ((k - lo) / (hi - lo || 1)) * 34;
  return `<svg class="spark" viewBox="0 0 200 46" preserveAspectRatio="none" aria-hidden="true"><path d="${v.map((k, i) => `${i ? 'L' : 'M'}${x(i).toFixed(1)},${y(k).toFixed(1)}`).join(' ')}" fill="none" stroke="var(--c0)" stroke-width="2.5" vector-effect="non-scaling-stroke"/></svg>`;
}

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
  const score = HAB.filter(([k]) => hb.items[k]).length;
  day.innerHTML = `<div class="hero-in"><div><div class="date">${t.getMonth() + 1}월 ${t.getDate()}일 ${WEEK[t.getDay()]}요일</div>
    <div class="left">올해 남은 날 ${D.body.yearDaysLeft}일</div>${D.quote ? `<p class="say">“${esc(D.quote.text)}”</p>` : ''}</div>${ring(score, HAB.length)}</div>
    <div class="dchips">${chips.map(([a, b, id]) => `<div class="dchip">${id ? `<button class="x" data-del="${esc(id)}" aria-label="지우기">✕</button>` : ''}<span>${esc(a)}</span><b>${esc(b)}</b></div>`).join('')}
      <button class="dchip add" id="add-dday" aria-label="D-day 추가">＋</button></div>
    <div class="mark">AL</div>`;

  document.getElementById('habits').innerHTML = HAB.map(([k, i, n]) => `<a href="/today.html" class="${hb.items[k] ? 'on' : ''}" title="${n}">${i}</a>`).join('');

  const w = D.wallet || {}, b = w.budget, wk = w.week;
  const max = wk ? Math.max(1, ...wk.days.map((x) => x.spend), b ? b.daily : 0) : 1;
  const cls = (g) => (g?.startsWith('🌟') || g?.startsWith('🟢') ? 'st-good' : g?.startsWith('🟡') ? 'st-warn' : g ? 'st-bad' : '');
  document.getElementById('wallet').innerHTML = `<div class="money-hero">
    <div class="label"><span class="dot-st ${b ? cls(b.grade) : ''}"></span>하루 용돈${b ? `<span class="muted" style="margin-left:auto">/ ${fmt.yen(b.daily)}</span>` : ''}</div>
    <div class="big ${b && b.daily - b.spend < 0 ? 'neg' : ''}" ${b ? `data-count="${b.daily - b.spend}" data-fmt="yen"` : ''}>${b ? '' : '¥ —'}</div>
    ${wk ? `<div class="week-left"><span class="muted">이번 주 쓸 돈</span><b class="${wk.budget - wk.spend < 0 ? 'neg' : ''}">${fmt.yen(wk.budget - wk.spend)}</b></div>
      <div class="week-bars">${wk.days.map((x) => `<div class="wb ${x.today ? 'today' : ''} ${x.future ? 'future' : ''}"><i style="height:${Math.round((x.spend / max) * 100)}%" class="${b && b.daily && x.spend > b.daily ? 'over' : ''}"></i><span>${x.dow}</span></div>`).join('')}</div>` : ''}</div>`;

  const m = D.money, s = m.summary, p = m.prev || {};
  const cell = (name, now, prev, kind) => `<div class="stat ${tone(now, prev, kind)}"><span>${name}</span><b>${fmt.yen(now)}</b></div>`;
  document.getElementById('money').innerHTML = `<div class="card-head"><h2>${m.month}월 가계부</h2><span class="dot-st ${fmt.status(s.status)}" title="${esc(s.status || '')}"></span></div>
    <div class="mini" style="grid-template-columns:repeat(2,1fr)">${cell('수입', s.income, p.income, 'more-good')}${cell('지출', s.spend, p.spend, 'more-bad')}
      ${cell('저축', s.saving, p.saving, 'more-good')}${cell('용돈', s.allowance, p.allowance, 'more-bad')}</div>`;
  bind();
  countUp();
  if (score === HAB.length && sessionStorage.getItem('party') !== D.today) { sessionStorage.setItem('party', D.today); confetti(); }
  rest();
}

/** 아래 세 칸: 몸무게 · 공부 · 앞으로 7일 (늦게 와도 위쪽이 안 밀리게 따로 그림) */
async function rest() {
  const body = await api.get('/api/body').catch(() => null), w = body ? [...body.weights].reverse().slice(-30).map((x) => Number(x.kg)) : [], st = D.study;
  document.getElementById('more').innerHTML = `
  <a class="card" href="/body.html"><div class="card-head"><h2>⚖️ 몸무게</h2>${D.body.goalKgLeft != null ? `<span class="muted">목표까지 ${D.body.goalKgLeft}kg</span>` : ''}</div><div class="kpi">${D.body.latest ?? '—'}<small class="muted">kg</small></div>${spark(w)}</a>
  <a class="card" href="/study.html"><div class="card-head"><h2>📚 공부</h2><span class="muted">🔥 ${st.streak}일</span></div><div class="kpi">${st.todayMinutes}<small class="muted">분</small></div><p class="note">이번 달 ${st.monthDays}일 · ${Math.floor(st.monthMinutes / 60)}시간 ${st.monthMinutes % 60}분</p></a>
  <a class="card" href="/schedule.html"><div class="card-head"><h2>🗓 앞으로 7일</h2></div>${D.events.length ? `<ul class="mini-list">${D.events.slice(0, 4).map((e) => `<li><span>${esc(e.title)}</span><b>${fmt.date(e.start_at)}</b></li>`).join('')}</ul>` : '<p class="empty">다가오는 일정이 없어요.</p>'}</a>`;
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
