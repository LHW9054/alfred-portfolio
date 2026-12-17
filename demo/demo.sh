#!/bin/zsh
# 포트폴리오 데모 (12/15): 개인용과 완전히 따로 도는 Alfred
#   개인용: 포트 8100 · DB alfred_db · local-data/        · 아이폰 앱 'Alfred'
#   데모  : 포트 8200 · DB alfred_demo · アルフレッド/local-data/ · 아이폰 앱 'Alfred Demo' (가짜 데이터)
#
#   ./demo.sh setup    처음 한 번: 가짜 가계부 파일 + 데모 전용 DB·계정 만들기 (MySQL root 비밀번호를 한 번 물어봄, 저장 안 함)
#   ./demo.sh start    데모 서버 켜기 (DB 가 비어 있으면 가짜 데이터를 넣음)
#   ./demo.sh stop     데모 서버 끄기
#   ./demo.sh reset    데모 데이터를 처음 상태로 (발표 전에)
#   ./demo.sh iphone   아이폰에 'Alfred Demo' 설치 (케이블 연결 · 잠금 해제)
#   ./demo.sh simulator  시뮬레이터에 'Alfred Demo' 열기
#   ./demo.sh status   켜져 있는지
set -e
setopt pipefail
DEMO=$(cd "$(dirname "$0")" && pwd)
ROOT=${ALFRED_ROOT:-${DEMO:h}}   # 코드는 이 저장소 (demo/ 의 한 단계 위)
PORT=8200
DB=alfred_demo
ENVF=$DEMO/demo.env          # 데모 DB 계정 (저장소 제외, 권한 600)
PIDF=$DEMO/demo.pid
MYSQL=$(command -v mysql || echo /opt/homebrew/bin/mysql)
URL="http://localhost:$PORT"

up() { curl -sf -m 2 "$URL/api/sync/ping" >/dev/null; }
dbq() { source "$ENVF"; MYSQL_PWD="$DEMO_DB_PASSWORD" "$MYSQL" -u"$DEMO_DB_USER" --default-character-set=utf8mb4 "$@"; }

setup() {
  python3 "$DEMO/make-data.py" files
  mkdir -p "$DEMO/가계부" "$DEMO/몸관리" "$DEMO/logs"
  if [[ -f $ENVF ]] && dbq -e "SELECT 1" >/dev/null 2>&1; then echo "데모 DB 계정은 이미 있어요"; return; fi
  printf "MySQL root 비밀번호 (화면에 안 보여요, 저장하지 않아요): "
  read -rs rootpw; echo
  pw="Dm$(openssl rand -hex 14)_Q9"
  MYSQL_PWD="$rootpw" "$MYSQL" -uroot -e "CREATE DATABASE IF NOT EXISTS $DB CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
    CREATE USER IF NOT EXISTS 'alfred_demo'@'localhost' IDENTIFIED BY '$pw'; ALTER USER 'alfred_demo'@'localhost' IDENTIFIED BY '$pw';
    GRANT ALL PRIVILEGES ON $DB.* TO 'alfred_demo'@'localhost';"
  unset rootpw
  umask 077
  printf 'DEMO_DB_USER=alfred_demo\nDEMO_DB_PASSWORD=%s\n' "$pw" > "$ENVF"
  unset pw
  echo "✅ 데모 전용 DB '$DB' 와 계정 'alfred_demo' (이 DB 만 쓸 수 있음, 개인 DB alfred_db 는 못 건드림)"
}

start() {
  [[ -f $ENVF ]] || { echo "먼저: ./demo.sh setup"; exit 1; }
  if up; then echo "이미 켜져 있어요 → $URL"; return; fi
  [[ -f $DEMO/local-data/ledger-2026.json ]] || python3 "$DEMO/make-data.py" files
  mkdir -p "$DEMO/가계부" "$DEMO/몸관리" "$DEMO/logs"
  # jar 를 다시 만들어도 돌고 있는 데모가 안 깨지게 복사해서 씀
  JAR=$ROOT/target/alfred-0.0.1-SNAPSHOT.jar
  [[ -f $JAR ]] || (cd "$ROOT" && ./mvnw -q -DskipTests package)
  cp "$JAR" "$DEMO/app.jar"
  fresh=$(dbq -N -e "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='$DB' AND table_name='money_tx'" 2>/dev/null || echo 0)
  [[ $fresh == 1 ]] && fresh=$(dbq -N $DB -e "SELECT COUNT(*) FROM money_tx" 2>/dev/null || echo 0) || fresh=0
  source "$ENVF"
  # 작업 폴더를 アルフレッド/ 로: 접근 열쇠·가계부 처음 값(local-data/)·백업(자료/) 이 전부 이 폴더 안에서만 생김
  # 메일 설정은 비워서 데모에서 메일이 나가지 않게
  cd "$DEMO"
  SPRING_DATASOURCE_URL="jdbc:mysql://localhost:3306/$DB?createDatabaseIfNotExist=true&serverTimezone=Asia/Tokyo&characterEncoding=UTF-8" \
  SPRING_DATASOURCE_USERNAME="$DEMO_DB_USER" SPRING_DATASOURCE_PASSWORD="$DEMO_DB_PASSWORD" \
  SPRING_MAIL_USERNAME= SPRING_MAIL_PASSWORD= ALFRED_MAIL_TO= \
  nohup java -jar app.jar --server.port=$PORT --spring.application.name=alfred-demo \
    --alfred.ledger-dir="$DEMO/가계부" --alfred.body-dir="$DEMO/몸관리" > logs/out.log 2>&1 &
  echo $! > "$PIDF"
  printf "데모 서버 켜는 중"
  for i in {1..60}; do up && break; printf "."; sleep 1; done; echo
  up || { echo "❌ 안 켜졌어요: アルフレッド/logs/out.log"; exit 1; }
  if [[ $fresh == 0 ]]; then python3 "$DEMO/make-data.py" push "$URL" >/dev/null && echo "가짜 데이터를 넣었어요"; fi
  echo "✅ 데모 → $URL   (폰: http://$(scutil --get LocalHostName | tr A-Z a-z).local:$PORT)"
}

stop() {
  if [[ -f $PIDF ]] && kill -0 $(cat "$PIDF") 2>/dev/null; then P=$(cat "$PIDF"); kill $P
    for i in {1..50}; do kill -0 $P 2>/dev/null || break; sleep 0.2; done   # 다 꺼질 때까지 (바로 다시 켜도 안 겹치게)
    rm -f "$PIDF"; echo "데모 서버를 껐어요"
  else echo "꺼져 있어요"; fi
}

reset() {
  [[ -f $ENVF ]] || { echo "먼저: ./demo.sh setup"; exit 1; }
  stop
  dbq -e "DROP DATABASE IF EXISTS $DB; CREATE DATABASE $DB CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;"
  rm -f "$DEMO"/local-data/ledger-*.json(N)
  python3 "$DEMO/make-data.py" files
  start
}

# 앱 설정·번역표·Xcode 프로젝트 만들기 (iphone · simulator 공통)
prepare_app() {
  up || start
  KEY=$DEMO/local-data/access-key
  [[ -f $KEY ]] || { echo "데모 접근 열쇠가 없어요 (서버를 한 번 켜면 생김)"; exit 1; }
  export DEVELOPER_DIR=${DEVELOPER_DIR:-/Applications/Xcode.app/Contents/Developer}
  G=$DEMO/ios/gen; mkdir -p "$G"
  # 팀 ID · 맥 주소는 개인용 설정(ios/Local.xcconfig)에서 가져와 포트만 8200 으로
  if [[ -f "$ROOT/ios/Local.xcconfig" ]]; then sed -E "s/:8100/:$PORT/" "$ROOT/ios/Local.xcconfig" > "$G/Demo.xcconfig"
  else printf 'ALFRED_SERVER = http:/$()/%s.local:%s\n' "$(scutil --get LocalHostName)" $PORT > "$G/Demo.xcconfig"; fi
  cp "$ROOT/ios/App/Info.plist" "$G/Info.plist"
  plutil -replace CFBundleDisplayName -string "Alfred Demo" "$G/Info.plist"
  # 데모 앱은 일본어·한국어: 아이폰 언어를 따라가고, 둘 다 아니면 일본어
  plutil -replace CFBundleDevelopmentRegion -string ja "$G/Info.plist"
  plutil -replace CFBundleLocalizations -json '["ja","ko"]' "$G/Info.plist"
  cp "$ROOT/ios/Widget/Info.plist" "$G/Widget-Info.plist"
  plutil -replace CFBundleDevelopmentRegion -string ja "$G/Widget-Info.plist"
  plutil -replace CFBundleLocalizations -json '["ja","ko"]' "$G/Widget-Info.plist"
  plutil -replace CFBundleDisplayName -string "Alfred Demo" "$G/Widget-Info.plist"
  plutil -replace NSCameraUsageDescription -string "レシートを撮影して支出を記録します。写真は保存・送信しません。" "$G/Info.plist"
  plutil -replace NSFaceIDUsageDescription -string "アプリのロック解除に使います。" "$G/Info.plist"
  plutil -replace NSLocalNetworkUsageDescription -string "同じWi-FiにあるMac（Alfredサーバー）とデータをやり取りします。" "$G/Info.plist"
  python3 "$DEMO/i18n/make-strings.py" "$ROOT" "$G/l10n/ja.lproj/Localizable.strings" | head -1
  (cd "$DEMO/ios" && xcodegen generate --quiet)
}

iphone() {
  prepare_app
  IP=$(ipconfig getifaddr en0 || ipconfig getifaddr en1 || echo 127.0.0.1)
  DEV=$(xcrun devicectl list devices 2>/dev/null | awk '/physical/ && /iPhone/ && /connected|available/ {for(i=1;i<=NF;i++) if ($i ~ /^[0-9A-F]{8}-[0-9A-F]{16}$/) print $i}' | head -1)
  [[ -n $DEV ]] || { echo "❌ 아이폰이 안 보여요. 케이블을 연결하고 잠금을 풀어 주세요."; exit 1; }
  echo "빌드 (1~3분)"
  xcodebuild -project "$DEMO/ios/AlfredDemo.xcodeproj" -scheme AlfredDemo -configuration Debug -derivedDataPath "$DEMO/ios/build.noindex" \
    -destination 'generic/platform=iOS' -allowProvisioningUpdates ALFRED_FALLBACK="http://$IP:$PORT" ALFRED_KEY="$(cat "$KEY")" build | tail -2
  APP=$DEMO/ios/build.noindex/Build/Products/Debug-iphoneos/AlfredDemo.app
  xcrun devicectl device install app --device "$DEV" "$APP" >/dev/null
  xcrun devicectl device process launch --device "$DEV" --terminate-existing local.alfred.demo >/dev/null 2>&1 || echo "(폰이 잠겨 있어서 자동으로 못 열었어요)"
  echo "✅ 'Alfred Demo' 설치 (개인용 Alfred 와 따로, 7일마다 다시 설치)"
}

# 아이폰이 없어도 볼 수 있게: 켜져 있는 시뮬레이터(없으면 처음 나오는 iPhone)에 설치
simulator() {
  prepare_app
  SIM=$(xcrun simctl list devices booted | grep -oE 'iPhone.*\(([0-9A-F-]{36})\)' | grep -oE '[0-9A-F-]{36}' | head -1)
  if [[ -z $SIM ]]; then
    SIM=$(xcrun simctl list devices available | grep iPhone | grep -oE '[0-9A-F-]{36}' | head -1)
    [[ -n $SIM ]] || { echo "❌ 시뮬레이터가 없어요. Xcode 에서 iOS 시뮬레이터를 받아 주세요."; exit 1; }
    xcrun simctl boot "$SIM"; open -a Simulator
  fi
  echo "빌드 (1~3분)"
  xcodebuild -project "$DEMO/ios/AlfredDemo.xcodeproj" -scheme AlfredDemo -configuration Debug -derivedDataPath "$DEMO/ios/build.noindex" \
    -destination "id=$SIM" CODE_SIGNING_ALLOWED=NO ALFRED_ONLY="$URL" ALFRED_KEY="$(cat "$KEY")" build | tail -2
  xcrun simctl install "$SIM" "$DEMO/ios/build.noindex/Build/Products/Debug-iphonesimulator/AlfredDemo.app"
  xcrun simctl launch "$SIM" local.alfred.demo >/dev/null
  echo "✅ 시뮬레이터에서 'Alfred Demo' 를 열었어요"
}

status() { up && echo "켜져 있어요 → $URL" || echo "꺼져 있어요"; }

case "${1:-status}" in
  setup) setup ;; start) start ;; stop) stop ;; reset) reset ;; iphone) iphone ;; simulator) simulator ;; status) status ;;
  *) sed -n 2,12p "$0" ;;
esac
