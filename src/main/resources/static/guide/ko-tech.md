# 기술 구성

> 기획 · 설계 · 구현 · 테스트 운영을 모두 혼자 (2026년 11월~).

## 전체 그림

```
 iPhone (SwiftUI)          맥 앱 / 브라우저 (PWA)
  ├ 위젯 · 알림               ├ IndexedDB · Service Worker
  └ Apple Watch              └ 바탕화면 위젯
        │  같은 네트워크 안의 HTTP (접근 열쇠 필요)
        ▼
 Spring Boot ── JDBC ──▶ MySQL
   ├ 용돈 계산 · 분석 · 드릴 추천
   └ 엑셀 · 워드 · iCal · 백업
```

## 쓴 기술

| 구분 | 기술 |
|---|---|
| 서버 | Java 17 · Spring Boot 4 · JdbcTemplate · Jackson · JUnit 5 |
| DB | MySQL (내 컴퓨터 안에서만, 앱 전용 계정) |
| 웹 | HTML · Vanilla JS · CSS (빌드 도구 · 라이브러리 없음) · SVG 그래프 · IndexedDB · Service Worker |
| iOS | Swift · SwiftUI · WidgetKit · watchOS · Vision(글자 인식) · LocalAuthentication(Face ID) |
| 문서 | Apache POI (그래프가 든 엑셀 · 워드) |
| 도구 | XcodeGen · Maven · Git |

## 설계에서 신경 쓴 것

### 오프라인 먼저 동기화
- 기기에 먼저 저장(Outbox) → 서버로 보냄 → 성공하면 지움
- 모든 줄에 `id` · `updated_at` · `deleted` 를 두고 **나중에 고친 쪽이 이김**(LWW)
- 쓸 수 있는 표와 칸은 서버의 **허용 목록**(`SyncRegistry`)으로 제한, SQL 은 모두 바인드 변수

### '하루 용돈' 계산
- 이번 달 남은 용돈 ÷ 이번 달 남은 날
- 월급 전에는 '손에 있는 돈 ÷ 월급날까지 남은 날'과 비교해 작은 쪽
- 고정지출 · 카드값 예정, 생활비통장 부족분까지 보고, 시나리오 시험으로 확인

### 분석 (바깥 서비스 없이)
- 몸무게: 최소제곱법 직선으로 목표에 닿는 날을 계산. 반대로 가거나 2년 넘게 걸리면 '예측하지 않음'
- 지출: 이번 달 누적을 지난달과 겹쳐 보고, 이대로면 얼마가 될지 표시
- 잠 · 운동과 그날 달성도 · 지출 평균을 비교해 차이가 큰 것만 문장으로
- 경험치는 기록에서 매번 다시 계산해서 두 번 더해질 일이 없음

### 드릴 추천
- 최근 4주의 기술 · 메모를 네 주제로 세어 가장 적은 것을 고르는 순수 함수(`DrillService.recommend`). 시험 있음

### 보안
- 앱: Face ID / 암호 잠금, 앱 전환 화면 흐리게, 폰 안 파일은 보호 등급으로
- 서버: 접근 열쇠가 없으면 401, 실패가 이어지면 그 기기를 잠시 막음, 열쇠 비교는 시간 차가 안 나는 방식
- 비밀 값은 저장소에 넣지 않고 Git 이 관리하지 않는 설정 파일에만

### 코드 하나로 두 언어
- 화면은 한국어로 쓰고, 웹은 그려진 글자를 번역표로 바꾸고(`i18n.js`), iOS 는 `Localizable.strings` 를 자동으로 만듦
