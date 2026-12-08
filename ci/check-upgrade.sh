#!/usr/bin/env bash
set -euo pipefail

baseline="${1:?Original APK path required}"
package=ru.health360.app
apksigner="$(find "$ANDROID_HOME/build-tools" -type f -name apksigner | sort -V | tail -1)"
aapt="$(dirname "$apksigner")/aapt"
key="$HOME/.android/debug.keystore"
root="$(mktemp -d)"
trap 'rm -rf "$root"' EXIT
sha=9e1197d757ec7d5eb4275ccb97454fe5128d572d8563ee0bed719da76cef0a3a
printf '%s  %s\n' "$sha" "$baseline" | sha256sum -c
"$aapt" dump badging "$baseline" > "$root/old.txt"
grep -F "package: name='$package' versionCode='16' versionName='1.7.5'" "$root/old.txt"
./gradlew --no-daemon :app:assembleDebug :app:assembleDebugAndroidTest
debug=app/build/outputs/apk/debug/app-debug.apk
tests=app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
"$aapt" dump badging "$debug" > "$root/new.txt"
grep -F "package: name='$package' versionCode='17' versionName='1.7.6'" "$root/new.txt"
# Keep the original application bytes but use the same CI debug certificate for
# both APKs, allowing instrumentation without ever handling production keys.
"$apksigner" sign --ks "$key" --ks-key-alias androiddebugkey --ks-pass pass:android \
  --key-pass pass:android --out "$root/previous-test.apk" "$baseline"
"$apksigner" verify "$root/previous-test.apk"
base64 -d > "$root/health360-upgrade-fixture.png" <<'PNG'
iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+/r9sAAAAASUVORK5CYII=
PNG
fixture_sha="$(sha256sum "$root/health360-upgrade-fixture.png" | cut -d ' ' -f 1)"
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb shell mkdir -p /sdcard/Download
adb push "$root/health360-upgrade-fixture.png" /sdcard/Download/health360-upgrade-fixture.png
adb install --no-incremental "$root/previous-test.apk"
adb install -t --no-incremental "$tests"
phase() {
  local mode="$1"
  adb shell am instrument -w -e class ru.health360.app.UpgradeTest -e phase "$mode" \
      -e fixtureSha "$fixture_sha" "$package.test/androidx.test.runner.AndroidJUnitRunner" |
    tee "$root/$mode.log"
  grep -F 'OK (1 test)' "$root/$mode.log"
}
phase seed
adb install -r --no-incremental "$debug"
phase check
