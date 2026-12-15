// 사용 설명서 (12/13): guide/*.md 를 읽어 보여 줌. 맥 웹·맥 앱 위쪽 메뉴에서 (12/13 후기: 폰이 아니라 맥에)
const GUIDES = window.ALFRED_JA_ON
  ? [['ja-intro', 'Alfredとは'], ['ja-howto', '使い方'], ['ja-tech', '技術構成']]   // 일본어 포트폴리오 데모 (12/15)
  : [['alone', '혼자 쓰기'], ['free', '무료 주의점'], ['ledger', '가계부 활용법'], ['change', '폰·맥 바꾸기']];

/** 아주 작은 마크다운 → HTML (제목 · 표 · 목록 · 인용 · 코드 · 굵게 · 링크만) */
function md(src) {
  const esc = (s) => s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
  const inline = (s) => esc(s)
    .replace(/`([^`]+)`/g, '<code>$1</code>')
    .replace(/\*\*([^*]+)\*\*/g, '<b>$1</b>')
    .replace(/\[([^\]]+)\]\(([^)\s]+)\)/g, (m, t, h) => {
      if (h.startsWith('#')) return `<a href="${h}">${t}</a>`;
      if (/^https?:\/\//.test(h)) return `<a href="${h}" target="_blank" rel="noopener">${t}</a>`;
      return t;   // 저장소 안 파일 링크는 글자만
    });
  const out = []; const lines = src.replace(/\r/g, '').split('\n');
  for (let i = 0; i < lines.length; i++) {
    const l = lines[i];
    if (l.startsWith('```')) {
      const buf = []; while (++i < lines.length && !lines[i].startsWith('```')) buf.push(esc(lines[i]));
      out.push(`<pre><code>${buf.join('\n')}</code></pre>`); continue;
    }
    const h = l.match(/^(#{1,3}) (.*)/);
    if (h) { out.push(`<h${h[1].length}>${inline(h[2])}</h${h[1].length}>`); continue; }
    if (l.startsWith('|')) {
      const rows = []; while (i < lines.length && lines[i].startsWith('|')) rows.push(lines[i++]); i--;
      const cells = (r) => r.replace(/^\||\|$/g, '').split('|').map((c) => c.trim());
      const body = rows.filter((r, k) => !(k === 1 && /^\|[\s:|-]+\|$/.test(r)));
      out.push('<table>' + body.map((r, k) => `<tr>${cells(r).map((c) => k === 0 ? `<th>${inline(c)}</th>` : `<td>${inline(c)}</td>`).join('')}</tr>`).join('') + '</table>');
      continue;
    }
    if (l.startsWith('> ')) { out.push(`<blockquote>${inline(l.slice(2))}</blockquote>`); continue; }
    if (/^(\s*)([-*]|\d+\.) /.test(l)) {
      const ordered = /^\s*\d+\. /.test(l); const items = [];
      while (i < lines.length && /^(\s*)([-*]|\d+\.) /.test(lines[i])) {
        const sub = /^\s{2,}/.test(lines[i]);
        items.push(`<li${sub ? ' style="margin-left:16px;list-style:circle"' : ''}>${inline(lines[i].replace(/^\s*([-*]|\d+\.) /, ''))}</li>`); i++;
      }
      i--; out.push(`<${ordered ? 'ol' : 'ul'}>${items.join('')}</${ordered ? 'ol' : 'ul'}>`); continue;
    }
    if (/^---+$/.test(l.trim())) { out.push('<hr>'); continue; }
    if (l.trim()) out.push(`<p>${inline(l)}</p>`);
  }
  return out.join('\n');
}

async function show() {
  const id = (location.hash.slice(1) || 'alone');
  const g = GUIDES.find((x) => x[0] === id) || GUIDES[0];
  document.getElementById('tabs').innerHTML = GUIDES.map(([k, t]) => `<a href="#${k}" class="${k === g[0] ? 'on' : ''}">${t}</a>`).join('');
  const doc = document.getElementById('doc');
  try {
    const r = await fetch(`/guide/${g[0]}.md?v=1215a`);
    if (!r.ok) throw new Error(r.status);
    doc.innerHTML = md(await r.text());
  } catch (e) { doc.innerHTML = '<p class="empty">설명서를 못 열었어요. 앱을 다시 열어 주세요.</p>'; }
  window.scrollTo(0, 0);
}
window.addEventListener('hashchange', show);
show();
