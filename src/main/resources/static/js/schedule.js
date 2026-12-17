// 일정 · D-day · 폰 캘린더 구독(ICS)
let D = null;
let calYm = null;
const REMIND = [['', '알림 없음'], ['0', '정각'], ['10', '10분 전'], ['30', '30분 전'], ['60', '1시간 전'], ['1440', '하루 전']];
const CAT = { EXAM: '📝 시험', BJJ: '🥋 주짓수', MONEY: '💴 돈', BODY: '💪 몸', ETC: '📌 기타' };

async function load() {
  D = await api.get('/api/schedule');
  D.events = (await sync.merge('schedule_event', D.events)).sort((a, b) => (a.start_at || '').localeCompare(b.start_at || ''));
  render();
}

function eventLi(e) {
  return `<li><span class="time">${e.all_day ? '종일' : esc((e.start_at || '').slice(11, 16))}</span>
    <div class="main"><div class="title" style="${e.done ? 'text-decoration:line-through;color:var(--muted)' : ''}">${esc(e.title)}
      ${e.remind_min != null ? `<span class="muted">🔔${REMIND.find((r) => r[0] === String(e.remind_min))?.[1] || e.remind_min + '분 전'}</span>` : ''}
      ${e._pending ? '<span class="pending">저장 대기</span>' : ''}</div>${e.memo ? `<div class="sub">${esc(e.memo)}</div>` : ''}</div>
    <button class="icon-btn" data-done="${esc(e.id)}" title="완료">${e.done ? '↺' : '✓'}</button>
    <button class="icon-btn" data-del="${esc(e.id)}" title="삭제">✕</button></li>`;
}

/** 달력: 일정은 파랑, D-day 는 금색 */
function monthGrid() {
  const [y, m] = calYm.split('-').map(Number), pad = (new Date(y, m - 1, 1).getDay() + 6) % 7, last = new Date(y, m, 0).getDate(), by = {};
  for (const e of D.events) (by[(e.start_at || '').slice(0, 10)] ||= []).push(['e', e.title]);
  for (const x of D.ddays) (by[x.next_date] ||= []).push(['d', x.title]);
  return `<div class="month">${[...'월화수목금토일'].map((h) => `<div class="h">${h}</div>`).join('')}${'<div></div>'.repeat(pad)}${Array.from({ length: last }, (_, i) => {
    const k = `${calYm}-${String(i + 1).padStart(2, '0')}`, list = by[k] || [];
    return `<div class="c ${k === D.today ? 'today' : ''}"><b>${i + 1}</b>${list.slice(0, 3).map(([t, n]) => `<span class="${t}" title="${esc(n)}">${esc(n)}</span>`).join('')}${list.length > 3 ? `<small>+${list.length - 3}</small>` : ''}</div>`;
  }).join('')}</div>`;
}

function render() {
  calYm ||= D.today.slice(0, 7);
  const today = D.today;
  const upcoming = D.events.filter((e) => (e.start_at || '').slice(0, 10) >= today);
  const past = D.events.filter((e) => (e.start_at || '').slice(0, 10) < today).reverse();
  const groups = {};
  for (const e of upcoming) (groups[e.start_at.slice(0, 10)] ||= []).push(e);
  const feed = D.feed;

  document.getElementById('sub').textContent = `오늘 ${today}`;
  document.getElementById('view').innerHTML = `
  <section class="card">
    <div class="card-head"><h2>할 일 · 일정 추가</h2></div>
    <form id="e-form" class="inline">
      <label class="field">무엇을<input name="title" required maxlength="100" placeholder="예: 카드값 확인, 병원"></label>
      <div class="fields">
        <label class="field">날짜<input type="date" name="date" value="${today}" required></label>
        <label class="field">시간<input type="time" name="time" value="09:00"></label>
        <label class="field">알림<select name="remind_min">${REMIND.map(([v, t]) => `<option value="${v}" ${v === '10' ? 'selected' : ''}>${t}</option>`).join('')}</select></label>
      </div>
      <label class="check"><input type="checkbox" name="all_day"> 하루 종일</label>
      <label class="field">메모<input name="memo" maxlength="500"></label>
      <div class="row-actions"><button class="btn">추가</button></div>
    </form>
  </section>

  <section class="card"><div class="card-head"><div class="row-actions"><button class="btn small ghost" data-cal="-1" aria-label="지난달">‹</button><b>${calYm.slice(0, 4)}년 ${Number(calYm.slice(5))}월</b><button class="btn small ghost" data-cal="1" aria-label="다음 달">›</button></div></div>${monthGrid()}</section>

  <section class="card">
    <div class="card-head"><h2>다가오는 일정</h2></div>
    ${Object.keys(groups).length ? Object.entries(groups).map(([d, list]) => `<h3 style="font-size:.9rem;margin:10px 0 0;color:var(--muted)">${d === today ? '오늘 ' : ''}${fmt.date(d)}</h3>
      <ul class="list">${list.map(eventLi).join('')}</ul>`).join('') : '<p class="empty">다가오는 일정이 없어요.</p>'}
    ${past.length ? `<details><summary>지난 일정 ${past.length}개</summary><ul class="list">${past.slice(0, 50).map((e) => eventLi(e).replace('<span class="time">', `<span class="time">${fmt.date(e.start_at)} `)).join('')}</ul></details>` : ''}
  </section>

  <section class="card" id="dday">
    <div class="card-head"><h2>D-day</h2><span class="muted">대회·몸무게 목표도 자동으로 모여요</span></div>
    <div class="dday-grid" style="margin-bottom:12px">${D.ddays.length ? D.ddays.map((x) => `
      <div class="dday ${x.pinned ? 'pinned' : ''}" style="${x.days_left < 0 ? 'opacity:.55' : ''}">
        ${x.source === 'dday' ? `<button class="icon-btn" data-del-dday="${esc(x.id)}">✕</button>` : ''}
        <div class="label">${esc(x.dday)}</div><div class="t">${esc(x.title)}</div>
        <div class="d">${esc(x.next_date)}${x.repeat_type === 'MONTHLY' ? ' · 매월' : x.repeat_type === 'YEARLY' ? ' · 매년' : ''}</div></div>`).join('')
      : '<p class="empty">D-day 가 없어요.</p>'}</div>
    <form id="d-form" class="inline">
      <div class="fields">
        <label class="field">제목<input name="title" required maxlength="100" placeholder="예: JLPT N2"></label>
        <label class="field">날짜<input type="date" name="target_date" required></label>
        <label class="field">분류<select name="category">${Object.entries(CAT).map(([k, v]) => `<option value="${k}" ${k === 'ETC' ? 'selected' : ''}>${v}</option>`).join('')}</select></label>
        <label class="field">반복<select name="repeat_type"><option value="NONE">없음</option><option value="MONTHLY">매월</option><option value="YEARLY">매년</option></select></label>
      </div>
      <label class="check"><input type="checkbox" name="pinned"> 강조</label>
      <div class="row-actions"><button class="btn ghost">D-day 추가</button></div>
    </form>
  </section>

  <section class="card">
    <div class="card-head"><h2>📱 폰 캘린더로 알림 받기</h2></div>
    <p style="margin-top:0">아래 주소를 폰 캘린더에 <b>구독</b>으로 한 번 등록하면, 여기서 만든 일정·D-day·대회가 폰 캘린더에 들어가고
      <b>맥이 꺼져 있어도 폰이 직접 알림</b>을 울려요. (새 일정은 폰이 맥에 연결될 때 받아 와요)</p>
    ${feed.urls.length ? feed.urls.map((u) => `<code class="code" style="margin-bottom:6px">${esc(u)}</code>`).join('') : `<code class="code">webcal://(맥 주소):8100${esc(feed.path)}</code>`}
    <div class="row-actions" style="justify-content:flex-start;margin-top:8px">
      <button class="btn small ghost" id="copy-feed">주소 복사</button>
      ${feed.urls[0] ? `<a class="btn small blue" href="${esc(feed.urls[0])}">이 기기에서 구독</a>` : ''}
    </div>
    <details style="margin-top:8px"><summary>아이폰에서 등록하는 방법</summary>
      <ol style="margin:6px 0;padding-left:20px;font-size:.9rem">
        <li>폰이 맥과 같은 와이파이에 있을 때, 폰 Safari 로 이 화면을 열고 <b>이 기기에서 구독</b>을 누르세요.</li>
        <li>또는 설정 → 캘린더 → 계정 → 계정 추가 → 기타 → <b>구독 캘린더 추가</b> → 위 주소 붙여넣기</li>
        <li>등록 화면의 <b>'알림 제거'는 끄세요</b> (켜면 알림이 안 울려요).</li>
      </ol>
      <p class="note">주소 안의 긴 문자는 비밀번호 같은 역할이에요. 다른 사람에게 보내지 마세요.</p>
    </details>
  </section>`;
  bind();
}

function bind() {
  document.querySelectorAll('[data-cal]').forEach((b) => (b.onclick = () => { calYm = ymAdd(calYm, Number(b.dataset.cal)); render(); }));
  document.getElementById('e-form').onsubmit = async (e) => {
    e.preventDefault();
    const f = formData(e.target);
    const time = f.all_day || !f.time ? '00:00' : f.time;
    await sync.save('schedule_event', uuid(), {
      title: f.title, start_at: `${f.date}T${time}`, end_at: null, all_day: !!f.all_day,
      remind_min: f.remind_min === null || f.all_day ? null : Number(f.remind_min), memo: f.memo, done: false,
    });
    toast('일정을 추가했어요 🗓');
    load();
  };
  const find = (id) => D.events.find((x) => x.id === id);
  const data = (e) => ({ title: e.title, start_at: e.start_at, end_at: e.end_at, all_day: !!e.all_day, remind_min: e.remind_min, memo: e.memo, done: !!e.done });
  document.querySelectorAll('[data-done]').forEach((b) => (b.onclick = async () => {
    const e = find(b.dataset.done);
    await sync.save('schedule_event', e.id, { ...data(e), done: !e.done });
    load();
  }));
  document.querySelectorAll('[data-del]').forEach((b) => (b.onclick = async () => {
    const e = find(b.dataset.del);
    if (!confirm(`'${e.title}' 일정을 지울까요?`)) return;
    await sync.remove('schedule_event', e.id, data(e));
    load();
  }));
  document.getElementById('d-form').onsubmit = async (e) => {
    e.preventDefault();
    await sync.save('schedule_dday', uuid(), formData(e.target));
    toast('D-day 를 추가했어요');
    load();
  };
  document.querySelectorAll('[data-del-dday]').forEach((b) => (b.onclick = async () => {
    const d = D.ddays.find((x) => x.id === b.dataset.delDday);
    if (!confirm(`'${d.title}' D-day 를 지울까요?`)) return;
    await sync.remove('schedule_dday', d.id, { title: d.title, target_date: d.target_date, category: d.category, repeat_type: d.repeat_type, pinned: !!d.pinned, memo: d.memo });
    load();
  }));
  document.getElementById('copy-feed').onclick = async () => {
    const u = D.feed.urls[0] || location.origin.replace(/^http/, 'webcal') + D.feed.path;
    try { await navigator.clipboard.writeText(u); toast('복사했어요'); } catch (_) { prompt('이 주소를 복사하세요', u); }
  };
}

load();
