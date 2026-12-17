# 🎬 Alfred 데모

[日本語](README.md) · **한국어**

가짜 데이터로 도는 Alfred 데모 환경입니다. 화면은 한국어와 일본어를 바꿔 볼 수 있습니다.

| | |
|---|---|
| 서버 | 포트 **8200** |
| DB | **`alfred_demo`** (전용 계정은 이 DB 만 쓸 수 있음) |
| iPhone | **Alfred Demo** (위젯 포함, 잠금은 처음에 꺼짐, 말은 아이폰 설정을 따름) |
| 메일 · 자동 백업 | 꺼짐 |

## 쓰는 법

```bash
./demo.sh setup      # 처음 한 번 (MySQL root 비밀번호를 한 번 물어봄, 저장 안 함)
./demo.sh start      # 서버 켜기 → http://localhost:8200
./demo.sh simulator  # 아이폰 시뮬레이터에서 열기
./demo.sh iphone     # 아이폰에 설치 (케이블 연결 · 잠금 해제)
./demo.sh reset      # 처음 상태로
./demo.sh stop       # 끄기
./demo.sh status     # 켜져 있는지
```

- 웹의 말: 오른쪽 위 **한 / 日**, 또는 주소 끝에 `?lang=ko` · `?lang=ja`
- `iphone` 에는 Xcode · XcodeGen 과 Apple ID(무료 가능)가 필요합니다. 서명 팀은 `ios/Local.xcconfig`(Git 밖)의 `DEVELOPMENT_TEAM` 에 적습니다
- 아이폰과 맥은 같은 네트워크에 있어야 합니다

## 들어 있는 것

| 파일 | 내용 |
|---|---|
| `demo.sh` | 준비 · 켜기 · 끄기 · 되돌리기 · 아이폰 |
| `make-data.py` | 가짜 데이터 만들기. localhost 말고는 보내지 않음 |
| `i18n/ja_app.py` · `make-strings.py` | 아이폰 앱 번역표 → `Localizable.strings` |
| `ios/project.yml` | 데모 앱의 XcodeGen 설정 |

## 메모

- 금액과 기록은 모두 지어낸 것입니다. 난수 씨앗을 고정해서 다시 만들어도 같은 값이 나옵니다 (날짜만 오늘 기준)
- 아이폰 앱을 한국어로 써도 가짜 데이터의 이름(「通信費」 등)은 일본어 그대로 보입니다
- 엑셀 파일 안의 글은 한국어입니다
