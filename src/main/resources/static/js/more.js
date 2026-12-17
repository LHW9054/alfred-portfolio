// 더보기: 모든 화면으로 가는 문
const GROUPS = [
  ['돈', [['/wallet.html', '💳', '지갑', '하루 용돈 · 지출 기록'], ['/money.html', '💴', '가계부', '달별 표 · 종합표 · 엑셀']]],
  ['몸과 운동', [['/bjj.html', '🥋', '주짓수', '출석 · 이번 주 자세 · 드릴 추천'], ['/body.html', '⚖️', '몸무게', '그래프 · BMI · 식단'], ['/today.html', '✅', '오늘', '수면 · 금연 · 금주 · 절약']]],
  ['배우기', [['/study.html', '📚', '공부', '과목 달력 · 시험 · 단어 카드'], ['/quotes.html', '💬', '나의 문장', '기억하고 싶은 말']]],
  ['한눈에', [['/insights.html', '📊', '분석', '히트맵 · 예측 · 레벨'], ['/schedule.html', '🗓', '일정', '달력 · D-day · 캘린더 구독'], ['/db.html', '🗄', 'DB 보기', '저장된 기록 그대로 보기']]],
  ['설정', [['/setup.html', '⚙️', '초기 설정', '키 · 목표 · 띠 · 과목'], ['/guide.html', '📖', '설명서', '쓰는 법 · 만든 이야기']]],
];
document.getElementById('view').innerHTML = GROUPS.map(([g, list]) => `<h3 class="section-title">${g}</h3><div class="more-grid">${list.map(([h, i, n, d]) => `<a class="card more" href="${h}"><span>${i}</span><b>${n}</b><small>${d}</small></a>`).join('')}</div>`).join('');
