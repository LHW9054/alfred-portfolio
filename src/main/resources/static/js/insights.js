// 분석: 쌓인 기록을 그래프로 (계산은 서버의 InsightService, 여기서는 그리기만)
const esc1 = (v) => (v == null ? '—' : v);
const svg = (w, h, body, label) => `<svg viewBox="0 0 ${w} ${h}" role="img" aria-label="${label}" style="width:100%;height:auto;display:block">${body}</svg>`;
const path = (pts) => pts.map(([x, y], i) => `${i ? 'L' : 'M'}${x.toFixed(1)},${y.toFixed(1)}`).join(' ');

/** GitHub 잔디 모양: 세로가 요일, 가로가 주 */
function heatmap(heat) {
  const pad = (new Date(heat[0].day + 'T00:00:00').getDay() + 6) % 7, s = 15;
  let out = '', month = '';
  heat.forEach((d, i) => {
    const k = i + pad, x = Math.floor(k / 7) * s, y = (k % 7) * s + 16;
    if (d.day.slice(0, 7) !== month && k % 7 === 0) { month = d.day.slice(0, 7); out += `<text x="${x}" y="10" class="ax">${Number(d.day.slice(5, 7))}월</text>`; }
    out += `<rect x="${x}" y="${y}" width="12" height="12" rx="3" class="h${d.score}"><title>${d.day} · ${d.score}/6</title></rect>`;
  });
  return svg(Math.ceil((heat.length + pad) / 7) * s, 7 * s + 16, out, '반년 습관 기록');
}

/** 도넛 + 이름표. 나머지는 '기타'로 묶어 여섯 조각까지만 */
function donut(list) {
  const top = list.slice(0, 5), rest = list.slice(5).reduce((s, x) => s + x.amount, 0);
  const parts = rest ? [...top, { name: '그 밖', amount: rest }] : top, sum = parts.reduce((s, x) => s + x.amount, 0);
  if (!sum) return '<p class="empty">기록이 없어요</p>';
  const R = 54, C = 2 * Math.PI * R;
  let at = 0;
  const arcs = parts.map((p, i) => { const len = (p.amount / sum) * C, a = `<circle r="${R}" cx="70" cy="70" class="s${i}" stroke-dasharray="${Math.max(0, len - 2)} ${C}" stroke-dashoffset="${-at}"><title>${esc(p.name)} ${fmt.yen(p.amount)}</title></circle>`; at += len; return a; }).join('');
  return `<div class="donut"><div>${svg(140, 140, `<g transform="rotate(-90 70 70)" fill="none" stroke-width="20">${arcs}</g><text x="70" y="75" text-anchor="middle" class="mid">${fmt.yen(sum)}</text>`, '분류별 지출')}</div>
    <ul>${parts.map((p, i) => `<li><i class="s${i}"></i><span>${esc(p.name)}</span><b>${fmt.yen(p.amount)}</b><small>${Math.round((p.amount / sum) * 100)}%</small></li>`).join('')}</ul></div>`;
}

/** 이번 달 누적(굵은 선) · 지난달 누적(점선) */
function cumulative(sp) {
  const W = 560, H = 200, sum = (a) => a.reduce((o, v) => [...o, (o.at(-1) || 0) + v], []);
  const a = sum(sp.daily), b = sum(sp.dailyPrev), max = Math.max(1, ...a, ...b), n = Math.max(b.length, 28) - 1;
  const pt = (arr) => arr.map((v, i) => [44 + (i / n) * (W - 64), H - 24 - (v / max) * (H - 44)]);
  const grid = [0, 0.5, 1].map((r) => { const y = H - 24 - r * (H - 44); return `<line x1="44" x2="${W - 16}" y1="${y}" y2="${y}" class="grid"/><text x="38" y="${y + 4}" text-anchor="end" class="ax">${Math.round((max * r) / 1000)}k</text>`; }).join('');
  const last = pt(a).at(-1);
  return svg(W, H, `${grid}<path d="${path(pt(b))}" class="line dash"/><path d="${path(pt(a))} L${last[0]},${H - 24} L44,${H - 24} Z" class="fill"/><path d="${path(pt(a))}" class="line"/><circle cx="${last[0]}" cy="${last[1]}" r="5" class="dot"/><text x="44" y="${H - 6}" class="ax">1일</text><text x="${W - 16}" y="${H - 6}" text-anchor="end" class="ax">${n + 1}일</text>`, '이번 달과 지난달 누적 지출');
}

function bars(values, names, f, now = -1) {
  const max = Math.max(1, ...values);
  return `<div class="vbars">${values.map((v, i) => `<div class="col ${i === now ? 'now' : ''}" title="${names[i]} ${f(v)}"><b>${v ? f(v) : ''}</b><i style="height:${Math.max(2, (v / max) * 96)}px"></i><span>${names[i]}</span></div>`).join('')}</div>`;
}

/** 몸무게: 실제 기록 + 추세선을 목표까지 늘린 점선 */
function weight(w, today) {
  if (w.points.length < 5) return '<p class="empty">기록이 5개 이상이면 예측이 보여요.</p>';
  const W = 560, H = 220, day = (d) => new Date(d + 'T00:00:00').getTime() / 86400000, t = day(today);
  const end = w.eta ? Math.min(day(w.eta), t + 150) : t + 30, t0 = day(w.points[0].record_date);
  const perDay = (w.perWeek || 0) / 7, future = w.trendNow + perDay * (end - t), ks = [...w.points.map((p) => p.kg), future, w.goal ?? w.trendNow];
  const lo = Math.min(...ks) - 0.5, hi = Math.max(...ks) + 0.5;
  const X = (d) => 36 + ((d - t0) / (end - t0)) * (W - 52), Y = (k) => 12 + ((hi - k) / (hi - lo)) * (H - 40);
  return svg(W, H, `${w.goal ? `<line x1="36" x2="${W - 16}" y1="${Y(w.goal)}" y2="${Y(w.goal)}" class="goal"/><text x="36" y="${Y(w.goal) - 6}" class="ax good">목표 ${w.goal}kg</text>` : ''}
    <path d="${path(w.points.map((p) => [X(day(p.record_date)), Y(p.kg)]))}" class="line"/><path d="M${X(t)},${Y(w.trendNow)} L${X(end)},${Y(future)}" class="line dash"/>
    <circle cx="${X(end)}" cy="${Y(future)}" r="5" class="dot"/><text x="36" y="${H - 6}" class="ax">${w.points[0].record_date.slice(5)}</text><text x="${X(t)}" y="${H - 6}" text-anchor="middle" class="ax">오늘</text>${w.eta ? `<text x="${W - 16}" y="${H - 6}" text-anchor="end" class="ax">${w.eta.slice(5)}</text>` : ''}`, '몸무게 예측');
}

function hbars(list, f, cls = '') {
  const max = Math.max(1, ...list.map((x) => x.amount));
  return list.map((x) => `<div class="hbar ${cls}"><span>${esc(x.name)}</span><div class="t"><i style="width:${(x.amount / max) * 100}%"></i></div><b>${f(x.amount)}</b></div>`).join('') || '<p class="empty">기록이 없어요</p>';
}

const FIND = {
  sleep_score: (x) => ['😴', `푹 잔 날은 다른 습관을 평균 ${x.a}개, 덜 잔 날은 ${x.b}개 지켰어요`],
  train_spend: (x) => ['🥋', `수련한 날은 평균 ${fmt.yen(x.a)}, 쉰 날은 ${fmt.yen(x.b)} 썼어요`],
};

async function load() {
  const D = await api.get('/api/insights'), L = D.level, sp = D.spend, g = D.grocery, pct = Math.round(((L.xp - L.from) / (L.to - L.from)) * 100);
  const diff = sp.prevTotal ? Math.round((sp.forecast / sp.prevTotal - 1) * 100) : null;
  document.getElementById('view').innerHTML = `
  <section class="card level"><div class="lv"><small>LEVEL</small><b data-count="${L.level}">0</b></div><div class="xp"><div class="row-between"><b><span data-count="${L.xp}">0</span> XP</b><span class="muted">다음 레벨까지 ${(L.to - L.xp).toLocaleString()}</span></div>
    <div class="bar"><i style="width:${pct}%"></i></div><div class="badges">${L.badges.map((b) => `<span class="${b.done ? 'on' : ''}" title="${b.now}/${b.goal}"><i>${b.icon}</i>${b.name}<small>${Math.min(b.now, b.goal)}/${b.goal}</small></span>`).join('')}</div></div></section>

  <section class="card viz"><div class="card-head"><h2>반년 습관 기록</h2><span class="muted">하루 평균 ${D.avgScore}개 · 퍼펙트 ${D.perfectDays}일</span></div><div class="heat">${heatmap(D.heat)}</div>
    <div class="rates">${D.items.map((i) => `<div title="${i.name}"><span>${i.icon} ${i.name}</span><div class="bar"><i style="width:${i.rate}%"></i></div><b>${i.rate}%</b></div>`).join('')}</div></section>

  <div class="grid2">
    <section class="card viz"><div class="card-head"><h2>이번 달 지출</h2><span class="muted">이대로면 ${fmt.yen(sp.forecast)}${diff == null ? '' : ` (지난달보다 ${diff > 0 ? '+' : ''}${diff}%)`}</span></div>${cumulative(sp)}<p class="note"><span class="key"></span>이번 달 <span class="key dash"></span>지난달</p></section>
    <section class="card viz"><div class="card-head"><h2>어디에 썼나</h2></div>${donut(sp.categories)}</section>
    <section class="card viz"><div class="card-head"><h2>요일마다 쓰는 돈</h2><span class="muted">최근 8주 평균</span></div>${bars(sp.weekday, [...'월화수목금토일'], fmt.yen, (new Date(D.today + 'T00:00:00').getDay() + 6) % 7)}</section>
    <section class="card viz"><div class="card-head"><h2>공부 시간</h2><span class="muted">최근 12주</span></div>${bars(D.study.weeks, D.study.weeks.map((_, i) => (i === 11 ? '이번 주' : `${11 - i}주 전`)).map((n, i) => (i % 3 === 2 ? n : '')), (v) => (v / 60).toFixed(1) + 'h', 11)}${hbars(D.study.subjects.map((s) => ({ name: s.name, amount: s.minutes })), (v) => `${Math.floor(v / 60)}h ${v % 60}m`)}</section>
    <section class="card viz"><div class="card-head"><h2>몸무게 예측</h2><span class="muted">일주일에 ${esc1(D.weight.perWeek)}kg${D.weight.eta ? ` · 목표 도착 ${fmt.date(D.weight.eta)}` : ''}</span></div>${weight(D.weight, D.today)}</section>
    <section class="card viz"><div class="card-head"><h2>잔 시간</h2><span class="muted">목표 ${D.sleepGoal}시간</span></div>${bars(D.sleep.map((s) => s.hours || 0), D.sleep.map((s) => Number(s.day.slice(8))), (v) => v.toFixed(1), D.sleep.length - 1)}</section>
    <section class="card viz"><div class="card-head"><h2>자산</h2></div><h3 class="sec-title">🇯🇵 엔화</h3>${hbars(D.assets.jpy, fmt.yen)}<h3 class="sec-title">🇰🇷 원화</h3>${hbars(D.assets.krw, fmt.won, 'krw')}</section>
    <section class="card viz"><div class="card-head"><h2>앞으로</h2><span class="muted">정해진 수입·지출만</span></div>${D.upcoming.map((u) => `<div class="ahead"><b>${Number(u.month.slice(5))}월</b><span>들어올 돈 ${fmt.yen(u.income)} · 나갈 돈 ${fmt.yen(u.spend)}${u.krwOut ? ' · ' + fmt.won(u.krwOut) : ''}</span><strong class="${u.left < 0 ? 'neg' : ''}">${fmt.yen(u.left)}</strong></div>`).join('')}
      <div class="ahead"><b>🛒</b><span>장보기 남은 돈 <div class="bar"><i style="width:${g.budget ? Math.max(0, Math.min(100, (g.left / g.budget) * 100)) : 0}%"></i></div></span><strong class="${g.left < 0 ? 'neg' : ''}">${fmt.yen(g.left)}</strong></div></section>
  </div>
  ${D.findings.length ? `<section class="card"><div class="card-head"><h2>기록을 견줘 보니</h2><span class="muted">함께 나타난 차이일 뿐, 원인은 아니에요</span></div>${D.findings.map((x) => { const [i, t] = FIND[x.key](x); return `<div class="find"><span>${i}</span><p>${t}</p><small>${x.na}일 · ${x.nb}일</small></div>`; }).join('')}</section>` : ''}`;
  countUp();
}
load();
