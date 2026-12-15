// 초기 설정: 한 번 정해 두면 잘 안 바꾸는 것들 (몸 · 금연/금주 · 주짓수 띠 · 가계부)
const BELTS = ['흰띠', '파란띠', '보라띠', '갈색띠', '검은띠'];
const SU = {};

async function load() {
  const get = async (u) => { try { return await api.get(u); } catch (_) { return null; } };
  [SU.body, SU.habit, SU.bjj] = await Promise.all([get('/api/body'), get('/api/habits/today'), get('/api/bjj')]);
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

  <section class="card"><div class="card-head"><h2>🚭 금연 · 🍺 금주</h2></div>
    <form id="habit-form" class="inline"><div class="fields">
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
    // 수면 칸은 안 쓰지만 DB 에 있는 값은 그대로 둠
    await sync.save('habit_setting', 'me', { wake_target: SU.habit?.wakeTarget || '07:00', bed_target: SU.habit?.bedTarget || '00:00', sleep_hours: SU.habit?.sleepHours ?? 7,
      smoke_start: d.smoke_start, drink_start: d.drink_start });
    toast('저장했어요');
  };
  document.getElementById('bjj-form').onsubmit = async (e) => {
    e.preventDefault();
    const f = formData(e.target);
    f.stripes = Number(f.stripes);
    await sync.save('bjj_profile', 'me', f);
    toast('저장했어요');
  };
}

load();
