// 나의 문장: 적고, 오늘의 문장으로 크게 보기
let Q = [];
async function load() {
  Q = (await sync.merge('life_quote', await api.get('/api/quotes'))).sort((a, b) => (b.quote_date || '').localeCompare(a.quote_date || ''));
  const day = Math.floor(Date.now() / 86400000), top = Q[day % (Q.length || 1)];
  document.getElementById('view').innerHTML = `
  ${top ? `<section class="quote-hero"><p>“${esc(top.text)}”</p><small>${esc(top.tag || '')}</small></section>` : ''}
  <section class="card"><form id="q-form" class="inline">
    <label class="field">문장<textarea name="text" required maxlength="500"></textarea></label>
    <div class="fields"><label class="field">꼬리표<input name="tag" maxlength="30"></label><label class="field">날짜<input type="date" name="quote_date" value="${fmt.today()}" required></label></div>
    <div class="row-actions"><button class="btn">남기기</button></div></form></section>
  <section class="card"><ul class="list">${Q.map((q) => `<li><div class="main"><div class="title">${esc(q.text)}</div><div class="sub">${fmt.date(q.quote_date)}${q.tag ? ' · #' + esc(q.tag) : ''}</div></div>
    <button class="icon-btn" data-del="${esc(q.id)}" aria-label="지우기">✕</button></li>`).join('') || '<li class="empty">아직 없어요</li>'}</ul></section>`;
  document.getElementById('q-form').onsubmit = async (e) => { e.preventDefault(); await sync.save('life_quote', uuid(), formData(e.target)); toast('남겼어요'); load(); };
  document.querySelectorAll('[data-del]').forEach((b) => (b.onclick = async () => {
    const q = Q.find((x) => x.id === b.dataset.del);
    if (!confirm('이 문장을 지울까요?')) return;
    await sync.remove('life_quote', q.id, { quote_date: q.quote_date, text: q.text, tag: q.tag ?? null });
    load();
  }));
}
load();
