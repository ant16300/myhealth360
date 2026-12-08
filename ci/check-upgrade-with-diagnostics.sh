#!/usr/bin/env bash
set -u
bash ci/check-upgrade.sh "$@"
result=$?
if (( result != 0 )); then
  mkdir -p diagnostics
  timeout 12s adb logcat -d > diagnostics/logcat.txt 2>&1 || true
  timeout 10s adb shell uiautomator dump /sdcard/upgrade-window.xml || true
  timeout 8s adb pull /sdcard/upgrade-window.xml diagnostics/ || true
  timeout 8s adb exec-out screencap -p > diagnostics/screen.png || true
fi
exit "$result"
