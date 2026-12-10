#!/usr/bin/env bash
set -euo pipefail
pkg=ru.health360.app
candidate=app/build/outputs/apk/release/app-release.apk
# Fresh disposable emulator; no re-signing or installation of historical APKs.
adb install --no-incremental "$candidate"
expected_version=$(sed -nE 's/^[[:space:]]*versionName[[:space:]]*=[[:space:]]*"(2\.0\.0(-alpha01)?)"[[:space:]]*$/\1/p' app/build.gradle.kts)
test -n "$expected_version"
adb shell dumpsys package "$pkg" | tr -d '\r' | grep -E "^[[:space:]]*versionName=" | grep -Fx "    versionName=$expected_version" || { adb shell dumpsys package "$pkg" | tr -d '\r' | sed -nE 's/^[[:space:]]*versionName=([^[:space:]]+)[[:space:]]*$/\1/p' | grep -Fx "$expected_version"; }
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
if [[ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" -ge 33 ]]; then
  adb shell pm grant "$pkg" android.permission.POST_NOTIFICATIONS
fi
adb shell am start -W -n "$pkg/.MainActivity" | tee /tmp/signed-clean-launch.log
grep -F 'Status: ok' /tmp/signed-clean-launch.log
ready=0
for attempt in $(seq 1 30); do
  adb shell uiautomator dump /sdcard/health-clean-ui.xml >/dev/null 2>&1 || true
  if adb shell cat /sdcard/health-clean-ui.xml | grep -q 'Не удалось открыть дневник'; then
    echo "Encrypted diary failed to open"
    exit 1
  fi
  if adb shell cat /sdcard/health-clean-ui.xml | grep -q 'Ещё'; then
    ready=1
    break
  fi
  sleep 2
done
test "$ready" = 1
test -n "$(adb shell pidof "$pkg" | tr -d '\r')"
echo "Production-signed APK clean installation and diary launch passed."
adb uninstall "$pkg"
