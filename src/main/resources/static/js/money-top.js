// 가계부 위쪽: ① 내 돈(잔고 바로 고치기) ② 고정 수입·지출 체크 ③ 카드값 ④ 통계 그래프 + 기록
// 지갑 화면에서 옮겨 옴. 데이터는 /api/wallet, 저장은 sync.save (맥이 없으면 폰에 보관)
const MT = { D: null, recMonth: null };
const mtTXK = { EXPENSE: '지출', INCOME: '수입', TRANSFER: '인출·이체', ADJUST: '잔액 맞춤' };
const mtYm = (d) => d.slice(0, 7);
const mtYmAdd = (ym, n) => { const [y, m] = ym.split('-').map(Number); const d = new Date(y, m - 1 + n, 1); return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}`; };
const mtNum = (v) => Math.round(Number(String(v ?? '').replace(/[^\d-]/g, ''))) || 0;

async function mtLoad() {
  try { MT.D = await api.get('/api/wallet'); } catch (_) { return; }
  MT.D.txs = (await sync.merge('money_tx', MT.D.txs)).sort((a, b) => (b.tx_date || '').localeCompare(a.tx_date || ''));
  mtRender();
}

function mtRender() {
  const D = MT.D;
  const el = document.getElementById('top');
  if (!el || !D) return;
  MT.recMonth ||= mtYm(fmt.today());
  const mine = D.accounts.filter((a) => a.kind !== 'CARD');
  // 엔화 · 원화 나눠서 (후기 12/1)
  const jp = D.fixed.filter((f) => f.currency !== 'KRW');
  const ins = jp.filter((f) => f.flow === 'IN');
  const outs = jp.filter((f) => f.flow !== 'IN');
  const krw = D.fixed.filter((f) => f.currency === 'KRW');
  const money = (f, v) => (f.currency === 'KRW' ? fmt.won(v) : fmt.yen(v));

  // 최근 6개월 지출
  const months = Array.from({ length: 6 }, (_, i) => mtYmAdd(mtYm(fmt.today()), i - 5));
  const spendOf = (ym) => D.txs.filter((t) => t.kind === 'EXPENSE' && !t.planned && (t.tx_date || '').startsWith(ym)).reduce((s, t) => s + t.amount, 0);
  const ms = months.map((m) => [m, spendOf(m)]);
  const maxM = Math.max(1, ...ms.map((x) => x[1]));
  const cats = Object.entries(D.byCategory || {}).sort((x, y) => y[1] - x[1]);
  const monthTx = D.txs.filter((t) => (t.tx_date || '').startsWith(MT.recMonth));
  const groups = {};
  for (const t of monthTx) (groups[t.tx_date] ||= []).push(t);

  el.innerHTML = `
  <section class="card">
    <div class="card-head"><h2>내 돈</h2><button class="btn small ghost" id="acc-add">+ 계좌</button></div>
    ${mine.map((a) => `<div class="acc-row"><span class="name">${esc(a.name)}</span>
      <input class="bal" inputmode="numeric" data-bal="${esc(a.id)}" value="${fmt.num(a.balance)}" aria-label="${esc(a.name)} 잔고"></div>`).join('')
      || '<p class="empty">계좌를 추가해 주세요</p>'}
  </section>

  ${(() => { const main = D.accounts.find((x) => x.role === 'SAVE'), b = D.budget || {}, r = b.pocketToLiving || 0;
    D.livingNeed && (D.livingNeed.rest = D.livingNeed.deposit > 0 || (r > 0 && main && main.balance >= (b.mainKeep || 0) + (b.pocketCash || 0) + r) ? r : 0); return ''; })()}
  ${D.livingNeed ? `<section class="card">
    <div class="card-head"><h2>💸 생활비통장에서 나갈 돈</h2></div>
    <div class="big" style="font-size:2rem;font-weight:800">${fmt.yen(D.livingNeed.need)}</div>
    <div class="acc-row"><span class="name">생활비통장</span><b class="num">${fmt.yen(D.livingNeed.balance)}</b></div>
    ${D.budget && D.budget.saveShort > 0 ? `<div class="muted neg" style="font-size:.85rem">⚠️ 이번 월급으로는 ${fmt.yen(D.budget.saveShort)} 모자라요 — 그만큼 저금(MAIN)에서 써야 해요</div>` : ''}
    ${D.livingNeed.deposit + D.livingNeed.rest > 0 ? `<div class="acc-row"><span class="name"><b>넣을 돈</b>${D.livingNeed.rest ? ` <span class="muted">(나갈 돈 ${fmt.yen(D.livingNeed.deposit)} + 용돈 자투리 ${fmt.yen(D.livingNeed.rest)} · 급여통장 는 만 엔 단위)</span>` : ''}</span><b class="num neg">${fmt.yen(D.livingNeed.deposit + D.livingNeed.rest)}</b></div>`
      : `<div class="acc-row"><span class="name">남는 돈</span><b class="num">${fmt.yen(D.livingNeed.left)}</b></div>`}
  </section>` : ''}

  <section class="card">
    <div class="card-head"><h2>고정 수입·지출</h2><span class="muted">${Number(fmt.today().slice(5, 7))}월</span></div>
    ${ins.length ? `<div class="sec-title">🇯🇵 수입</div>${ins.map((f) => mtFixRow(f, money)).join('')}` : ''}
    ${outs.length ? `<div class="sec-title" style="margin-top:8px">🇯🇵 고정지출</div>${outs.map((f) => mtFixRow(f, money)).join('')}` : ''}
    ${krw.length ? `<div class="sec-title" style="margin-top:8px">🇰🇷 원화</div>${krw.map((f) => mtFixRow(f, money)).join('')}` : ''}
    <details style="margin-top:6px"><summary>항목 추가</summary>
      <form id="fixed-form" class="inline" style="margin-top:8px"><div class="fields">
        <label class="field">이름<input name="name" required maxlength="50"></label>
        <label class="field">들어옴/나감<select name="flow"><option value="IN">들어오는 돈</option><option value="OUT">나가는 돈</option></select></label>
        <label class="field">금액<input name="amount" inputmode="numeric"></label>
        <label class="field">통화<select name="currency"><option value="JPY">엔</option><option value="KRW">원</option></select></label>
        <label class="field">몇 일쯤<input name="pay_day" type="number" min="1" max="31"></label>
        <label class="field">어느 계좌<select name="account_id"><option value="">-</option>${mine.map((a) => `<option value="${a.id}">${esc(a.name)}</option>`).join('')}</select></label>
      </div><div class="row-actions"><button class="btn ghost">추가</button></div></form></details>
  </section>

  <section class="card">
    <div class="card-head"><h2>카드값</h2></div>
    <ul class="list bills">${D.bills.map((bl) => `
      <li class="${bl.paid ? 'is-paid' : bl.days_left <= 7 ? 'is-soon' : ''}"><div class="main">
        <div class="title">${Number(bl.bill_month.slice(5))}월 <span class="dd">${bl.paid ? '✅' : bl.days_left >= 0 ? `D-${bl.days_left}` : '⚠️'}</span></div>
        <div class="sub">${fmt.date(bl.due_date)}</div></div>
        <b class="num">${fmt.yen(bl.amount)}</b>
        <div class="btns"><button class="btn small ghost" data-bill-edit="${bl.bill_month}|${bl.account_id}">금액</button>
          ${bl.paid ? '' : `<button class="btn small" data-bill-pay="${bl.bill_month}|${bl.account_id}">결제 완료</button>`}</div></li>`).join('')
      || '<li class="empty">카드값이 없어요</li>'}</ul>
  </section>

  <section class="card">
    <div class="card-head"><h2>지출 통계</h2><b>${fmt.yen(D.monthSpend)}</b></div>
    <div class="vbars">${ms.map(([m, v], i) => `<div class="col ${i === ms.length - 1 ? 'now' : ''}"><b>${v ? Math.round(v / 1000) + 'k' : ''}</b>
      <i style="height:${Math.round((v / maxM) * 100)}%"></i><span>${Number(m.slice(5))}월</span></div>`).join('')}</div>
    ${cats.length ? `<div style="margin-top:14px">${cats.map(([c, v]) => `<div class="hbar"><span>${esc(c)}</span>
      <div class="t"><i style="width:${D.monthSpend ? (v / D.monthSpend) * 100 : 0}%"></i></div><span class="num">${fmt.yen(v)}</span></div>`).join('')}</div>` : ''}
    <details style="margin-top:10px"><summary>기록 보기</summary>
      <div class="row-between" style="margin:8px 0"><button class="btn small ghost" id="rec-prev">‹</button>
        <b>${MT.recMonth.replace('-', '년 ')}월</b><button class="btn small ghost" id="rec-next" ${MT.recMonth >= mtYm(fmt.today()) ? 'disabled' : ''}>›</button></div>
      ${Object.entries(groups).map(([day, list]) => `<h3 class="day-h"><span>${fmt.date(day)}</span></h3>
        <ul class="list">${list.map((t) => `<li style="${t.planned ? 'opacity:.6' : ''}"><div class="main">
          <div class="title">${esc(t.item || t.category || mtTXK[t.kind])}${t._pending ? ' <span class="pending">●</span>' : ''}</div>
          <div class="sub">${[t.account + (t.kind === 'TRANSFER' ? ' → ' + (t.to || '') : ''), t.category, t.memo].filter(Boolean).map(esc).join(' · ')}</div></div>
          <b class="num ${t.kind === 'INCOME' || (t.kind === 'ADJUST' && t.amount > 0) ? 'up' : ''}">${t.kind === 'INCOME' ? '+' : t.kind === 'EXPENSE' ? '−' : ''}${fmt.yen(Math.abs(t.amount))}</b>
          <button class="icon-btn" data-del-tx="${esc(t.id)}" aria-label="지우기">✕</button></li>`).join('')}</ul>`).join('') || '<p class="empty">기록이 없어요</p>'}
    </details>
  </section>`;
  mtBind();
}

function mtFixRow(f, money) {
  return `<div class="fix-row ${f.paid ? 'on' : ''}" data-fixed="${esc(f.id)}"><span class="box">${f.paid ? '✓' : ''}</span>
    <span class="name">${esc(f.name)}${f.pay_day ? ` <span class="muted">${f.pay_day}일</span>` : ''}</span>
    <b class="num ${f.estimated && !f.paid ? 'muted' : ''}">${f.estimated && !f.paid && f.amount ? '예상 ' : ''}${money(f, f.amount)}</b><button class="icon-btn" data-fixed-amt="${esc(f.id)}" aria-label="이번 달 금액">✎</button><button class="icon-btn" data-fixed-stop="${esc(f.id)}" aria-label="끝내기" title="끝내기 (해지·그만 냄)">✕</button></div>`;
}

function mtTxData(t) {
  return { tx_date: t.tx_date, kind: t.kind, account_id: t.account_id, to_account: t.to_account, amount: t.amount, place: t.place, item: t.item,
    category: t.category, essential: !!t.essential, planned: !!t.planned, bill_month: t.bill_month, memo: t.memo };
}

function mtBind() {
  const D = MT.D;
  const acc = (id) => D.accounts.find((a) => a.id === id);
  // 잔고: 고치면 차이만큼 '잔액 맞춤' 기록
  document.querySelectorAll('[data-bal]').forEach((el) => {
    el.addEventListener('focus', () => el.select());
    el.addEventListener('keydown', (e) => { if (e.key === 'Enter') el.blur(); });
    el.addEventListener('change', async () => {
      const a = acc(el.dataset.bal);
      const real = mtNum(el.value);
      const diff = real - a.balance;
      if (!diff) return;
      await sync.save('money_tx', uuid(), { tx_date: fmt.today(), kind: 'ADJUST', account_id: a.id, to_account: null, amount: diff,
        place: null, item: '잔액 최신화', category: null, essential: true, planned: false, bill_month: null, memo: `${fmt.yen(a.balance)} → ${fmt.yen(real)}` });
      toast(`${a.name} ${fmt.yen(real)}`);
      mtLoad();
    });
  });
  document.getElementById('acc-add').onclick = async () => {
    const name = prompt('계좌 이름');
    if (!name) return;
    const bal = prompt(`${name} 지금 잔고 (엔)`, '0');
    if (bal == null) return;
    await sync.save('money_account', uuid(), { name: name.trim(), kind: 'BANK', role: 'SAVE', in_budget: false, opening_balance: mtNum(bal),
      opening_date: fmt.today(), pay_day: null, pay_account: null, sort: D.accounts.length + 1, memo: null });
    mtLoad();
  };
  // 고정 수입·지출 체크
  const fx = (id) => D.fixed.find((f) => f.id === id);
  const savePay = async (f, paid, amount) => {
    const ym = mtYm(fmt.today());
    const date = paid ? fmt.today() : null;   // 체크한 날 = 오늘, 풀면 비움 (12/2: 예전 날짜가 남던 것)
    await sync.save('money_fixed_pay', f.pay_id, { month: ym, fixed_id: f.id, amount, paid, paid_date: date, memo: null });
    const isCard = D.accounts.some((a) => a.id === f.account_id && a.kind === 'CARD');   // 카드 항목은 명세서로 들어오니 체크만
    if (f.currency === 'JPY' && f.account_id && !isCard && amount > 0) {
      const income = f.flow === 'IN';
      const tx = { tx_date: date || f.paid_date || fmt.today(), kind: income ? 'INCOME' : 'EXPENSE', account_id: f.account_id, to_account: null, amount, place: null, item: f.name,
        category: f.category || (income ? '수입' : '고정 지출'), essential: true, planned: false, bill_month: null, memo: income ? '고정 수입' : '고정 지출' };
      if (paid) await sync.save('money_tx', `fxtx-${ym}-${f.id}`, tx); else await sync.remove('money_tx', `fxtx-${ym}-${f.id}`, tx);
    }
  };
  document.querySelectorAll('[data-fixed]').forEach((row) => (row.onclick = async (e) => {
    if (e.target.closest('[data-fixed-amt]') || e.target.closest('[data-fixed-stop]')) return;
    const f = fx(row.dataset.fixed);
    let amount = f.amount;
    // 전기·가스처럼 달마다 다른 건 처음 체크할 때 이번 달 금액을 물어봄
    if (!f.paid && f.estimated && f.category === '공과금') {
      const v = prompt(`${f.name} — 이번 달 금액`, f.amount);
      if (v == null) return;
      amount = mtNum(v);
    }
    await savePay(f, !f.paid, amount);
    mtLoad();
  }));
  document.querySelectorAll('[data-fixed-amt]').forEach((btn) => (btn.onclick = async () => {
    const f = fx(btn.dataset.fixedAmt);
    const v = prompt(`${f.name} — 이번 달 금액`, f.amount);
    if (v == null) return;
    await savePay(f, f.paid, mtNum(v));
    mtLoad();
  }));
  // 끝내기 (12/9: 구독 해지 등을 직접) — 이번 달에 아직 안 냈으면 이번 달부터, 냈으면 다음 달부터. 지난 기록은 남음
  document.querySelectorAll('[data-fixed-stop]').forEach((btn) => (btn.onclick = async () => {
    const f = fx(btn.dataset.fixedStop), ym = mtYm(fmt.today()), from = f.paid ? mtYmAdd(ym, 1) : ym;
    if (!confirm(`${f.name} — ${Number(from.slice(5))}월부터 안 나가게 끝낼까요? (지난 기록은 그대로)`)) return;
    await api.post(`/api/money/fixed-stop?fixedId=${encodeURIComponent(f.id)}&ym=${from}`);
    mtLoad();
  }));
  document.getElementById('fixed-form').onsubmit = async (e) => {
    e.preventDefault();
    const d = formData(e.target);
    await sync.save('money_fixed', uuid(), { name: d.name, flow: d.flow || 'OUT', amount: mtNum(d.amount),
      currency: d.currency, pay_day: d.pay_day ? Number(d.pay_day) : null, account_id: d.account_id || null, category: null,
      sort: D.fixed.length + 1, active: true, memo: null });
    mtLoad();
  };
  // 카드값
  const billOf = (key) => { const [m, a] = key.split('|'); return D.bills.find((x) => x.bill_month === m && x.account_id === a); };
  document.querySelectorAll('[data-bill-edit]').forEach((btn) => (btn.onclick = async () => {
    const bl = billOf(btn.dataset.billEdit);
    const v = prompt(`${Number(bl.bill_month.slice(5))}월 카드값 (엔)`, bl.amount);
    if (v == null) return;
    await sync.save('money_bill', bl.bill_id || `bill-${bl.account_id}-${bl.bill_month}`, { account_id: bl.account_id, bill_month: bl.bill_month,
      due_date: bl.due_date, amount: mtNum(v), paid: bl.paid, reserved: bl.reserved || 0, memo: bl.memo || null });
    mtLoad();
  }));
  document.querySelectorAll('[data-bill-pay]').forEach((btn) => (btn.onclick = async () => {
    const bl = billOf(btn.dataset.billPay);
    const card = acc(bl.account_id);
    const from = card.pay_account ? acc(card.pay_account) : D.accounts.find((a) => a.kind === 'BANK');
    if (!confirm(`${Number(bl.bill_month.slice(5))}월 카드값 ${fmt.yen(bl.amount)} — ${from ? from.name : '은행'}에서 결제했나요?`)) return;
    await sync.save('money_tx', uuid(), { tx_date: fmt.today() < bl.due_date ? fmt.today() : bl.due_date, kind: 'TRANSFER', account_id: from.id, to_account: card.id,
      amount: bl.amount, place: null, item: `${bl.bill_month} 카드값 결제`, category: '카드값', essential: true, planned: false, bill_month: null, memo: null });
    await sync.save('money_bill', bl.bill_id || `bill-${bl.account_id}-${bl.bill_month}`, { account_id: bl.account_id, bill_month: bl.bill_month,
      due_date: bl.due_date, amount: bl.amount, paid: true, reserved: bl.reserved || 0, memo: bl.memo || null });
    mtLoad();
  }));
  // 기록
  const rp = document.getElementById('rec-prev'), rn = document.getElementById('rec-next');
  const keepOpen = () => { const d = rp.closest('details'); return d && d.open; };
  if (rp) rp.onclick = () => { const o = keepOpen(); MT.recMonth = mtYmAdd(MT.recMonth, -1); mtRender(); if (o) document.getElementById('rec-prev').closest('details').open = true; };
  if (rn) rn.onclick = () => { const o = keepOpen(); MT.recMonth = mtYmAdd(MT.recMonth, 1); mtRender(); if (o) document.getElementById('rec-prev').closest('details').open = true; };
  document.querySelectorAll('[data-del-tx]').forEach((btn) => (btn.onclick = async () => {
    const t = D.txs.find((x) => x.id === btn.dataset.delTx);
    if (!confirm(`'${t.item || t.category || '기록'}' ${fmt.yen(t.amount)} 를 지울까요?`)) return;
    await sync.remove('money_tx', t.id, mtTxData(t));
    mtLoad();
  }));
}

// 데이터 점검: 이상한 곳을 알려 주기만 함 (폰은 설정에 있음)
async function mtCheck() {
  const b = document.getElementById('check'); b.disabled = true;
  try {
    const res = await fetch('/api/check', { cache: 'no-store' });
    if (!res.ok || res.headers.get('X-Alfred-Offline')) throw new Error();   // 예전에 받은 결과로 '이상 없어요' 하지 않게
    const r = await res.json();
    const bad = r.items.reduce((n, x) => n + x.details.length, 0);
    const d = document.createElement('dialog');
    d.innerHTML = `<div class="card-head"><h2>${r.ok ? '✅ 이상 없어요' : `⚠️ 확인할 것 ${bad}개`}</h2></div>
      <div style="max-height:60vh;overflow:auto">${r.items.map((x) => `<div style="padding:8px 0"><b>${x.ok ? '✅' : '⚠️'} ${esc(x.title)}</b>
        ${x.details.map((t) => `<div style="margin:4px 0 0 24px;font-size:.9rem">${esc(t)}</div>`).join('')}</div>`).join('')}
      <div class="sec-title" style="margin-top:10px">실제 통장과 같은지 봐 주세요</div>
      ${r.balances.map((a) => `<div class="row-between" style="padding:4px 0"><span>${esc(a.name)}</span><b class="num">${fmt.yen(a.balance)}</b></div>`).join('')}</div>
      <form method="dialog" class="row-actions" style="margin-top:12px"><button class="btn">닫기</button></form>`;
    d.onclose = () => d.remove();
    document.body.append(d);
    d.showModal();
  } catch (_) { toast('점검하지 못했어요. 다시 눌러 주세요'); }
  b.disabled = false;
}

if (!new URLSearchParams(location.search).get('setup')) {
  mtLoad();
  if (ON_MAC) { const b = document.getElementById('check'); b.hidden = false; b.onclick = mtCheck; }
}
