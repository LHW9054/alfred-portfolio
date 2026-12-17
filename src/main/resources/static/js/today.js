// 오늘(웹): 하루 6가지 둥근 네모 · 항목별 기록 · 최근 5주 (점수·평가 없이)
let D = null;
const scoreColor = (s) => ['var(--soft)', '#2f3a52', '#3b4866', '#46567a', '#58698f', '#6a7fab', '#8fa3cf'][s] || 'var(--soft)'; // 많이 지킨 날일수록 밝게

async function load() {
  D = await api.get('/api/habits');
  // 아직 못 보낸 오늘 기록을 겹쳐 보여 줌
  const pend = (await sync.all()).find((p) => p.kind === 'habit_day' && p.id === D.today);
  if (pend) {
    const t = D.days[D.days.length - 1];
    t.record = { ...(t.record || {}), ...pend.data };
  }
  render();
}

function dayRecord() {
  const t = D.days[D.days.length - 1];
  const r = t.record || {};
  return { day: D.today, bed_time: r.bed_time ?? null, wake_time: r.wake_time ?? null, no_smoke: r.no_smoke ?? null, no_drink: r.no_drink ?? null, memo: r.memo ?? null };
}

async function saveDay(patch) {
  await sync.save('habit_day', D.today, { ...dayRecord(), ...patch });
  load();
}

function itemRow(key, t) {
  const v = t.items[key], r = t.record || {}, s = D.setting, sv = t.saving;
  const state = v === true ? '<span class="pill st-good">✓ 성공</span>' : v === false ? '<span class="pill st-bad">✗</span>' : '<span class="pill st-none">기록 전</span>';
  const yn = (field, yes, no) => `<div class="row-actions" style="justify-content:flex-start">
      <button class="btn small ${r[field] === true || r[field] === 1 ? '' : 'ghost'}" data-yn="${field}|1">${yes}</button>
      <button class="btn small ${r[field] === false || r[field] === 0 ? 'blue' : 'ghost'}" data-yn="${field}|0">${no}</button></div>`;
  const body = {
    sleep: `<form class="quick-in" id="sleep-form" style="grid-template-columns:1fr 1fr auto;align-items:end">
        <label class="field">잔 시간<input type="time" name="bed_time" value="${esc(r.bed_time || '')}"></label>
        <label class="field">일어난 시간<input type="time" name="wake_time" value="${esc(r.wake_time || '')}"></label><button class="btn">저장</button></form>
        <p class="note" style="margin:6px 0 0">${t.sleepHours != null ? `<b>${t.sleepHours}시간</b> 잤어요 · ` : ''}목표 ${esc(s.wake_target)} 기상 · ${s.sleep_hours}시간</p>`,
    smoke: `${yn('no_smoke', '🚭 오늘 안 피웠어요', '피웠어요')}
        <p class="note" style="margin:6px 0 0">${D.smokeDays != null ? `금연 <b>${D.smokeDays}일째</b> (시작 ${esc(s.smoke_start)})` : '<button class="btn small ghost" data-start="smoke_start">오늘부터 금연 시작</button>'}</p>`,
    drink: `${yn('no_drink', '🍺 오늘 안 마셨어요', '마셨어요')}
        <p class="note" style="margin:6px 0 0">${D.drinkDays != null ? `금주 <b>${D.drinkDays}일째</b> (시작 ${esc(s.drink_start)})` : '<button class="btn small ghost" data-start="drink_start">오늘부터 금주 시작</button>'}</p>`,
    saving: sv ? `<p style="margin:0">오늘 쓴 돈 <b>${fmt.yen(sv.spend)}</b> / 하루 예산 ${fmt.yen(sv.daily)} → <b>${esc(sv.grade)}</b></p>
        <p class="note" style="margin:4px 0 0"><a href="/wallet.html">지갑에서 지출 기록하기 →</a></p>` : '<p class="note">지갑에 잔액을 넣으면 자동으로 계산돼요. <a href="/wallet.html">지갑 →</a></p>',
    bjj: `<p class="note" style="margin:0">${v ? '오늘 수련 기록이 있어요 💪' : '쉬는 날도 괜찮아요.'} <a href="/bjj.html">수련 기록 →</a></p>`,
    study: `<p class="note" style="margin:0">${v ? '오늘 공부했어요 ✍️' : '10분만 해도 켜져요.'} <a href="/study.html">공부 기록 →</a></p>`,
  }[key];
  const meta = D.items.find((i) => i.key === key);
  return `<div class="card" style="margin-bottom:10px;padding:14px 16px;${v === true ? 'background:var(--good-soft)' : ''}">
    <div class="card-head" style="margin-bottom:8px"><h2>${meta.icon} ${meta.name}</h2>${state}</div>${body}</div>`;
}

function render() {
  const t = D.days[D.days.length - 1];
  // 5주 달력 (월요일 시작)
  const first = new Date(D.days[0].day + 'T00:00:00');
  const pad = (first.getDay() + 6) % 7;
  // 금연·금주를 시작하기 전 날은 색 없이 (안 적은 날을 '지킴'으로 세기 때문)
  const start = [D.setting.smoke_start, D.setting.drink_start].filter(Boolean).sort()[0] || '';
  const cells = Array(pad).fill('<div style="background:none"></div>').concat(D.days.map((x) => `<div title="${x.day}"
      style="background:${scoreColor(x.day < start ? 0 : x.score)};color:${x.day < start ? 'var(--muted)' : '#fff'};${x.day === D.today ? 'outline:2px solid var(--accent)' : ''}">
      <span style="font-size:.62rem">${Number(x.day.slice(8))}</span></div>`));

  document.getElementById('view').innerHTML = `
  <div class="habit6" style="margin-bottom:14px">${D.items.map((i) => `<span class="${t.items[i.key] ? 'on' : ''}" title="${i.name}" style="display:grid;place-items:center;height:60px;border-radius:16px;font-size:1.5rem;${t.items[i.key] ? 'background:var(--lit);' : 'background:var(--soft);filter:grayscale(1);opacity:.45'}">${i.icon}</span>`).join('')}</div>
  ${D.items.map((i) => i.key).map((k) => itemRow(k, t)).join('')}

  <section class="card"><div class="card-head"><h2>최근 5주</h2><span class="muted">하루 평균 ${D.avgScore}개 · 퍼펙트 ${D.perfectDays}일</span></div>
    <div class="cal" style="gap:5px;max-width:420px">${['월', '화', '수', '목', '금', '토', '일'].map((w) => `<div style="background:none;font-weight:700;aspect-ratio:auto">${w}</div>`).join('')}${cells.join('')}</div>
  </section>`;
  bind();
}

function settingData(patch = {}) {
  const s = D.setting;
  return { wake_target: s.wake_target, bed_target: s.bed_target || null, sleep_hours: s.sleep_hours, smoke_start: s.smoke_start || null, drink_start: s.drink_start || null, ...patch };
}

function bind() {
  document.getElementById('sleep-form').onsubmit = (e) => { e.preventDefault(); saveDay(formData(e.target)); toast('저장했어요'); };
  document.querySelectorAll('[data-yn]').forEach((b) => (b.onclick = () => {
    const [field, v] = b.dataset.yn.split('|');
    saveDay({ [field]: v === '1' });
  }));
  document.querySelectorAll('[data-start]').forEach((b) => (b.onclick = async () => {
    await sync.save('habit_setting', 'me', settingData({ [b.dataset.start]: D.today }));
    toast('오늘부터 1일째');
    load();
  }));
}

load();
