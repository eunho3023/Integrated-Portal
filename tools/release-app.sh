#!/usr/bin/env bash
# 새 앱을 GitHub 릴리스(app-latest)에 올립니다. 앱은 여기의 app.json 을 보고 스스로 업데이트합니다.
# 사용법: bash tools/release-app.sh 앱파일.apk "바뀐 점"
# 버전은 app/build.gradle.kts 에서 읽습니다. 서명 키는 지금까지 배포한 앱과 같아야 합니다.
set -euo pipefail
apk="$1"; notes="$2"; repo=eunho3023/Integrated-Portal
cd "$(dirname "$0")/.."
gradle=app/build.gradle.kts
code=$(sed -n 's/^ *versionCode = \([0-9]*\).*/\1/p' "$gradle"); name=$(sed -n 's/^ *versionName = "\(.*\)".*/\1/p' "$gradle"); min=$(sed -n 's/^ *minSdk = \([0-9]*\).*/\1/p' "$gradle")
out=$(mktemp -d); file="SchoolNote-$name.apk"; cp "$apk" "$out/$file"
sha=$(sha256sum "$out/$file" | cut -d' ' -f1); size=$(wc -c < "$out/$file" | tr -d ' ')
CODE="$code" NAME="$name" FILE="$file" SHA="$sha" SIZE="$size" MIN="$min" NOTES="$notes" node -e '
const e=process.env;console.log(JSON.stringify({versionCode:+e.CODE,versionName:e.NAME,file:e.FILE,sha256:e.SHA,size:+e.SIZE,minSdk:+e.MIN,notes:e.NOTES},null,2))' > "$out/app.json"
cat "$out/app.json"
[ "${DRY_RUN:-}" = 1 ] && { echo "$out"; exit 0; }
gh release view app-latest --repo "$repo" >/dev/null 2>&1 || gh release create app-latest --repo "$repo" --latest --title "스쿨노트 안드로이드 앱" --notes "가장 새로운 스쿨노트 앱입니다. 설치한 앱은 여기를 보고 스스로 업데이트합니다."
# 앱 파일을 먼저 올리고 안내 파일을 나중에 바꿔서, 중간에 받는 폰이 없는 파일을 찾지 않게 합니다.
gh release upload app-latest "$out/$file" --repo "$repo" --clobber
gh release upload app-latest "$out/app.json" --repo "$repo" --clobber
