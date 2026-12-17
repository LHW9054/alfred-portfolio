const CLASS = { GI: window.ALFRED_JA_ON ? 'ギ' : '기', NOGI: '노기', OPEN_MAT: '오픈매트', PRIVATE: '개인레슨' };
const BELTS = ['흰띠', '파란띠', '보라띠', '갈색띠', '검은띠'];
let D = null;
let sessMonth = null;        // 수련 기록은 달마다 (12/1 후기: 다음 달이면 다음 달 것만)

let DRILL = null;  // 이번 주 드릴 추천 (기록에서 덜 한 주제)
let BODY = null;   // 현재 몸무게 (파랑띠 진행 표시용)

async function load() {
  const bodyP = api.get('/api/body').catch(() => null);
  [D, DRILL] = await Promise.all([api.get('/api/bjj'), api.get('/api/bjj/drills').catch(() => null)]);
  BODY = await bodyP;
  D.sessions = (await sync.merge('bjj_session', D.sessions)).sort((a, b) => (b.session_date || '').localeCompare(a.session_date || ''));
  D.competitions = (await sync.merge('bjj_competition', D.competitions)).sort((a, b) => (a.comp_date || '').localeCompare(b.comp_date || ''));
  D.week.focus = (await sync.merge('bjj_week', D.week.focus ? [D.week.focus] : [])).find((w) => w.id === D.week.start) || null;
  render();
}

function render() {
  COUNT = null;
  const p = D.profile, s = D.stats;
  document.getElementById('sub').textContent = `${p.started_on} 시작 · ${s.trainingMonths}개월째 (${s.trainingDays}일)`;
  const upcoming = D.competitions.filter((c) => (c.days_left ?? 0) >= 0 || c._pending);
  document.getElementById('view').innerHTML = `
  <div class="grid2" style="margin-bottom:14px">
    <section class="card">
      <div class="card-head"><h2>내 띠</h2></div>
      <div class="big">${esc(p.belt)} <span class="stripes">${[0,1,2,3].map(i => `<i class="${i < p.stripes ? 'on' : ''}"></i>`).join('')}</span></div>
      <p class="muted" style="margin:4px 0 10px">${s.trainingMonths}개월째 · 그랄 ${s.sinceStripeDays ?? '-'}일 전</p>
      <div class="stats">
        <div class="stat"><span>이번 주</span><b>${s.thisWeek}회</b></div>
        <div class="stat"><span>이번 달</span><b>${s.thisMonth}회</b></div>
        <div class="stat"><span>전체 기록</span><b>${s.totalSessions}회</b></div>
        <div class="stat"><span>스파링</span><b>${s.sparringRounds}R</b></div>
      </div>
    </section>

    <section class="card">
      <div class="card-head"><h2>이번 주</h2><b>${D.week.count}회</b></div>
      <div class="week6">${D.week.days.map((d) => `<button class="${d.went ? 'went' : ''} ${d.today ? 'today' : ''}" data-att="${d.date}" ${d.future ? 'disabled' : ''}>${d.dow}<br>${Number(d.date.slice(8))}</button>`).join('')}</div>
      ${progress()}
      ${repeats()}
      <h3 style="font-size:.95rem;margin:14px 0 6px">🎯 이번 주 자세 하나</h3>
      ${D.week.focus ? `<div class="drill"><b>${esc(D.week.focus.title)}</b>${chips(D.week.focus)}${D.week.focus.memo ? `<div class="sub muted" style="white-space:pre-line;margin-top:4px">${esc(D.week.focus.memo)}</div>` : ''}
        <div class="row-actions" style="margin-top:8px"><button class="btn small ${D.week.focus.done ? '' : 'ghost'}" id="focus-done">${D.week.focus.done ? '✅ 했어요' : '⬜ 아직 · 누르면 완료'}</button>
        <button class="btn small ghost" id="focus-edit">바꾸기</button></div></div>` : ''}
      <form id="focus-form" class="inline" ${D.week.focus ? 'hidden' : ''}><div class="fields">
        <label class="field">자세<input name="title" required maxlength="100" value="${esc(D.week.focus?.title || '')}"></label>
        <label class="field">메모<input name="memo" maxlength="500" value="${esc(D.week.focus?.memo || '')}"></label>
      </div><div class="row-actions"><button class="btn">이번 주 자세로</button></div></form>
      ${D.weeks.filter((w) => w.id !== D.week.start).length ? `<details style="margin-top:8px"><summary>지난 주 자세</summary><ul class="list">${D.weeks.filter((w) => w.id !== D.week.start).map((w) => `
        <li><div class="main"><div class="title">${w.done ? '✅' : '⬜'} ${esc(w.title)}</div><div class="sub">${fmt.date(w.week_start)} 주</div></div></li>`).join('')}</ul></details>` : ''}
      ${curriculum()}
    </section>
  </div>

  ${DRILL ? `<section class="card"><div class="card-head"><h2>💡 이번 주 드릴 추천</h2><span class="muted">최근 ${DRILL.days}일 기록에서 덜 한 주제</span></div>
    <p style="margin:0 0 10px"><b>${esc(DRILL.focus)}</b></p><div class="grid3">${DRILL.drills.map((x) => `<div class="drill"><span class="reps">${esc(x.reps)}</span><b>${esc(x.name)}</b><div class="sub muted">${esc(x.why)}</div><div style="margin-top:4px;font-size:.88rem">${esc(x.how)}</div></div>`).join('')}</div>
    <p class="note">${esc(DRILL.note)}</p></section>` : ''}

  <section class="card">
    <div class="card-head"><h2>수련 기록</h2>
      <div class="row-actions">
        <a class="btn small ghost" href="/api/bjj/report.docx?lang=${window.ALFRED_JA_ON ? 'ja' : 'ko'}" download>📄 요약 문서</a>
        ${ON_MAC ? `<button class="btn small ghost" id="body-save">📁 몸관리 폴더에 저장</button>
        <button class="btn small ghost" id="body-mail" aria-label="메일로 보내기">✉️</button>` : ''}
      </div></div>
    <details id="session-box"><summary>＋ 자세히 기록</summary>
    <form id="session-form" class="inline" style="margin-top:8px">
      <div class="fields">
        <label class="field">날짜<input type="date" name="session_date" value="${fmt.today()}" required></label>
        <label class="field check-field"><input type="checkbox" name="took_class" checked> 🥋 수업 들었어요</label>
        <label class="field">🤼 스파링 (몇 번)<input type="number" name="sparring_rounds" min="0" inputmode="numeric" placeholder="0"></label>
      </div>
      <label class="field">메모<textarea name="memo"></textarea></label>
      <details style="margin:6px 0"><summary class="muted">더 적기 (기술·수업 종류·시간)</summary><div class="fields" style="margin-top:6px">
        <label class="field">연습한 기술<input name="techniques" maxlength="500" placeholder="예: 암바, 트라이앵글"></label>
        <label class="field">스파링 메모<input name="sparring_note" maxlength="500"></label>
        <label class="field">수업<select name="class_type">${Object.entries(CLASS).filter(([k]) => k !== 'NOGI').map(([k, v]) => `<option value="${k}">${v}</option>`).join('')}</select></label>
        <label class="field">시간(분)<input type="number" name="duration_min" min="0" value="90" inputmode="numeric"></label>
      </div></details>
      <input type="hidden" name="id">
      <div class="row-actions"><button type="button" class="btn ghost" id="session-cancel" hidden>취소</button><button class="btn">기록하기</button></div>
    </form></details>
    <ul class="list" id="sessions" style="margin-top:10px"></ul>
  </section>

  <section class="card" id="comp">
    <div class="card-head"><h2>대회 D-day</h2></div>
    <div class="dday-grid" style="margin-bottom:12px">${upcoming.length ? upcoming.map((c) => `
      <div class="dday pinned"><button class="icon-btn" data-del-comp="${esc(c.id)}" title="삭제">✕</button>
        <div class="label">${esc(c.dday || '저장 대기')}</div><div class="t">${esc(c.name)}</div>
        <div class="d">${esc(c.comp_date)}${c.location ? ' · ' + esc(c.location) : ''}</div>${c.division ? `<div class="d">${esc(c.division)}</div>` : ''}</div>`).join('')
      : '<p class="empty">등록된 대회가 없어요.</p>'}</div>
    <form id="comp-form" class="inline">
      <div class="fields">
        <label class="field">대회 이름<input name="name" required maxlength="100"></label>
        <label class="field">날짜<input type="date" name="comp_date" required></label>
        <label class="field">장소<input name="location" maxlength="100"></label>
        <label class="field">디비전<input name="division" maxlength="100"></label>
      </div>
      <div class="row-actions"><button class="btn">대회 등록</button></div>
    </form>
    ${D.competitions.filter((c) => (c.days_left ?? 0) < 0 && !c._pending).length ? `<details style="margin-top:8px"><summary>지난 대회</summary><ul class="list">${
      D.competitions.filter((c) => (c.days_left ?? 0) < 0 && !c._pending).map((c) => `<li><div class="main"><div class="title">${esc(c.name)}</div>
      <div class="sub">${esc(c.comp_date)} ${esc(c.result || '')}</div></div><button class="icon-btn" data-del-comp="${esc(c.id)}">✕</button></li>`).join('')}</ul></details>` : ''}
  </section>`;
  renderSessions();
  bind();
}

function renderSessions() {
  const today = fmt.today();
  sessMonth ||= today.slice(0, 7);
  const list = D.sessions.filter((s) => (s.session_date || '').startsWith(sessMonth));
  document.getElementById('sessions').innerHTML = `<li style="border:0;justify-content:center">${monthNav('sess', sessMonth, today)}</li>` + (list.length ? list.map((s) => `
    <li><div class="main"><div class="title">${fmt.date(s.session_date)} · ${CLASS[s.class_type] || esc(s.class_type)}
      ${s.duration_min ? `<span class="muted">${s.duration_min}분</span>` : ''} ${s.took_class === false || s.took_class === 0 ? '<span class="muted">· 수업 ✗</span>' : '<span class="muted">· 수업 ✓</span>'} ${s.sparring_rounds ? `<span class="muted">· 스파링 ${s.sparring_rounds}번</span>` : ''}
      ${s._pending ? '<span class="pending">저장 대기</span>' : ''}</div>
      ${s.techniques ? `<div class="sub">🧩 ${esc(s.techniques)}</div>` : ''}
      ${s.sparring_note ? `<div class="sub">🤼 ${esc(s.sparring_note)}</div>` : ''}
      ${s.memo ? `<div class="sub">📝 ${esc(s.memo)}</div>` : ''}</div>
      <button class="icon-btn" data-edit="${esc(s.id)}" title="수정">✎</button><button class="icon-btn" data-del="${esc(s.id)}" title="삭제">✕</button></li>`).join('')
    : '<li class="empty">이 달은 기록이 없어요</li>');
  document.querySelectorAll('[data-mnav="sess"]').forEach((b) => b.addEventListener('click', () => { sessMonth = ymAdd(sessMonth, Number(b.dataset.d)); renderSessions(); bind(); }));
}

function bind() {
  // 주짓수 기록은 바탕화면 몸관리 도전표에 모음 (맥에서만 · 12/8 후기)
  if (ON_MAC) {
    document.getElementById('body-save').onclick = async () => { try { toast((await api.post('/api/body/save-folder')).message); } catch (_) {} };
    document.getElementById('body-mail').onclick = async (e) => { const b = e.currentTarget; b.disabled = true; try { toast(`${(await api.post('/api/mail/body')).to} 로 보냈어요 ✉️`); } catch (_) {} b.disabled = false; };
  }
  document.querySelectorAll('[data-att]').forEach((b) => (b.onclick = async () => {
    const day = b.dataset.att;
    const mine = D.sessions.filter((s) => s.session_date === day);
    if (mine.length) {
      const quick = mine.filter((s) => s.id === `att-${day}` && !s.memo && !s.techniques && !s.sparring_rounds && !s.sparring_note);
      if (!quick.length) return toast('이 날은 자세한 기록이 있어요. 아래 목록에서 고쳐 주세요.');
      const { id, updated_at, deleted, _pending, ...data } = quick[0];
      await sync.remove('bjj_session', id, data);
      toast(`${fmt.date(day)} 표시를 지웠어요`);
    } else {
      await sync.save('bjj_session', `att-${day}`, { session_date: day, class_type: 'GI', duration_min: 90, took_class: true, techniques: null, sparring_rounds: null, sparring_note: null, memo: null });
      toast(`${fmt.date(day)} 갔어요 🥋`);
    }
    load();
  }));
  const focusSave = async (data) => { await sync.save('bjj_week', D.week.start, { week_start: D.week.start, ...data }); load(); };
  document.getElementById('focus-form').onsubmit = (e) => { e.preventDefault(); const d = formData(e.target); focusSave({ title: d.title, memo: d.memo, done: !!D.week.focus?.done }); };
  if (D.week.focus) {
    document.getElementById('focus-done').onclick = () => focusSave({ title: D.week.focus.title, memo: D.week.focus.memo ?? null, done: !D.week.focus.done });
    document.getElementById('focus-edit').onclick = () => (document.getElementById('focus-form').hidden ^= 1);
  }
  const sf = document.getElementById('session-form');
  sf.took_class.onchange = () => { sf.class_type.value = sf.took_class.checked ? 'GI' : 'OPEN_MAT'; };   // 수업 없이 스파링만 = 오픈매트 (12/1 후기)
  sf.onsubmit = async (e) => {
    e.preventDefault();
    const f = formData(sf);
    const id = f.id || `att-${f.session_date}`;   // 하루 한 건 (출석 버튼·폰과 같은 id)
    delete f.id;
    await sync.save('bjj_session', id, f);
    await load();
    toast(nthText(id) || '수련을 기록했어요 🥋', 5000);
  };
  document.getElementById('session-cancel').onclick = () => render();
  document.querySelectorAll('[data-edit]').forEach((b) => (b.onclick = () => {
    const s = D.sessions.find((x) => x.id === b.dataset.edit);
    for (const el of sf.elements) if (el.name && s[el.name] !== undefined) { if (el.type === 'checkbox') el.checked = !(s[el.name] === false || s[el.name] === 0); else el.value = s[el.name] ?? ''; }
    sf.querySelector('button.btn:not(.ghost)').textContent = '수정 저장';
    document.getElementById('session-cancel').hidden = false;
    document.getElementById('session-box').open = true;
    sf.scrollIntoView({ behavior: 'smooth' });
  }));
  document.querySelectorAll('[data-del]').forEach((b) => (b.onclick = async () => {
    const s = D.sessions.find((x) => x.id === b.dataset.del);
    if (!confirm(`${s.session_date} 수련 기록을 지울까요?`)) return;
    const { id, updated_at, deleted, _pending, ...data } = s;
    await sync.remove('bjj_session', id, data);
    load();
  }));
  document.getElementById('comp-form').onsubmit = async (e) => {
    e.preventDefault();
    await sync.save('bjj_competition', uuid(), formData(e.target));
    toast('대회를 등록했어요');
    load();
  };
  document.querySelectorAll('[data-del-comp]').forEach((b) => (b.onclick = async () => {
    const c = D.competitions.find((x) => x.id === b.dataset.delComp);
    if (!confirm(`'${c.name}' 대회를 지울까요?`)) return;
    const { id, updated_at, deleted, _pending, days_left, dday, ...data } = c;
    await sync.remove('bjj_competition', id, data);
    load();
  }));
}

load();


/** 앞으로의 주 테마 (도장이 달마다 알려 주는 주별 테마를 직접 넣음 · 예전 파랑띠 커리큘럼은 12/1 에 지움). 달마다 접어 두고, 이번 달은 펼쳐 둠 */
function curriculum() {
  const plan = (D.plan || []).filter((w) => w.id !== D.week.start);
  if (!plan.length) return '';
  const byMonth = {};
  plan.forEach((w) => { (byMonth[w.week_start.slice(0, 7)] ||= []).push(w); });
  const months = Object.keys(byMonth);
  return `<h3 style="font-size:.95rem;margin:16px 0 6px">📅 앞으로의 주 테마 · ${plan.length}주</h3>` + months.map((ym, i) => `
    <details class="cur-month" ${i === 0 ? 'open' : ''}><summary><b>${ym.slice(0, 4)}년 ${Number(ym.slice(5))}월</b> <span class="muted">· ${esc(byMonth[ym][0].title)}${byMonth[ym].length > 1 ? ' 외' : ''}</span></summary>
      ${byMonth[ym].map((w) => `<div class="drill" style="margin-top:6px"><b>${fmt.date(w.week_start)} 주 · ${esc(w.title)}</b>
        ${chips(w)}
        ${w.memo ? `<div class="sub muted" style="white-space:pre-line;margin-top:4px">${esc(w.memo)}</div>` : ''}</div>`).join('')}
    </details>`).join('');
}


/** 파랑띠 진행: 커리큘럼 몇 주째 · 이번 주 출석(목표 3회) · 몸무게(이번 주 목표와 비교) */
function progress() {
  const all = [...(D.weeks || []), ...(D.plan || [])].filter((w) => /목표 [\d.]+kg/.test(w.memo || ''))
    .sort((a, b) => a.week_start.localeCompare(b.week_start));
  const went = D.week.count, goal = 3;
  // 커리큘럼(목표 kg 이 적힌 주)이 앞으로 없으면 이번 주 출석만
  if (!all.length || !(D.plan || []).some((w) => /목표 [\d.]+kg/.test(w.memo || ''))) {
    return `<div class="bjj-prog"><div class="stat"><span>이번 주 출석</span><b>${went}/${goal}회 ${went >= goal ? '✅' : ''}</b></div></div>`;
  }
  const cur = all.filter((w) => w.week_start <= D.week.start).pop() || all[0];
  const idx = all.indexOf(cur) + (cur.week_start <= D.week.start ? 1 : 0);
  const target = Number((cur.memo.match(/목표 ([\d.]+)kg/) || [])[1]);
  const kg = BODY && BODY.latest;
  const diff = kg && target ? Math.round((kg - target) * 10) / 10 : null;
  const pct = (v) => Math.max(0, Math.min(100, v));
  return `<div class="bjj-prog">
    <div class="row-between"><b>🥋 파랑띠까지</b><span class="muted">${idx}/${all.length}주</span></div>
    <div class="bar"><i style="width:${pct(idx / all.length * 100)}%"></i></div>
    <div class="grid2" style="gap:8px;margin-top:8px">
      <div class="stat"><span>이번 주 출석</span><b>${went}/${goal}회 ${went >= goal ? '✅' : ''}</b></div>
      <div class="stat"><span>몸무게 · 이번 주 목표 ${target || '—'}kg</span><b>${kg ? kg + 'kg' : '—'}
        ${diff == null ? '' : `<small style="color:${diff <= 0 ? 'var(--good)' : 'var(--warn)'}">${diff > 0 ? '+' : ''}${diff}</small>`}</b></div>
    </div></div>`;
}


/** 반복 자세 세기: 커리큘럼 전체 + 수련 기록의 '연습한 기술'에서 같은 자세가 몇 번째인지 */
const MOVES = ['새우빼기', '브릿지', '업아', '엘보-니', '프레임', '터틀', '클로즈드 가드', '하프가드', '니실드', '언더훅', '크로스페이스',
  '사이드', '마운트', '니온벨리', '백테이크', '시트벨트', '암바', '트라이앵글', '기무라', '아메리카나', '오모플라타', '에제키엘', '크로스 칼라 초크',
  '보우앤애로우', '베이스볼 초크', '클락 초크', '힙범프', '시저 스윕', '플라워', '버터플라이', '스파이더', '라쏘', '데라히바', '싱글 X', '베림보',
  '토레안도', '니 슬라이스', '오버-언더', '스택', '더블 렉', '싱글 렉', '오소토가리', '가드 풀', '히치하이커', '풋락', '라이브', '스파링'];
const norm = (t) => (t || '').replace(/\s/g, '');
function movesIn(text) {
  const t = norm(text);
  return MOVES.filter((m) => t.includes(norm(m)));
}
let COUNT = null;
function counts() {
  if (COUNT) return COUNT;
  const weeks = [...(D.weeks || []), ...(D.plan || [])].sort((a, b) => a.week_start.localeCompare(b.week_start));
  const nth = {}, total = {}, done = {}, run = {};
  weeks.forEach((w) => {
    nth[w.id] = movesIn(w.title + ' ' + (w.memo || '')).map((m) => {
      run[m] = (run[m] || 0) + 1; total[m] = (total[m] || 0) + 1;
      if (w.week_start <= D.week.start) done[m] = (done[m] || 0) + 1;
      return [m, run[m]];
    });
  });
  const cls = {};
  (D.sessions || []).forEach((s) => movesIn((s.techniques || '') + ' ' + (s.memo || '')).forEach((m) => { cls[m] = (cls[m] || 0) + 1; }));
  return (COUNT = { nth, total, done, cls });
}
function chips(w) {
  const c = counts(), list = (c.nth[w.id] || []).filter(([m]) => c.total[m] > 1);
  return list.length ? `<div class="rep-chips">${list.map(([m, n]) => `<span>${esc(m)} ${n}/${c.total[m]}번째</span>`).join('')}</div>` : '';
}
function repeats() {
  const c = counts();
  const keys = Object.keys({ ...c.total, ...c.cls }).filter((m) => (c.total[m] || 0) + (c.cls[m] || 0) > 1)
    .sort((a, b) => ((c.total[b] || 0) + (c.cls[b] || 0)) - ((c.total[a] || 0) + (c.cls[a] || 0)));
  if (!keys.length) return '';
  return `<details class="rep-card"><summary><b>🔁 반복하는 자세</b> <span class="muted">· ${keys.length}개 · 많이 하는 순</span></summary>
    <div class="rep-list">${keys.map((m) => `<div><b>${esc(m)}</b><span class="muted">지금까지 ${c.done[m] || 0}번 / 전체 ${c.total[m] || 0}번${c.cls[m] ? ` · 수업 기록 ${c.cls[m]}번` : ''}</span></div>`).join('')}</div></details>`;
}


/** 저장 직후: "12번째 수련 · 스파링 누적 30번 · 암바 5번째!" */
function nthText(id) {
  const asc = [...D.sessions].sort((a, b) => (a.session_date || '').localeCompare(b.session_date || ''));
  const i = asc.findIndex((s) => s.id === id);
  if (i < 0) return '';
  const me = asc[i], parts = [`🥋 ${i + 1}번째 수련`];
  if (me.took_class !== false && me.took_class !== 0) parts.push(`수업 누적 ${asc.filter((s) => s.took_class !== false && s.took_class !== 0).length}번`);
  if (me.sparring_rounds) parts.push(`스파링 누적 ${asc.reduce((n, s) => n + (Number(s.sparring_rounds) || 0), 0)}번`);
  movesIn((me.techniques || '') + ' ' + (me.memo || '')).forEach((m) => {
    parts.push(`${m} ${asc.slice(0, i + 1).filter((s) => movesIn((s.techniques || '') + ' ' + (s.memo || '')).includes(m)).length}번째!`);
  });
  return parts.join(' · ');
}
