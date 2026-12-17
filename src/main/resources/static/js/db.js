// DB 보기: 저장된 기록을 그대로 (읽기만). 동기화할 수 있는 표만 서버가 보내 준다
const LABEL = { money_tx: '지출 기록', money_account: '통장', money_fixed: '고정 수입·지출', money_row: '가계부 줄', habit_day: '하루 습관', bjj_session: '주짓수 수련', bjj_week: '이번 주 자세',
  body_weight: '몸무게', body_meal: '식단', study_log: '공부 기록', study_word: '단어', study_subject: '공부 과목', schedule_event: '일정', schedule_dday: 'D-day', life_quote: '나의 문장' };
let T = [], cur = location.hash.slice(1) || 'money_tx', rows = [], q = '';
const cell = (k, v) => (v == null ? '<i class="muted">NULL</i>' : k === 'updated_at' ? (v > 1e11 ? new Date(v).toLocaleString() : v) : v === true ? '✓' : v === false ? '·' : esc(v));
async function load() { T = (await api.get('/api/db')).sort((a, b) => b.cnt - a.cnt); await pick(cur); }
async function pick(k) { cur = k; history.replaceState(null, '', '#' + k); rows = await api.get('/api/db/' + encodeURIComponent(k)); render(); }
function render() {
  const max = Math.max(1, ...T.map((t) => t.cnt));
  document.getElementById('sub').textContent = `${T.length}개 표 · ${T.reduce((s, t) => s + t.cnt, 0).toLocaleString()}줄`;
  document.getElementById('view').innerHTML = `<div class="db"><nav class="card">${T.map((t) => `<button data-t="${t.name}" class="${t.name === cur ? 'on' : ''}"><i style="width:${(t.cnt / max) * 100}%"></i><span>${LABEL[t.name] || t.name}</span><b>${t.cnt}</b></button>`).join('')}</nav>
    <section class="card"><div class="card-head"><h2>${LABEL[cur] || cur} <code class="muted">${esc(cur)}</code></h2><input type="search" id="dbq" placeholder="이 표에서 찾기" value="${esc(q)}" style="max-width:220px"></div><div class="scroll-x" id="rows"></div></section></div>`;
  document.querySelectorAll('[data-t]').forEach((b) => (b.onclick = () => { q = ''; pick(b.dataset.t); }));
  document.getElementById('dbq').oninput = (e) => { q = e.target.value; table(); };
  table();
}
function table() {
  const cols = rows[0] ? Object.keys(rows[0]).filter((c) => c !== 'deleted') : [];
  const hit = rows.filter((r) => !q || JSON.stringify(Object.values(r)).toLowerCase().includes(q.toLowerCase()));
  document.getElementById('rows').innerHTML = hit.length ? `<table class="raw"><thead><tr>${cols.map((c) => `<th>${c}</th>`).join('')}</tr></thead><tbody>${hit.slice(0, 200).map((r) => `<tr class="${r.deleted ? 'del' : ''}">${cols.map((c) => `<td>${cell(c, r[c])}</td>`).join('')}</tr>`).join('')}</tbody></table>` : '<p class="empty">기록이 없어요</p>';
}
load();
