#!/usr/bin/env bash
set -euo pipefail
test "${GITHUB_ACTIONS:-}" = true
test "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" = 1
pkg=ru.health360.app
candidate=app/build/outputs/apk/release/app-release.apk
if adb shell pm path "$pkg" | grep -q '^package:'; then adb uninstall "$pkg"; fi
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb shell svc wifi disable
adb shell svc data disable
ready() {
  local stage="$1" ui="" attempt
  echo "Checking visible diary after $stage"
  adb shell input keyevent KEYCODE_WAKEUP
  adb shell wm dismiss-keyguard
  adb shell am start -W -n "$pkg/.MainActivity"
  for attempt in $(seq 1 30); do
    # Do not accept a hierarchy left behind by a previous launch.
    adb shell rm -f /sdcard/signature-21.xml
    if adb shell uiautomator dump /sdcard/signature-21.xml >/dev/null 2>&1; then
      ui="$(adb shell cat /sdcard/signature-21.xml 2>/dev/null || true)"
      if grep -q 'Не удалось открыть дневник' <<< "$ui"; then break; fi
      if grep -q 'Ещё' <<< "$ui" && grep -q 'package="ru.health360.app"' <<< "$ui"; then
        echo "Visible diary confirmed: $stage"
        return 0
      fi
    fi
    sleep 2
  done
  printf '%s\n' "$ui" > "signed-evidence/$stage-failure.xml"
  adb shell dumpsys window > "signed-evidence/$stage-window.txt" || true
  adb shell dumpsys activity activities > "signed-evidence/$stage-activities.txt" || true
  adb logcat -d -b crash > "signed-evidence/$stage-crash.txt" || true
  adb exec-out screencap -p > "signed-evidence/$stage-screen.png" || true
  echo "::error::Diary not visible after $stage"
  return 1
}
install_time() { adb shell dumpsys package "$pkg" | tr -d '\r' | sed -n 's/^ *firstInstallTime=//p' | head -n 1; }
adb install --no-incremental previous/moe-zdorovie-2.0.0.apk
adb shell pm grant "$pkg" android.permission.POST_NOTIFICATIONS
ready baseline-launch
before="$(install_time)"
test -n "$before"
sleep 2
adb install -r --no-incremental "$candidate"
test "$before" = "$(install_time)"
ready upgraded-launch
adb shell dumpsys package "$pkg" | grep -E 'versionName=2\.1\.0(-alpha[0-9]+)?'
adb shell am force-stop "$pkg"
ready repeated-launch
echo "Production signatures match; in-place installation and repeated launch passed." | tee signed-evidence/upgrade-launch.txt
adb uninstall "$pkg"
adb install --no-incremental "$candidate"
adb shell pm grant "$pkg" android.permission.POST_NOTIFICATIONS
ready clean-launch
echo "Production-signed clean installation passed." | tee signed-evidence/clean-launch.txt
