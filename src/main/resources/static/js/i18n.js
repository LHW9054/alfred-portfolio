// 화면 말 바꾸기 (한국어 ↔ 일본어). 위쪽 한/日 버튼이나 주소 뒤 ?lang=ja · ?lang=ko 로 고르고, 이 기기에 기억함
// 안 골랐으면: 아이폰 데모 앱이 정한 말 → 브라우저 말이 한국어면 한국어, 아니면 일본어
// 화면 글은 그대로 한국어로 만들고, 그려진 뒤 글자를 i18n-ja.js 표로 바꿈 (새로 그려지는 것도 따라감)
(function () {
  const q = new URLSearchParams(location.search).get('lang');
  if (q === 'ja' || q === 'ko') localStorage.setItem('alfred-lang', q);
  if (localStorage.getItem('alfred-theme') === 'light') document.documentElement.dataset.theme = 'light';   // 그려지기 전에 밝기부터
  const lang = window.ALFRED_LANG || localStorage.getItem('alfred-lang') || (navigator.language.startsWith('ko') ? 'ko' : 'ja');
  const JA = lang === 'ja';
  window.ALFRED_JA_ON = JA;
  // 한국어 화면에서는 데모의 가짜 데이터(일본어 이름)만 한국어로 보여 줌. 저장된 값은 그대로
  const dict = JA ? window.ALFRED_JA : window.ALFRED_KO_DEMO;
  if (!dict) return;
  const keys = Object.keys(dict).sort((a, b) => b.length - a.length);
  const re = new RegExp(keys.map(k => k.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')).join('|'), 'g');
  const tr = (s) => (s ? s.replace(re, m => dict[m]) : s);
  // 바뀔 때만 넣음: 같은 글을 다시 넣어도 변경 알림이 와서 끝없이 도는 것 막기
  const setText = (n) => { const v = tr(n.nodeValue); if (v !== n.nodeValue) n.nodeValue = v; };
  window.tr = tr;
  document.documentElement.lang = lang;

  const SKIP = new Set(['SCRIPT', 'STYLE', 'TEXTAREA']);
  const ATTRS = ['placeholder', 'title', 'aria-label', 'alt', 'data-tip'];
  function fixEl(el) {
    for (const a of ATTRS) { const v = el.getAttribute && el.getAttribute(a); const t = v && tr(v); if (t !== v) el.setAttribute(a, t); }
    if (el.tagName === 'INPUT' && (el.type === 'button' || el.type === 'submit')) { const t = tr(el.value); if (t !== el.value) el.value = t; }
  }
  function walk(root) {
    if (root.nodeType === 3) { setText(root); return; }
    if (root.nodeType !== 1 || SKIP.has(root.tagName)) return;
    fixEl(root);
    const w = document.createTreeWalker(root, NodeFilter.SHOW_ELEMENT | NodeFilter.SHOW_TEXT, {
      acceptNode: n => (n.nodeType === 1 && SKIP.has(n.tagName) ? NodeFilter.FILTER_REJECT : NodeFilter.FILTER_ACCEPT),
    });
    for (let n = w.nextNode(); n; n = w.nextNode()) {
      if (n.nodeType === 3) setText(n); else fixEl(n);
    }
  }
  const obs = new MutationObserver(list => {
    for (const m of list) {
      if (m.type === 'characterData') walk(m.target);
      else if (m.type === 'attributes') fixEl(m.target);
      else m.addedNodes.forEach(walk);
    }
  });
  function start() {
    document.title = tr(document.title);
    walk(document.body);
    obs.observe(document.body, { subtree: true, childList: true, characterData: true, attributes: true, attributeFilter: ATTRS });
  }
  if (document.body) start(); else document.addEventListener('DOMContentLoaded', start);
  // 알림창 글도
  for (const f of ['alert', 'confirm', 'prompt']) {
    const orig = window[f].bind(window);
    window[f] = (msg, ...rest) => orig(tr(String(msg ?? '')), ...rest);
  }
})();
