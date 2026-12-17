#!/bin/zsh
# 아이폰 앱 빌드
#   ./build.sh sim      → 시뮬레이터용으로 빌드
#   ./build.sh device   → 연결된 아이폰용으로 빌드 (팀 ID 는 Local.xcconfig 의 DEVELOPMENT_TEAM, 또는 TEAM=…)
set -e
setopt pipefail   # 빌드 실패가 tail 에 가려지지 않게
cd "$(dirname "$0")"
export DEVELOPER_DIR=${DEVELOPER_DIR:-/Applications/Xcode.app/Contents/Developer}
xcodegen generate --quiet
# 맥 이름 주소가 안 될 때를 위한 예비 주소 (지금 맥 IP)
FALLBACK="http://$(ipconfig getifaddr en0 || ipconfig getifaddr en1):8100"
# 맥 서버 접근 열쇠 (서버를 한 번 켜면 생김). 화면에 찍지 않는다
KEYFILE=../local-data/access-key
[[ -f $KEYFILE ]] || { echo "접근 열쇠가 없어요. 먼저 서버를 켜 주세요: ../start.sh"; exit 1; }
KEY=$(cat $KEYFILE)
TEAMARG=()
[[ -n "$TEAM" ]] && TEAMARG=(DEVELOPMENT_TEAM="$TEAM")
case "${1:-sim}" in
  sim)
    xcodebuild -project Alfred.xcodeproj -scheme Alfred -configuration Debug \
      -derivedDataPath build.noindex -destination 'generic/platform=iOS Simulator' ALFRED_FALLBACK="$FALLBACK" ALFRED_KEY="$KEY" build | tail -3 ;;
  device)
    xcodebuild -project Alfred.xcodeproj -scheme Alfred -configuration Debug -derivedDataPath build.noindex \
      -destination 'generic/platform=iOS' -allowProvisioningUpdates "${TEAMARG[@]}" ALFRED_FALLBACK="$FALLBACK" ALFRED_KEY="$KEY" build | tail -3 ;;
esac
