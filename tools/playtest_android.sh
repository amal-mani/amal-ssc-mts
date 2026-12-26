#!/bin/bash
# Installs the phone app on the emulator, opens it, and plays one cartoon through (tools/toon_playtest.js).
# bash tools/playtest_android.sh <apk> <toon slug> <output folder>
set -u
APK=$1; SLUG=$2; OUT=$3; mkdir -p "$OUT"
adb install -r "$APK" || exit 1
adb shell am start -n com.amalmani.mtsstudy/.MainActivity
SOCK=""
for k in $(seq 1 45); do
  sleep 2
  SOCK=$(adb shell cat /proc/net/unix | grep -o 'webview_devtools_remote_[0-9]*' | head -1)
  [ -n "$SOCK" ] && break
done
[ -z "$SOCK" ] && { echo "FAIL: app page did not open"; adb exec-out screencap -p > "$OUT/no-page.png"; exit 1; }
adb forward tcp:9222 localabstract:$SOCK
node tools/toon_playtest.js http://127.0.0.1:9222 "$SLUG" "$OUT"; R=$?
adb exec-out screencap -p > "$OUT/phone-screen.png"
adb logcat -d | grep -iE 'chromium|mtsstudy|AndroidRuntime' | tail -200 > "$OUT/logcat.txt"
exit $R
