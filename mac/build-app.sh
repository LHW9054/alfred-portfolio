#!/bin/zsh
# Alfred 맥 앱 + 바탕화면 위젯 만들기 → ~/Applications/Alfred.app
# (코드는 ios/MacApp · ios/MacWidget, Xcode 프로젝트 ios/project.yml 의 AlfredMac 타깃)
set -e
cd "$(dirname "$0")/../ios"
export DEVELOPER_DIR=${DEVELOPER_DIR:-/Applications/Xcode.app/Contents/Developer}
xcodegen generate --quiet
xcodebuild -project Alfred.xcodeproj -scheme AlfredMac -configuration Debug -derivedDataPath build.noindex \
  -destination 'platform=macOS' -allowProvisioningUpdates build | tail -1
OUT="${1:-$HOME/Applications}"
mkdir -p "$OUT"
pkill -f "$OUT/Alfred.app" 2>/dev/null || true
rm -rf "$OUT/Alfred.app"
cp -R build.noindex/Build/Products/Debug/Alfred.app "$OUT/Alfred.app"
/System/Library/Frameworks/CoreServices.framework/Frameworks/LaunchServices.framework/Support/lsregister -f "$OUT/Alfred.app"
echo "완료: $OUT/Alfred.app (바탕화면에서 우클릭 → 위젯 편집 → Alfred)"
