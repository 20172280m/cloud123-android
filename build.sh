#!/usr/bin/env bash
# 构建 debug APK 并复制到 dist/
set -euo pipefail
cd "$(dirname "$0")"

if [ -z "${ANDROID_HOME:-}" ] && [ -d "$HOME/Android/Sdk" ]; then
  export ANDROID_HOME="$HOME/Android/Sdk"
fi

./gradlew assembleDebug "$@"

mkdir -p dist
cp app/build/outputs/apk/debug/app-debug.apk "dist/123云盘-Android-1.1.16-debug.apk"
echo "APK: $(pwd)/dist/123云盘-Android-1.1.16-debug.apk"
