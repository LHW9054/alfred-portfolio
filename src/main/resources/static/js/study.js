// 공부: 과목 고르기 → 시간 고르기 → 기록 (어떤 공부든) · 달력 · 시험 D-day · 기록 목록
// 과목 이름·색 관리는 설정 → 초기 설정 (여기서는 + 로 빠르게 추가만)
let D = null;
let calMonth = null;
let logMonth = null;   // 기록은 달마다 (12/1 후기: 다음 달이면 다음 달 것만)
let pick = { subject: null, minutes: 30 };
const COLORS = ['#e08a3c', '#3f6fb8', '#3a9e6e', '#8a6ae0', '#d65c63', '#5a6b86'];
const MINUTES = [15, 30, 45, 60, 90, 120];

async function load() {
  D = await api.get('/api/study');
  D.words = await sync.merge('study_word', D.words || []);
  D.logs = (await sync.merge('study_log', D.logs)).sort((a, b) => b.study_date.localeCompare(a.study_date));
  D.subjects = (await sync.merge('study_subject', D.subjects || [])).sort((a, b) => (a.sort ?? 0) - (b.sort ?? 0));
  D.exams = (await sync.merge('schedule_dday', D.exams || [])).filter((e) => e.category === 'STUDY');
  if (!D.subjects.length) D.subjects = [{ id: 'sub-ja', name: '일본어', color: COLORS[0], active: true, sort: 1 }];
  for (const l of D.logs) if (l._pending) (D.byDay[l.study_date] ||= []).includes(l.subject) || D.byDay[l.study_date].push(l.subject);
  if (D.logs.some((l) => l._pending && l.study_date === D.today)) D.todayDone = true;
  calMonth ||= D.today.slice(0, 7);
  if (!pick.subject || !active().some((s) => s.name === pick.subject)) pick.subject = active()[0]?.name || null;
  render();
}

const active = () => D.subjects.filter((s) => s.active !== false && s.active !== 0);
const colorOf = (name) => (D.subjects.find((s) => s.name === name) || {}).color || '#9a9aa2';
const daysLeft = (d) => Math.round((new Date(d + 'T00:00:00') - new Date(D.today + 'T00:00:00')) / 86400000);

function calendar() {
  const [y, m] = calMonth.split('-').map(Number);
  const first = new Date(y, m - 1, 1), last = new Date(y, m, 0).getDate();
  const pad = (first.getDay() + 6) % 7;   // 월요일 시작
  let cells = '월화수목금토일'.split('').map((h) => `<div class="h">${h}</div>`).join('');
  cells += '<div></div>'.repeat(pad);
  for (let d = 1; d <= last; d++) {
    const k = `${calMonth}-${String(d).padStart(2, '0')}`;
    const subs = D.byDay[k] || [];
    const bg = subs.length === 1 ? colorOf(subs[0]) : subs.length > 1 ? `conic-gradient(${subs.map((s, i) => `${colorOf(s)} ${(i / subs.length) * 360}deg ${((i + 1) / subs.length) * 360}deg`).join(',')})` : 'transparent';
    cells += `<div class="d ${subs.length ? 'done' : ''} ${k === D.today ? 'today' : ''} ${k > D.today ? 'future' : ''}" title="${k} ${subs.join(', ')}">
      <span class="dot" style="background:${bg}">${d}</span></div>`;
  }
  return cells;
}

function render() {
  const subs = active();
  const todayLogs = D.logs.filter((l) => l.study_date === D.today);
  const todayMin = todayLogs.reduce((t, l) => t + (Number(l.minutes) || 0), 0);
  const upcoming = D.exams.map((e) => ({ ...e, left: daysLeft(e.target_date) })).filter((e) => e.left >= 0).sort((a, b) => a.left - b.left);

  document.getElementById('view').innerHTML = `
  <section class="card">
    <div class="card-head"><h2>오늘 ${todayMin ? `<span class="muted">${todayMin}분</span>` : ''}</h2><span class="muted">🔥 ${D.streak}일</span></div>
    <div class="subj" id="subj">${subs.map((s) => `<button type="button" data-subj="${esc(s.name)}" class="${s.name === pick.subject ? 'on' : ''}"><i style="background:${s.color}"></i>${esc(s.name)}</button>`).join('')}
      <button type="button" class="add" id="subj-add" aria-label="과목 추가">＋</button></div>
    <div class="chips-in" style="margin-top:10px" id="mins">${MINUTES.map((m) => `<button type="button" data-min="${m}" class="${m === pick.minutes ? 'on' : ''}">${m}분</button>`).join('')}</div>
    <form id="s-form" class="quick-in" style="margin-top:10px">
      <input name="content" maxlength="500" placeholder="한 일 (비워도 돼요)" aria-label="한 일">
      <button class="btn">기록</button>
    </form>
    ${todayLogs.length ? `<ul class="list" style="margin-top:8px">${todayLogs.map((l) => `<li><div class="main"><div class="title"><i style="color:${colorOf(l.subject)}">●</i> ${esc(l.subject)} ${l.minutes ? `<span class="muted">${l.minutes}분</span>` : ''}${l._pending ? ' <span class="pending">●</span>' : ''}</div>${l.content ? `<div class="sub">${esc(l.content)}</div>` : ''}</div>
      <button class="icon-btn" data-del="${esc(l.id)}" aria-label="지우기">✕</button></li>`).join('')}</ul>` : ''}
  </section>

  <section class="card">
    <div class="card-head"><div class="row-actions"><button class="btn small ghost" id="cal-prev">‹</button><b>${calMonth.slice(0, 4)}년 ${Number(calMonth.slice(5))}월</b><button class="btn small ghost" id="cal-next">›</button></div>
      <span class="muted">${D.monthDays}일 · ${Math.floor(D.monthMinutes / 60)}시간 ${D.monthMinutes % 60}분</span></div>
    <div class="mcal">${calendar()}</div>
  </section>

  <section class="card">
    <div class="card-head"><h2>시험 · 접수</h2></div>
    ${upcoming.length ? `<ul class="list">${upcoming.map((e) => `<li><div class="main"><div class="title">${esc(e.title)}</div>
      <div class="sub">${fmt.date(e.target_date)}${e.memo ? ' · ' + esc(e.memo) : ''}</div></div>
      <b class="num">${e.left === 0 ? 'D-Day' : 'D-' + e.left}</b><button class="icon-btn" data-del-exam="${esc(e.id)}" aria-label="지우기">✕</button></li>`).join('')}</ul>` : ''}
    <details ${upcoming.length ? '' : 'open'}><summary>＋ 추가</summary>
      <form id="exam-form" class="inline" style="margin-top:8px"><div class="fields">
        <label class="field">이름<input name="title" required maxlength="100"></label>
        <label class="field">날짜<input type="date" name="target_date" required></label>
      </div><div class="row-actions"><button class="btn ghost">추가</button></div></form></details>
  </section>

  ${wordCard()}

  <section class="card">
    <div class="card-head"><h2>기록</h2>${monthNav('log', logMonth ||= D.today.slice(0, 7), D.today)}</div>
    <ul class="list">${D.logs.filter((l) => l.study_date.startsWith(logMonth)).length ? D.logs.filter((l) => l.study_date.startsWith(logMonth)).map((l) => `
      <li><div class="main"><div class="title"><i style="color:${colorOf(l.subject)}">●</i> ${fmt.date(l.study_date)} · ${esc(l.subject)} ${l.minutes ? `<span class="muted">${l.minutes}분</span>` : ''}
        ${l._pending ? '<span class="pending">●</span>' : ''}</div>${l.content ? `<div class="sub">${esc(l.content)}</div>` : ''}</div>
        <button class="icon-btn" data-del="${esc(l.id)}" aria-label="지우기">✕</button></li>`).join('') : '<li class="empty">이 달은 기록이 없어요</li>'}</ul>
  </section>`;
  bind();
}

/** 단어 카드: 덜 맞힌 것부터 나온다. 누르면 뒤집히고, 알았는지 고르면 다음 카드 */
let word = null;
const rate = (w) => (w.right_cnt + 1) / (w.right_cnt + w.wrong_cnt + 2);
function nextWord() {
  word = [...D.words].filter((w) => D.words.length < 2 || w.id !== word?.id).sort((a, b) => (a.last_quiz || 0) / 864e5 + rate(a) * 3 - ((b.last_quiz || 0) / 864e5 + rate(b) * 3))[0] || null;
}
function wordCard() {
  if (!word) nextWord(); else word = D.words.find((w) => w.id === word.id) || word;
  const known = D.words.filter((w) => w.right_cnt >= 3 && rate(w) > 0.7).length;
  return `<section class="card"><div class="card-head"><h2>🃏 단어 카드</h2><span class="muted">외운 단어 ${known}/${D.words.length}</span></div>
    ${word ? `<button type="button" class="flip" id="flip" aria-label="카드 뒤집기"><span><span class="face"><b>${esc(word.word)}</b><small class="muted">누르면 뜻이 보여요</small></span>
      <span class="face b"><span>${esc(word.reading || '')}</span><b>${esc(word.meaning)}</b><small class="muted">${esc(word.example || '')}</small></span></span></button>
    <div class="row-actions" style="justify-content:center"><button class="btn ghost" data-know="0">몰랐어요</button><button class="btn" data-know="1">알았어요</button></div>` : ''}
    <details style="margin-top:10px"><summary>＋ 단어 추가</summary><form id="w-form" class="inline" style="margin-top:8px"><div class="fields">
      <label class="field">단어<input name="word" required maxlength="100"></label><label class="field">읽기<input name="reading" maxlength="100"></label>
      <label class="field">뜻<input name="meaning" required maxlength="200"></label><label class="field">예문<input name="example" maxlength="300"></label></div>
      <div class="row-actions"><button class="btn ghost">추가</button></div></form></details></section>`;
}
function bindWords() {
  const f = document.getElementById('flip');
  if (f) f.onclick = () => f.classList.toggle('back');
  document.querySelectorAll('[data-know]').forEach((b) => (b.onclick = async () => {
    const ok = b.dataset.know === '1', { subject, reading, meaning, example } = word;
    await sync.save('study_word', word.id, { subject, word: word.word, reading, meaning, example, right_cnt: word.right_cnt + (ok ? 1 : 0), wrong_cnt: word.wrong_cnt + (ok ? 0 : 1), last_quiz: Date.now() });
    nextWord();
    load();
  }));
  document.getElementById('w-form').onsubmit = async (e) => {
    e.preventDefault();
    await sync.save('study_word', uuid(), { subject: pick.subject || '기타', ...formData(e.target), right_cnt: 0, wrong_cnt: 0, last_quiz: null });
    toast('단어를 추가했어요');
    load();
  };
}

function bind() {
  bindWords();
  document.querySelectorAll('[data-subj]').forEach((b) => (b.onclick = () => { pick.subject = b.dataset.subj; document.querySelectorAll('[data-subj]').forEach((x) => x.classList.toggle('on', x === b)); }));
  document.querySelectorAll('[data-min]').forEach((b) => (b.onclick = () => { pick.minutes = Number(b.dataset.min); document.querySelectorAll('[data-min]').forEach((x) => x.classList.toggle('on', x === b)); }));
  document.getElementById('subj-add').onclick = async () => {
    const name = prompt('과목 이름');
    if (!name || !name.trim()) return;
    await sync.save('study_subject', uuid(), { name: name.trim(), color: COLORS[D.subjects.length % COLORS.length], goal_min: null, sort: D.subjects.length + 1, active: true, memo: null });
    pick.subject = name.trim();
    load();
  };
  document.getElementById('cal-prev').onclick = () => { const [y, m] = calMonth.split('-').map(Number); calMonth = m === 1 ? `${y - 1}-12` : `${y}-${String(m - 1).padStart(2, '0')}`; render(); };
  document.getElementById('cal-next').onclick = () => { const [y, m] = calMonth.split('-').map(Number); calMonth = m === 12 ? `${y + 1}-01` : `${y}-${String(m + 1).padStart(2, '0')}`; render(); };
  document.querySelectorAll('[data-mnav="log"]').forEach((b) => b.addEventListener('click', () => { logMonth = ymAdd(logMonth, Number(b.dataset.d)); render(); }));
  document.getElementById('s-form').onsubmit = async (e) => {
    e.preventDefault();
    if (!pick.subject) return toast('과목을 골라 주세요');
    await sync.save('study_log', uuid(), { study_date: D.today, subject: pick.subject, minutes: pick.minutes, content: e.target.content.value.trim() || null });
    toast(`${pick.subject} ${pick.minutes}분`);
    load();
  };
  document.getElementById('exam-form').onsubmit = async (e) => {
    e.preventDefault();
    const d = formData(e.target);
    await sync.save('schedule_dday', uuid(), { title: d.title, target_date: d.target_date, category: 'STUDY', repeat_type: 'NONE', pinned: false, memo: null });
    load();
  };
  document.querySelectorAll('[data-del-exam]').forEach((b) => (b.onclick = async () => {
    const e = D.exams.find((x) => x.id === b.dataset.delExam);
    if (!confirm(`'${e.title}' 를 지울까요?`)) return;
    await sync.remove('schedule_dday', e.id, { title: e.title, target_date: e.target_date, category: 'STUDY', repeat_type: 'NONE', pinned: false, memo: e.memo ?? null });
    load();
  }));
  document.querySelectorAll('[data-del]').forEach((b) => (b.onclick = async () => {
    const l = D.logs.find((x) => x.id === b.dataset.del);
    if (!confirm('이 공부 기록을 지울까요?')) return;
    await sync.remove('study_log', l.id, { study_date: l.study_date, subject: l.subject, minutes: l.minutes, content: l.content });
    load();
  }));
}

load();
