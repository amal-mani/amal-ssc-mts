#!/bin/bash
# Installs the phone app on the emulator, opens it, and plays one cartoon through (tools/toon_playtest.js).
# bash tools/playtest_android.sh <apk> <toon slug> <output folder>
set -u
APK=$1; SLUG=$2; OUT=$3; mkdir -p "$OUT"
# wait until the phone has really finished starting (package manager ready), then install with a time limit and retries
adb wait-for-device
for k in $(seq 1 60); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ] && adb shell pm path android >/dev/null 2>&1 && break; sleep 3; done
OK=0
for k in 1 2 3; do timeout 150 adb install -r "$APK" && { OK=1; break; }; echo "install try $k failed"; sleep 10; done
[ $OK = 1 ] || { echo "FAIL: could not install the app"; exit 1; }
adb shell am start -n com.amalmani.mtsstudy/.MainActivity
SOCK=""
for k in $(seq 1 45); do
  sleep 2
  SOCK=$(adb shell cat /proc/net/unix | grep -o 'webview_devtools_remote_[0-9]*' | head -1)
  [ -n "$SOCK" ] && break
done
[ -z "$SOCK" ] && { echo "FAIL: app page did not open"; adb exec-out screencap -p > "$OUT/no-page.png"; exit 1; }
adb forward tcp:9222 localabstract:$SOCK
timeout 1800 node tools/toon_playtest.js http://127.0.0.1:9222 "$SLUG" "$OUT"; R=$?
timeout 30 adb exec-out screencap -p > "$OUT/phone-screen.png"
timeout 60 adb logcat -d | grep -iE 'chromium|mtsstudy|AndroidRuntime' | tail -200 > "$OUT/logcat.txt"
exit $R
