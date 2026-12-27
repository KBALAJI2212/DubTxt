#!/usr/bin/env bash
# Tries the current code on a connected phone without making a release:
# builds "DubTxt Dev" (installed beside the released app), installs it and follows its log.
set -euo pipefail
cd "$(dirname "$0")/.."
[ "$(adb devices | grep -c 'device$')" = 1 ] || { echo "Connect one phone with USB debugging on (adb devices)"; exit 1; }
./gradlew -q :app:testDebugUnitTest :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n io.github.kbalaji2212.dubtxt.dev/io.github.kbalaji2212.dubtxt.MainActivity
echo "Play a video. Timings appear below; press Ctrl+C to stop."
adb logcat -c && adb logcat -s DubTxt
