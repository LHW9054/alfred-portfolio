// 화면 일본어 바꾸기 (12/15 포트폴리오 데모). 개인용(포트 8100·개인 앱)은 아무것도 안 함
// 켜지는 때: 일본어 데모 앱 안(window.ALFRED_LANG = 'ja') 또는 데모 서버(포트 8200)
// 화면 글은 그대로 한국어로 만들고, 그려진 뒤 글자를 i18n-ja.js 표로 바꿈 (새로 그려지는 것도 따라감)
(function () {
  const JA = window.ALFRED_LANG === 'ja' || location.port === '8200';
  window.ALFRED_JA_ON = JA;
  if (!JA || !window.ALFRED_JA) return;
  const dict = window.ALFRED_JA;
  const keys = Object.keys(dict).sort((a, b) => b.length - a.length);
  const re = new RegExp(keys.map(k => k.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')).join('|'), 'g');
  const has = /[가-힣]|投資信託|証券口座|宝くじ|MAIN|給与|카드/;
  const tr = (s) => (s && has.test(s) ? s.replace(re, m => dict[m]) : s);
  // 바뀔 때만 넣음: 같은 글을 다시 넣어도 변경 알림이 와서 끝없이 도는 것 막기
  const setText = (n) => { const v = tr(n.nodeValue); if (v !== n.nodeValue) n.nodeValue = v; };
  window.tr = tr;
  document.documentElement.lang = 'ja';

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
