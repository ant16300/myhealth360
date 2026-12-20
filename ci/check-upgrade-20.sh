#!/usr/bin/env bash
set -euo pipefail
test "${GITHUB_ACTIONS:-}" = true
test "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" = 1
package=ru.health360.app
root="$(mktemp -d)"
trap 'rm -rf "$root"' EXIT
baseline="${1:?Exact published 2.0.0 APK required}"
candidate=app/build/outputs/apk/debug/app-debug.apk
tests=app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
printf '%s  %s\n' 235d69af6c658286ac1a67eed898b284fcb9e498ebd759d2bcbe6fc01aba9c08 "$baseline" | sha256sum -c
tools_dir="$(dirname "$(find "$ANDROID_HOME/build-tools" -type f -name apksigner | sort -V | tail -1)")"
"$tools_dir/apksigner" verify "$baseline"
"$tools_dir/aapt" dump badging "$baseline" | grep -F "package: name='$package' versionCode='18' versionName='2.0.0'"
"$tools_dir/aapt" dump badging "$candidate" | grep -E "package: name='$package' versionCode='19' versionName='2.1.0(-alpha[0-9]+)?'"
# Separate data migration from production signing. One disposable test key signs all three APKs.
key="$root/fixture.p12"
keytool -genkeypair -storetype PKCS12 -keystore "$key" -alias fixture -keyalg RSA -keysize 2048 -validity 30 -dname "CN=CI emulator only" -storepass testonly -keypass testonly
for pair in "baseline:$baseline" "candidate:$candidate" "tests:$tests"; do
    name="${pair%%:*}"; apk="${pair#*:}"
    "$tools_dir/apksigner" sign --ks "$key" --ks-key-alias fixture --ks-pass pass:testonly --key-pass pass:testonly --out "$root/$name.apk" "$apk"
    "$tools_dir/apksigner" verify "$root/$name.apk"
done
for p in "$package.test" "$package"; do
    if adb shell pm path "$p" | grep -q '^package:'; then adb uninstall "$p"; fi
done
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb install --no-incremental "$root/baseline.apk"
adb install -t --no-incremental "$root/tests.apk"
source ci/offline-test-network.sh
disable_test_network
phase() {
    adb shell am instrument -w -e class ru.health360.app.UpgradeFrom20Test -e phase "$1" "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee "$root/$1.log"
    grep -F 'OK (1 test)' "$root/$1.log"
}
phase seed
install_time() { adb shell dumpsys package "$package" | tr -d '\r' | sed -n 's/^ *firstInstallTime=//p' | head -n 1; }
before="$(install_time)"
test -n "$before"
sleep 2
adb install -r --no-incremental "$root/candidate.apk"
test "$before" = "$(install_time)"
phase check
adb shell am force-stop "$package"
phase check
assert_test_offline
echo 'Published 2.0.0 fixture migrated in place twice verified, using a disposable test signing key.'
