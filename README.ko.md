<div align="center">

<img src="screenshots/ko/hero.png" width="100%" alt="Alfred">

<img src="https://img.shields.io/badge/Java%2017-E76F00?style=for-the-badge&logo=openjdk&logoColor=white" alt="Java 17"> <img src="https://img.shields.io/badge/Spring%20Boot%204-6DB33F?style=for-the-badge&logo=springboot&logoColor=white" alt="Spring Boot 4"> <img src="https://img.shields.io/badge/MySQL-4479A1?style=for-the-badge&logo=mysql&logoColor=white" alt="MySQL"> <img src="https://img.shields.io/badge/Swift-F05138?style=for-the-badge&logo=swift&logoColor=white" alt="Swift"> <img src="https://img.shields.io/badge/SwiftUI-0A84FF?style=for-the-badge&logo=apple&logoColor=white" alt="SwiftUI"> <img src="https://img.shields.io/badge/Vanilla%20JS-F0B400?style=for-the-badge&logo=javascript&logoColor=white" alt="Vanilla JS"> <img src="https://img.shields.io/badge/PWA-5A0FC8?style=for-the-badge&logo=pwa&logoColor=white" alt="PWA">

[日本語](README.md) · **한국어**

</div>

> 혼자 만든 포트폴리오입니다. 기획 · 설계 · 구현 · 한 달 테스트 운영까지 직접 했습니다.<br>화면의 숫자와 기록은 모두 **지어낸 데모 데이터**입니다.

## 📱 화면

<table><tr><td align="center"><img src="screenshots/ko/app-home.png" width="150" alt="홈"><br><sub>홈</sub></td><td align="center"><img src="screenshots/ko/app-wallet.png" width="150" alt="지갑"><br><sub>지갑</sub></td><td align="center"><img src="screenshots/ko/app-ledger.png" width="150" alt="고정지출"><br><sub>고정지출</sub></td><td align="center"><img src="screenshots/ko/app-assets.png" width="150" alt="자산"><br><sub>자산</sub></td><td align="center"><img src="screenshots/ko/app-bjj.png" width="150" alt="주짓수"><br><sub>주짓수</sub></td><td align="center"><img src="screenshots/ko/app-more.png" width="150" alt="더보기"><br><sub>더보기</sub></td></tr></table>

<table><tr>
<td width="50%"><img src="screenshots/ko/web-insights.png" alt="분석"><br><sub>📊 분석 — 반년 습관 잔디 · 지출 예상 · 레벨</sub></td>
<td width="50%"><img src="screenshots/ko/web-study.png" alt="공부"><br><sub>📚 공부 — 과목 달력 · 단어 카드</sub></td>
</tr></table>

## 💡 만든 이유

- 일본에서 일하면서 **엔화와 원화 두 통화**로 생활비와 저금을 관리했다
- 가계부 · 습관 · 운동 · 공부 앱이 따로따로라 매일 이어 가기 어려웠다
- '열면 3초 만에 오늘이 보이고, 10초면 기록이 끝나는' 것이 필요했다

## ✨ 주요 기능

| | 내용 |
|---|---|
| 🏠 **홈** | 하루 용돈 · D-day · 습관 여섯 가지 · 몸무게 · 공부를 한 화면에. 다 채우면 색종이 |
| 💳 **지갑** | 지출을 **금액 → 지출방법 → 분류 세 번**으로 기록. **영수증을 찍으면 자동 입력**(폰 안에서 글자 인식) |
| 📋 **고정지출** | 월급 · 공과금 · 구독 체크, 카드값 예정과 명세 차이, 예상외 지출과 용돈 자동 계산 |
| 💴 **자산 · 가계부** | 엔화와 원화를 나눠 관리, 달별 · 한 해 표, **그래프가 든 엑셀** |
| 🥋 **주짓수** | 수련 기록 · 주마다 주제 · **내 기록으로 고르는 드릴 추천** · **워드 리포트** |
| ⚖️ **몸무게** | 그래프 · BMI · 식단 · 목표에 닿는 날 예측 |
| 📚 **공부** | 과목 달력 · 연속 일수 · 시험 D-day · 단어 카드 |
| 🗓️ **일정** | 달력, 캘린더 앱에서 구독하는 **iCal** |
| 📊 **분석** | 습관 잔디 · 지출 예상 · 요일별 · 수면 · 레벨과 배지 |
| 🔎 **전체 검색** | 어느 화면에서든 **⌘K** |
| 🗄 **DB 보기** | 저장된 표를 그대로 (읽기만) |
| 🔔 **알림** | 알림을 꾹 눌러 **앱을 열지 않고 답하기**(몸무게 · 지출 · 다녀옴/쉼) |
| ⌚ **다른 기기** | Apple Watch, 아이폰 · 맥 위젯, 맥 앱, 브라우저(PWA) |
| 🌏 **두 언어 · 밝기** | 일본어 / 한국어, 어두운 / 밝은 화면을 한 번에 |

## 🏗️ 구성

```mermaid
flowchart LR
  subgraph Client["기기 (먼저 기기에 저장)"]
    A["📱 iPhone<br/>SwiftUI"]
    B["⌚ Apple Watch"]
    C["💻 Mac · 브라우저<br/>PWA"]
  end
  subgraph Server["☕ Spring Boot"]
    F["🔐 AccessFilter"] --> S["🔄 SyncService<br/>허용 목록"]
    F --> W["💴 WalletService<br/>용돈 계산"]
    F --> I["📊 InsightService<br/>분석 · 예측"]
  end
  A & B & C -- "Outbox → HTTP" --> F
  S & W & I --> D[("🐬 MySQL")]
  W --> X["📗 Excel · 📘 Word · 🗓️ iCal"]
```

## 🛠️ 설계에서 신경 쓴 것

<details open><summary><b>1. 오프라인 먼저 동기화</b></summary>

```mermaid
sequenceDiagram
  participant U as 기기
  participant O as Outbox
  participant S as 서버
  U->>O: 기록 (인터넷 없어도 됨)
  O->>S: 연결되면 보냄
  S->>S: updated_at 을 비교해 새것을 남김
  S-->>O: 적용한 수
  O-->>U: 보낸 것만 지움
```

모든 표에 `id` · `updated_at` · `deleted` 를 두고 나중에 고친 쪽이 이기는(LWW) 방식. 쓸 수 있는 표와 칸은 **허용 목록**(`SyncRegistry`)으로 제한하고 SQL 은 모두 바인드 변수.
</details>

<details><summary><b>2. ‘하루 용돈’ 자동 계산</b> — <code>WalletService</code></summary>

이번 달 남은 용돈 ÷ 남은 날. 월급 전에는 손에 있는 돈으로 나눈 값과 비교해 작은 쪽을 쓰고, 고정지출 · 카드값 예정과 생활비통장 부족분까지 봅니다. 시나리오 시험(`WalletScenarioTest`)으로 확인.
</details>

<details><summary><b>3. 바깥 서비스 없는 분석과 추천</b> — <code>InsightService</code> · <code>DrillService</code></summary>

몸무게는 최소제곱법 직선으로 목표 날짜를 계산하고, 근거가 약하면 예측을 보여 주지 않습니다. 드릴은 최근 4주 수련 기록을 세어 가장 적게 한 주제에서 고릅니다. 둘 다 순수 함수로 나눠 시험.
</details>

<details><summary><b>4. 보안</b></summary>

앱은 Face ID / 암호로 잠그고, 앱 전환 화면은 흐리게, 폰 안 파일은 보호 등급으로 암호화. 서버는 접근 열쇠가 없으면 401, 실패가 이어지면 잠시 막고, 열쇠 비교는 시간 차가 안 나는 방식. 비밀 값은 Git 밖에.
</details>

<details><summary><b>5. 직접 쓰면서 고친 것</b></summary>

한 달 동안 매일 쓰면서 후기와 사용 기록(금액 · 내용은 남기지 않음)을 모아 고쳤습니다. 평소 쓰는 판은 메뉴를 셋까지 줄이고 안 쓰는 기능을 뺐습니다. **이 저장소에는 뺀 것까지 모든 기능을 넣었습니다.**
</details>

## 🚀 실행 방법 (macOS)

필요한 것: Java 17+, MySQL (아이폰 앱은 Xcode + XcodeGen)

```bash
cd demo
./demo.sh setup      # 데모 전용 DB·계정 만들기 (MySQL root 비밀번호를 한 번만 물어봄, 저장 안 함)
./demo.sh start      # http://localhost:8200 (가짜 데이터 자동 입력)
./demo.sh simulator  # 아이폰 시뮬레이터에서 Alfred Demo 열기
./demo.sh iphone     # 아이폰에 설치 (선택)
```

자세한 것은 [demo/README.ko.md](demo/README.ko.md). 시험은 `./mvnw test`.

## 📂 폴더

```
src/main/java/com/alfred/   서버 (money · bjj · body · habit · study · insight · schedule · sync · security …)
src/main/resources/static/  웹 화면 (PWA)
src/test/                   단위 시험
ios/                        iPhone · Watch · Mac 앱 / 위젯
demo/                       데모 스크립트 · 가짜 데이터 · 번역
```

---
<sub>코드 주석은 주로 한국어입니다.</sub>
