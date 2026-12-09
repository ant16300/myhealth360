#!/usr/bin/env bash
set -euo pipefail
pkg=ru.health360.app
candidate=app/build/outputs/apk/release/app-release.apk
# Clean, disposable emulator only; no personal records or production devices.
# No APK is re-signed, and no production key is present during this step.
first_install_time() {
  adb shell dumpsys package "$pkg" | tr -d '\r' | sed -n 's/^ *firstInstallTime=//p' | head -n 1
}
for version in 1.7.5 1.7.6; do
  adb install --no-incremental "previous/moe-zdorovie-$version.apk"
  before="$(first_install_time)"
  test -n "$before"
  # Ensure an accidental reinstall would have a different timestamp.
  sleep 2
  adb install -r --no-incremental "$candidate"
  after="$(first_install_time)"
  test "$before" = "$after"
  adb shell dumpsys package "$pkg" | grep -F 'versionName=2.0.0-alpha01'
  adb shell am start -W -n "$pkg/.MainActivity" | tee /tmp/signed-launch.log
  grep -F 'Status: ok' /tmp/signed-launch.log
  ready=0
  for attempt in $(seq 1 30); do
    adb shell uiautomator dump /sdcard/health-upgrade-ui.xml >/dev/null 2>&1 || true
    if adb shell cat /sdcard/health-upgrade-ui.xml | grep -q 'Не удалось открыть дневник'; then
      echo "Encrypted diary failed to open"
      exit 1
    fi
    if adb shell cat /sdcard/health-upgrade-ui.xml | grep -q 'Ещё'; then
      ready=1
      break
    fi
    sleep 2
  done
  test "$ready" = 1
  test -n "$(adb shell pidof "$pkg" | tr -d '\r')"
  echo "Original signed APK $version updated in place without reinstall."
  adb uninstall "$pkg"
done
