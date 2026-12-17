// 초기 설정: 한 번 정해 두면 잘 안 바꾸는 것들 (몸 · 금연/금주 · 주짓수 띠 · 가계부)
const BELTS = ['흰띠', '파란띠', '보라띠', '갈색띠', '검은띠'];
const SU = {};

async function load() {
  const get = async (u) => { try { return await api.get(u); } catch (_) { return null; } };
  [SU.body, SU.habit, SU.bjj, SU.study] = await Promise.all([get('/api/body'), get('/api/habits/today'), get('/api/bjj'), get('/api/study')]);
  render();
}

function render() {
  const b = SU.body || {}, h = SU.habit || {}, p = SU.bjj?.profile || {};
  const g = b.goal;
  document.getElementById('view').innerHTML = `
  <section class="card"><div class="card-head"><h2>💪 몸</h2></div>
    <form id="body-form" class="inline"><div class="fields">
      <label class="field">키(cm)<input type="number" name="height_cm" step="0.1" inputmode="decimal" value="${b.height ?? ''}"></label>
      <label class="field">태어난 날<input type="date" name="birth_date" value="${b.birth ?? ''}"></label>
      <label class="field">목표(kg)<input type="number" name="target_kg" step="0.1" inputmode="decimal" value="${g ? g.target_kg : ''}"></label>
      <label class="field">언제까지<input type="date" name="target_date" value="${g ? esc(g.target_date) : ''}"></label>
    </div><div class="row-actions"><button class="btn">저장</button></div></form></section>

  <section class="card"><div class="card-head"><h2>😴 수면 · 🚭 금연 · 🍺 금주</h2></div>
    <form id="habit-form" class="inline"><div class="fields">
      <label class="field">일어날 시간<input type="time" name="wake_target" value="${esc(h.wakeTarget || '07:00')}" required></label>
      <label class="field">잘 시간<input type="time" name="bed_target" value="${esc(h.bedTarget || '00:00')}" required></label>
      <label class="field">목표 수면(시간)<input type="number" name="sleep_hours" step="0.5" min="3" max="12" value="${h.sleepGoal ?? 7}" required></label>
      <label class="field">금연 시작일<input type="date" name="smoke_start" value="${esc(h.smokeStart || '')}"></label>
      <label class="field">금주 시작일<input type="date" name="drink_start" value="${esc(h.drinkStart || '')}"></label>
    </div><div class="row-actions"><button class="btn">저장</button></div></form></section>

  <section class="card"><div class="card-head"><h2>🥋 주짓수</h2></div>
    <form id="bjj-form" class="inline"><div class="fields">
      <label class="field">띠<select name="belt">${BELTS.map((x) => `<option ${x === p.belt ? 'selected' : ''}>${x}</option>`).join('')}</select></label>
      <label class="field">그랄<select name="stripes">${[0, 1, 2, 3, 4].map((n) => `<option ${n === p.stripes ? 'selected' : ''}>${n}</option>`).join('')}</select></label>
      <label class="field">시작일<input type="date" name="started_on" value="${esc(p.started_on || '')}" required></label>
      <label class="field">마지막 그랄/띠<input type="date" name="last_stripe_on" value="${esc(p.last_stripe_on || '')}"></label>
    </div><div class="row-actions"><button class="btn">저장</button></div></form></section>

  <section class="card"><div class="card-head"><h2>📚 공부 과목</h2><a class="btn small ghost" href="/study.html">추가는 공부 화면에서 ›</a></div>
    <ul class="list">${(SU.study?.subjects || []).map((s) => `<li><div class="main"><div class="title"><i style="color:${esc(s.color)}">●</i> ${esc(s.name)} ${s.active ? '' : '<span class="muted">쉬는 중</span>'}</div></div><button class="btn small ghost" data-sub="${esc(s.id)}">${s.active ? '쉬기' : '다시'}</button></li>`).join('') || '<li class="empty">기록이 없어요</li>'}</ul></section>

  <section class="card"><div class="card-head"><h2>💴 가계부</h2></div>
    <a class="btn ghost" href="/money.html?setup=1" style="display:inline-block;text-decoration:none">목표 · 이월값 ›</a></section>`;
  bind();
}

function bind() {
  document.getElementById('body-form').onsubmit = async (e) => {
    e.preventDefault();
    const d = formData(e.target);
    if (d.height_cm || d.birth_date) await sync.save('body_profile', 'me', { height_cm: d.height_cm || SU.body?.height || null, birth_date: d.birth_date || SU.body?.birth || null });
    if (d.target_kg && d.target_date) await sync.save('body_goal', 'current', { target_kg: d.target_kg, target_date: d.target_date, memo: null });
    toast('저장했어요');
  };
  document.getElementById('habit-form').onsubmit = async (e) => {
    e.preventDefault();
    const d = formData(e.target);
    await sync.save('habit_setting', 'me', { wake_target: d.wake_target, bed_target: d.bed_target, sleep_hours: Number(d.sleep_hours),
      smoke_start: d.smoke_start, drink_start: d.drink_start });
    toast('저장했어요');
  };
  document.querySelectorAll('[data-sub]').forEach((b) => (b.onclick = async () => {
    const { id, name, color, goal_min, sort, active, memo } = SU.study.subjects.find((x) => x.id === b.dataset.sub);
    await sync.save('study_subject', id, { name, color, goal_min, sort, active: !active, memo });
    load();
  }));
  document.getElementById('bjj-form').onsubmit = async (e) => {
    e.preventDefault();
    const f = formData(e.target);
    f.stripes = Number(f.stripes);
    await sync.save('bjj_profile', 'me', f);
    toast('저장했어요');
  };
}

load();
