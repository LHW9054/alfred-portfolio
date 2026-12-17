#!/bin/zsh
# 아이폰 앱 다시 설치 (무료 계정 7일 기간을 다시 7일로). 아이폰을 케이블로 연결하고 잠금을 푼 상태에서 실행
set -e
cd "$(dirname "$0")"
export DEVELOPER_DIR=${DEVELOPER_DIR:-/Applications/Xcode.app/Contents/Developer}
APP=build.noindex/Build/Products/Debug-iphoneos/Alfred.app
PROFILES="$HOME/Library/Developer/Xcode/UserData/Provisioning Profiles"
OLD="$HOME/Library/Developer/Xcode/UserData/alfred-old-profiles/$(date +%Y%m%d-%H%M%S)"

# 서명 파일의 만료 시각(초)
expiry_of() { security cms -D -i "$1" 2>/dev/null | plutil -extract ExpirationDate raw -o - - 2>/dev/null; }
to_epoch() { date -j -u -f "%Y-%m-%dT%H:%M:%SZ" "$1" +%s 2>/dev/null || echo 0; }

echo "① 서버 확인"
curl -sf -m 2 http://localhost:8100/api/sync/ping >/dev/null || (cd .. && ./start.sh)

echo "② 아이폰 찾는 중"
LIST=$(xcrun devicectl list devices 2>/dev/null)
pick() { echo "$LIST" | awk -v st="$1" '/physical/ && /iPhone/ && $0 ~ st {for(i=1;i<=NF;i++) if ($i ~ /^[0-9A-F]{8}-[0-9A-F]{16}$/) print $i}' | head -1; }
# 케이블 연결(connected)을 먼저, 없으면 페어링된 채 보이는 기기(available)
DEV=$(pick connected); [[ -n "$DEV" ]] || DEV=$(pick available)
[[ -n "$DEV" ]] || { echo "❌ 아이폰이 안 보여요. 케이블을 연결하고 잠금을 풀어 주세요."; exit 1; }

echo "③ 곧 만료되는 서명 정리"
# Xcode 는 저장된 서명이 남아 있으면 그대로 다시 써서 만료일이 안 늘어난다.
# Alfred 서명 중 6일 안에 끝나는 것을 옆 폴더로 옮겨(삭제 아님) 새 7일짜리를 받게 한다.
LIMIT=$(( $(date +%s) + 6*24*3600 ))
MOVED=0
for f in "$PROFILES"/*.mobileprovision(N); do
  info=$(security cms -D -i "$f" 2>/dev/null) || continue
  id=$(echo "$info" | plutil -extract Entitlements.application-identifier raw -o - - 2>/dev/null || true)
  [[ "$id" == *.local.alfred.* || "$id" == *.local.alfred ]] || continue
  exp=$(echo "$info" | plutil -extract ExpirationDate raw -o - - 2>/dev/null || true)
  if (( $(to_epoch "$exp") < LIMIT )); then
    mkdir -p "$OLD"; mv "$f" "$OLD/"; MOVED=$((MOVED+1))
  fi
done
(( MOVED > 0 )) && echo "   서명 ${MOVED}개를 옮겼어요: $OLD" || echo "   옮길 서명 없음"

echo "④ 빌드 (1~3분)"
if ! ./build.sh device; then
  # 새 서명을 못 받으면 옮겼던 서명을 되돌려 놓는다 (예전 빌드를 새로 설치한 것처럼 보이지 않게)
  (( MOVED > 0 )) && mv "$OLD"/*.mobileprovision "$PROFILES"/ && echo "   옮겼던 서명을 되돌렸어요"
  echo "❌ 빌드 실패. Xcode → 설정 → 계정에 Apple ID 가 로그인돼 있는지 확인해 주세요."; exit 1
fi

EXP=$(expiry_of "$APP/embedded.mobileprovision")
EXP_KST=$(TZ=Asia/Seoul date -r "$(to_epoch "$EXP")" "+%m월 %d일 %H:%M")
if (( $(to_epoch "$EXP") < $(date +%s) + 2*24*3600 )); then
  echo "❌ 새 서명을 못 받았어요(만료: $EXP_KST). Xcode 에서 계정 로그인 상태를 확인해 주세요."; exit 1
fi

echo "⑤ 설치"
xcrun devicectl device install app --device "$DEV" "$APP" >/dev/null
xcrun devicectl device process launch --device "$DEV" --terminate-existing local.alfred.ios >/dev/null 2>&1 || echo "   (폰이 잠겨 있어서 자동으로 못 열었어요. 직접 열어 주세요)"
echo "✅ 다시 설치했어요. $EXP_KST 까지 쓸 수 있어요."
