let D = null;
const sign = (v, u = 'kg') => (v == null ? '-' : (v > 0 ? '+' : v < 0 ? '−' : '±') + Math.abs(v) + u);
const toneKg = (v) => (v == null || v === 0 ? '' : v > 0 ? 'is-bad' : 'is-good'); // 줄면 밝게, 늘면 어둡게

function chart(weights, goal) {
  const pts = [...weights].sort((a, b) => a.record_date.localeCompare(b.record_date)).slice(-60);
  if (pts.length < 2) return '<p class="empty">기록이 2개 이상이면 그래프가 보여요.</p>';
  const W = 640, H = 190, P = 30;
  const kgs = pts.map((p) => Number(p.kg)).concat(goal ? [Number(goal.target_kg)] : []);
  const min = Math.min(...kgs) - 0.5, max = Math.max(...kgs) + 0.5;
  const t0 = new Date(pts[0].record_date).getTime(), t1 = new Date(pts[pts.length - 1].record_date).getTime();
  const x = (d) => P + ((new Date(d).getTime() - t0) / Math.max(1, t1 - t0)) * (W - P * 2);
  const y = (kg) => H - P - ((kg - min) / (max - min)) * (H - P * 2);
  const line = pts.map((p, i) => `${i ? 'L' : 'M'}${x(p.record_date).toFixed(1)},${y(p.kg).toFixed(1)}`).join(' ');
  const area = `${line} L${x(pts[pts.length - 1].record_date)},${H - P} L${x(pts[0].record_date)},${H - P} Z`;
  return `<svg viewBox="0 0 ${W} ${H}" style="width:100%;height:auto" role="img" aria-label="몸무게 그래프">
    ${goal ? `<line x1="${P}" x2="${W - P}" y1="${y(goal.target_kg)}" y2="${y(goal.target_kg)}" stroke="#2fae7d" stroke-dasharray="5 5"/>
      <text x="${W - P}" y="${y(goal.target_kg) - 6}" text-anchor="end" font-size="11" fill="#2fae7d">목표 ${goal.target_kg}kg</text>` : ''}
    <path d="${area}" fill="#8d9bb3" fill-opacity=".12"/>
    <path d="${line}" fill="none" stroke="var(--accent)" stroke-width="2.5" stroke-linejoin="round" stroke-linecap="round"/>
    ${pts.map((p) => `<circle cx="${x(p.record_date)}" cy="${y(p.kg)}" r="3.2" fill="var(--surface)" stroke="var(--accent)" stroke-width="2"/>`).join('')}
    <text x="${P}" y="${H - 8}" font-size="11" fill="#8a8792">${pts[0].record_date.slice(5)}</text>
    <text x="${W - P}" y="${H - 8}" font-size="11" fill="#8a8792" text-anchor="end">${pts[pts.length - 1].record_date.slice(5)}</text></svg>`;
}

function bmiBar(bmi) {
  const pos = (v) => Math.max(0, Math.min(100, ((v - 15) / (40 - 15)) * 100));
  return `<div class="bmi-bar"><i style="left:calc(${pos(bmi)}% - 2px)"></i>
    ${[18.5, 23, 25, 30, 35].map((v) => `<small style="left:${pos(v)}%">${v}</small>`).join('')}</div>`;
}

async function load() {
  D = await api.get('/api/body');
  D.weights = (await sync.merge('body_weight', D.weights)).sort((a, b) => b.record_date.localeCompare(a.record_date));
  D.meals = (await sync.merge('body_meal', D.meals || [])).sort((a, b) => b.meal_date.localeCompare(a.meal_date));
  render();
}

// 몸: 몸무게 한 줄 입력 · BMI · 그래프 · 최근 기록 (키·목표는 설정 → 초기 설정)
function render() {
  const g = D.goal;
  const latest = D.weights[0];
  document.getElementById('view').innerHTML = `
  <section class="card">
    <div class="row-between" style="align-items:flex-end">
      <div><div class="big">${latest ? Number(latest.kg) + '<span style="font-size:1.1rem">kg</span>' : '-'}</div>
        <div class="muted">${D.dayDiff != null ? '전날 ' + sign(D.dayDiff) : ''}${D.weekDiff != null ? ' · 이번 주 ' + sign(D.weekDiff) : ''}</div></div>
      ${D.bmi ? `<div style="text-align:right"><div class="muted">BMI</div><b style="font-size:1.4rem">${D.bmi}</b>
        <span class="dot-st ${D.bmi < 23 ? 'st-good' : D.bmi < 25 ? 'st-warn' : 'st-bad'}" title="${esc(D.bmiLabel || '')}"></span></div>` : ''}
    </div>
    ${D.bmi ? bmiBar(D.bmi) : ''}
    <form id="w-form" class="quick-in" style="margin-top:6px">
      <input class="big-in" type="number" name="kg" step="0.1" min="20" max="300" inputmode="decimal" required placeholder="${D.latest ?? 70}" aria-label="오늘 몸무게">
      <button class="btn">기록</button>
    </form>
  </section>

  ${mealCard()}

  <section class="card"><div class="card-head"><h2>변화</h2>${g ? `<span class="muted">목표 ${g.target_kg}kg · ${D.goalDaysLeft ?? '-'}일</span>` : ''}</div>${chart(D.weights, g)}</section>

  <section class="card"><div class="card-head"><h2>주마다 · 달마다</h2></div><div class="grid2">${[['주', D.weekly, (p) => fmt.date(p.start) + ' 주'], ['달', D.monthly, (p) => Number(p.start.slice(5, 7)) + '월']].map(([, list, name]) => `<ul class="mini-list">${(list || []).slice(0, 8).map((p) => `<li><span>${name(p)}</span><b>${p.kg}kg <small class="muted">${sign(p.diff)}</small></b></li>`).join('')}</ul>`).join('')}</div></section>

  <section class="card"><ul class="list">${D.weights.length ? D.weights.slice(0, 14).map((w) => `
    <li><div class="main"><div class="title">${Number(w.kg)}kg ${w._pending ? '<span class="pending">●</span>' : ''}<span class="muted">${w.diff != null ? ' ' + sign(w.diff) : ''}</span></div>
      <div class="sub">${fmt.date(w.record_date)}</div></div><button class="icon-btn" data-del="${esc(w.id)}" aria-label="지우기">✕</button></li>`).join('')
    : '<li class="empty">기록이 없어요</li>'}</ul></section>`;
  bindMeal();

  document.getElementById('w-form').onsubmit = async (e) => {
    e.preventDefault();
    const kg = e.target.kg.value;
    const day = fmt.today();
    await sync.save('body_weight', 'w-' + day, { record_date: day, kg, memo: null });   // 하루 한 번 (같은 날은 덮어쓰기)
    toast(`${kg}kg`);
    load();
  };
  document.querySelectorAll('[data-del]').forEach((b) => (b.onclick = async () => {
    const w = D.weights.find((x) => x.id === b.dataset.del);
    if (!confirm(`${w.record_date} ${w.kg}kg 기록을 지울까요?`)) return;
    await sync.remove('body_weight', w.id, { record_date: w.record_date, kg: w.kg, memo: w.memo });
    load();
  }));
}

// 식단: 하루 합계 한 줄 (id = meal-날짜, 같은 날은 덮어쓰기)
function mealCard() {
  const day = D.mealDay || fmt.today(), m = D.meals.find((x) => x.meal_date === day) || {}, week = D.meals.slice(0, 7).filter((x) => x.kcal);
  const avg = (k) => (week.length ? Math.round(week.reduce((t, x) => t + (x[k] || 0), 0) / week.length) : 0);
  return `<section class="card"><form id="m-form"><div class="card-head"><h2>🍽 식단</h2>${week.length ? `<span class="muted">평균 ${avg('kcal').toLocaleString()}kcal · 단백질 ${avg('protein')}g</span>` : ''}
      <input type="date" name="day" value="${day}" max="${fmt.today()}" required aria-label="날짜" style="width:auto;max-width:160px"></div>
    <div class="fields"><label class="field">칼로리 (kcal)<input type="number" name="kcal" min="0" max="20000" inputmode="numeric" value="${m.kcal ?? ''}"></label>
      <label class="field">단백질 (g)<input type="number" name="protein" min="0" max="1000" inputmode="numeric" value="${m.protein ?? ''}"></label></div>
    <label class="field" style="margin-top:10px">먹은 것<input name="memo" maxlength="500" value="${esc(m.memo || '')}"></label>
    <div class="row-actions" style="margin-top:10px"><button class="btn">저장</button></div></form>
    <ul class="list">${D.meals.slice(0, 5).map((x) => `<li><div class="main"><div class="title">${fmt.date(x.meal_date)} <span class="muted">${[x.kcal != null ? Number(x.kcal).toLocaleString() + 'kcal' : '', x.protein != null ? x.protein + 'g' : ''].filter(Boolean).join(' · ')}</span></div>
      ${x.memo ? `<div class="sub">${esc(x.memo)}</div>` : ''}</div><button class="icon-btn" data-meal-del="${esc(x.id)}" aria-label="지우기">✕</button></li>`).join('')}</ul></section>`;
}
function bindMeal() {
  const f = document.getElementById('m-form');
  f.day.onchange = () => { D.mealDay = f.day.value; render(); };
  f.onsubmit = async (e) => {
    e.preventDefault();
    const num = (v) => (v === '' ? null : Math.round(Number(v))), day = f.day.value, data = { meal_date: day, kcal: num(f.kcal.value), protein: num(f.protein.value), memo: f.memo.value.trim() || null };
    if (data.kcal == null && data.protein == null && !data.memo) return toast('하나는 적어 주세요');
    await sync.save('body_meal', 'meal-' + day, data);
    toast('저장했어요');
    load();
  };
  document.querySelectorAll('[data-meal-del]').forEach((b) => (b.onclick = async () => {
    const m = D.meals.find((x) => x.id === b.dataset.mealDel);
    if (!confirm('이 날 식단을 지울까요?')) return;
    await sync.remove('body_meal', m.id, { meal_date: m.meal_date, kcal: m.kcal, protein: m.protein, memo: m.memo });
    load();
  }));
}

load();
