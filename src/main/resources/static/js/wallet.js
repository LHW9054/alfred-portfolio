// 지갑: 하루 용돈 · 이번 달 남은 돈 · 지출 기록 · 오늘 쓴 것 (12/8: 이번 주·설명 글은 뺌)
// (내 돈 · 고정 수입/지출 · 카드값 · 통계는 가계부 화면 위쪽으로 옮김)
let D = null;
const TXK = { EXPENSE: '지출', INCOME: '수입', TRANSFER: '인출·이체', ADJUST: '잔액 맞춤' };
const CATS = ['식비', '카페·간식', '생활', '교통', '쇼핑', '술·담배', '데이트·선물', '취미', '병원', '기타'];
const gradeCls = (g) => (g?.startsWith('🌟') || g?.startsWith('🟢') ? 'st-good' : g?.startsWith('🟡') ? 'st-warn' : g ? 'st-bad' : '');
const nextMonth = (d) => { const [y, m] = d.split('-').map(Number); return m === 12 ? `${y + 1}-01` : `${y}-${String(m + 1).padStart(2, '0')}`; };
let cat = null;   // 처음엔 가장 많이 쓴 분류
let editId = null;  // 고치는 중인 기록 (12/2: 고치려면 지우고 다시 넣어야 했음)
// 직접 넣은 분류가 목록에 없으면 끝에 붙여서 보이게 (12/2 점검: 목록에 없는 분류는 고를 수 없었음)
const withPicked = (list, v) => (!v || list.includes(v) ? list : [...list, v]);

async function load() {
  D = await api.get('/api/wallet');
  if (!cat) cat = (D.catOrder || CATS)[0];
  D.txs = (await sync.merge('money_tx', D.txs)).sort((a, b) => (b.tx_date || '').localeCompare(a.tx_date || ''));
  render();
}

function render() {
  const b = D.budget;
  const accOpts = (filter) => D.accounts.filter(filter || (() => true)).map((a) => `<option value="${a.id}">${esc(a.name)}</option>`).join('');
  const today = fmt.today();
  const todays = D.txs.filter((t) => t.tx_date === today);

  document.getElementById('view').innerHTML = `
  <section class="card hero-card"><div class="money-hero">
    <div class="label"><span class="dot-st ${b ? gradeCls(b.grade) : ''}"></span>하루 용돈${b ? `<span class="muted" style="margin-left:auto">/ ${fmt.yen(b.daily)}</span>` : ''}</div>
    <div class="big ${b && b.daily - b.spend < 0 ? 'neg' : ''}">${b ? fmt.yen(b.daily - b.spend) : '¥ —'}</div>
    ${b && b.monthLeft != null ? `<div class="week-left"><span class="muted">이번 달 남은 돈</span><b class="${b.monthLeft < 0 ? 'neg' : ''}">${fmt.yen(b.monthLeft)}</b></div>` : ''}
  </div></section>

  <section class="card">
    <form id="tx-form" class="inline">
      <div class="quick-in">
        <input class="big-in" name="amount" inputmode="numeric" placeholder="¥" required aria-label="금액">
        <button class="btn" id="tx-submit">기록</button>
      </div>
      <div class="fields">
        <label class="field" id="acc-label">무엇으로<select name="account_id" id="tx-acc">${accOpts((a) => a.kind !== 'ENVELOPE')}</select></label>
        <label class="field">무엇을<input name="item" maxlength="200"></label>
      </div>
      <div class="chips-in" id="cats">${withPicked(D.catOrder || CATS, cat).map((c) => `<button type="button" data-cat="${esc(c)}" class="${c === cat ? 'on' : ''}">${esc(c)}</button>`).join('')}<button type="button" id="cat-add" title="새 분류">＋</button></div>
      <details class="more"><summary>날짜 · 수입/이체 · 메모</summary>
        <div class="fields" style="margin-top:8px">
          <label class="field">날짜<input type="date" name="tx_date" value="${today}" required></label>
          <label class="field">종류<select name="kind" id="tx-kind"><option value="EXPENSE">지출</option><option value="INCOME">수입</option><option value="TRANSFER">인출·이체</option></select></label>
          <label class="field" id="to-wrap" hidden>어디로<select name="to_account">${accOpts((a) => a.kind !== 'CARD')}</select></label>
          <label class="field">어디서<input name="place" maxlength="100" list="place-list"></label>
          <datalist id="place-list">${(D.placeOrder || []).map((p) => `<option value="${esc(p)}">`).join('')}</datalist>
          <label class="field" id="bill-wrap" hidden>카드값 달<input name="bill_month" type="month"></label>
        </div>
        <div style="display:flex;gap:16px;flex-wrap:wrap">
          <label class="check"><input type="checkbox" name="essential"> 꼭 필요한 지출</label>
          <label class="check"><input type="checkbox" name="planned"> 예정</label>
        </div>
        <label class="field">메모<input name="memo" maxlength="300"></label>
      </details>
    </form>
  </section>

  ${todays.length ? `<section class="card"><div class="card-head"><h2>오늘</h2><span class="muted">${fmt.yen(todays.filter((t) => t.kind === 'EXPENSE' && !t.planned).reduce((s, t) => s + t.amount, 0))}</span></div>
    <ul class="list">${todays.map((t) => `<li style="${t.planned ? 'opacity:.6' : ''}"><div class="main" data-edit="${esc(t.id)}" style="cursor:pointer" title="눌러서 고치기">
      <div class="title">${esc(t.item || t.category || TXK[t.kind])}${t._pending ? ' <span class="pending">●</span>' : ''}</div>
      <div class="sub">${[t.account + (t.kind === 'TRANSFER' ? ' → ' + (t.to || '') : ''), t.category].filter(Boolean).map(esc).join(' · ')}</div></div>
      <b class="num ${t.kind === 'INCOME' ? 'up' : ''}">${t.kind === 'INCOME' ? '+' : t.kind === 'EXPENSE' ? '−' : ''}${fmt.yen(Math.abs(t.amount))}</b>
      <button class="icon-btn" data-del="${esc(t.id)}" aria-label="지우기">✕</button></li>`).join('')}</ul></section>` : ''}`;
  bind();
}

function txData(t) {
  return { tx_date: t.tx_date, kind: t.kind, account_id: t.account_id, to_account: t.to_account, amount: t.amount, place: t.place, item: t.item,
    category: t.category, essential: !!t.essential, planned: !!t.planned, bill_month: t.bill_month, memo: t.memo };
}

function bind() {
  const f = document.getElementById('tx-form');
  const acc = (id) => D.accounts.find((a) => a.id === id);
  // 지갑(현금)을 기본으로
  const cash = D.accounts.find((a) => a.kind === 'CASH');
  if (cash) f.account_id.value = cash.id;
  const bindCats = () => document.querySelectorAll('[data-cat]').forEach((b) => (b.onclick = () => {
    cat = b.dataset.cat;
    document.querySelectorAll('[data-cat]').forEach((x) => x.classList.toggle('on', x === b));
  }));
  bindCats();
  document.getElementById('cat-add').onclick = () => {
    const v = (prompt('새 분류 이름 (한 번 쓰면 다음부터 목록에 나와요)') || '').trim().slice(0, 30);
    if (!v) return;
    cat = v;
    const keep = formData(f);   // 다시 그려도 넣던 값 유지
    render();
    const f2 = document.getElementById('tx-form');
    for (const [k, val] of Object.entries(keep)) if (f2[k] && f2[k].type !== 'checkbox') f2[k].value = val;
  };
  // 금액: 숫자만 · 쉼표 (12/2 점검)
  f.amount.oninput = () => {
    const d = f.amount.value.replace(/[^0-9]/g, '');
    f.amount.value = d ? Number(d).toLocaleString('ja-JP') : '';
  };
  const sync2 = () => {
    const kind = f.kind.value, a = acc(f.account_id.value);
    document.getElementById('to-wrap').hidden = kind !== 'TRANSFER';
    document.getElementById('acc-label').firstChild.textContent = kind === 'INCOME' ? '어디로' : kind === 'TRANSFER' ? '어디서' : '무엇으로';
    const isCard = a && a.kind === 'CARD' && kind !== 'INCOME';
    document.getElementById('bill-wrap').hidden = !isCard;
    if (isCard && !f.bill_month.value) f.bill_month.value = nextMonth(f.tx_date.value.slice(0, 7));
  };
  f.kind.onchange = sync2; f.account_id.onchange = () => { f.bill_month.value = ''; sync2(); }; f.tx_date.onchange = sync2;
  sync2();
  // 오늘 목록의 기록을 누르면 위 칸에 채워서 고치기
  const setEdit = (t) => {
    editId = t ? t.id : null;
    document.getElementById('tx-submit').textContent = t ? '고치기' : '기록';
    document.getElementById('tx-cancel')?.remove();
    if (!t) return;
    f.amount.value = Number(t.amount).toLocaleString('ja-JP');
    f.account_id.value = t.account_id; f.item.value = t.item || ''; f.tx_date.value = t.tx_date; f.kind.value = t.kind;
    f.to_account.value = t.to_account || f.to_account.value; f.place.value = t.place || ''; f.memo.value = t.memo || '';
    f.bill_month.value = t.bill_month || ''; f.essential.checked = !!t.essential; f.planned.checked = !!t.planned;
    if (t.kind === 'EXPENSE' && t.category) {
      cat = t.category;
      if (![...document.querySelectorAll('[data-cat]')].some((x) => x.dataset.cat === cat)) {
        document.getElementById('cat-add').insertAdjacentHTML('beforebegin', `<button type="button" data-cat="${esc(cat)}">${esc(cat)}</button>`);
        bindCats();
      }
      document.querySelectorAll('[data-cat]').forEach((x) => x.classList.toggle('on', x.dataset.cat === cat));
    }
    f.querySelector('details.more').open = true;
    sync2();
    document.getElementById('tx-submit').insertAdjacentHTML('afterend', '<button type="button" class="btn ghost" id="tx-cancel">취소</button>');
    document.getElementById('tx-cancel').onclick = () => { f.reset(); setEdit(null); if (cash) f.account_id.value = cash.id; sync2(); };
    f.scrollIntoView({ behavior: 'smooth', block: 'start' }); f.amount.focus();
  };
  document.querySelectorAll('[data-edit]').forEach((el) => (el.onclick = () => setEdit(D.txs.find((x) => x.id === el.dataset.edit))));
  if (editId) document.getElementById('tx-submit').textContent = '고치기';   // 새 분류 넣느라 다시 그려도 고치는 중 유지
  f.onsubmit = async (e) => {
    e.preventDefault();
    const d = formData(f);
    const a = acc(d.account_id);
    const amount = Math.round(Number(String(d.amount).replace(/[^\d]/g, '')));
    if (!amount) return toast('금액을 넣어 주세요');
    // 맥 연결이 느릴 때 여러 번 눌러도 한 건만 (12/3 후기: 3번 등록)
    if (f.dataset.busy) return;
    f.dataset.busy = '1';
    const btn = document.getElementById('tx-submit'); if (btn) btn.disabled = true;
    try {
    await sync.save('money_tx', editId || uuid(), {
      tx_date: d.tx_date, kind: d.kind, account_id: d.account_id, to_account: d.kind === 'TRANSFER' ? d.to_account : null, amount,
      place: d.place, item: d.item, category: d.kind === 'EXPENSE' ? cat : d.kind === 'INCOME' ? '수입' : null, essential: !!d.essential, planned: !!d.planned,
      bill_month: a && a.kind === 'CARD' && d.kind !== 'INCOME' ? d.bill_month : null, memo: d.memo,
    });
    } finally { delete f.dataset.busy; if (btn) btn.disabled = false; }
    toast(editId ? '고쳤어요' : '기록했어요');
    editId = null;
    load();
  };
  document.querySelectorAll('[data-del]').forEach((btn) => (btn.onclick = async () => {
    const t = D.txs.find((x) => x.id === btn.dataset.del);
    if (!confirm(`'${t.item || t.category || '기록'}' ${fmt.yen(t.amount)} 를 지울까요?`)) return;
    await sync.remove('money_tx', t.id, txData(t));
    load();
  }));
}

load();
