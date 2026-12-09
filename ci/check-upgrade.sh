#!/usr/bin/env bash
set -euo pipefail

baseline="${1:?Original APK path required}"
package=ru.health360.app
apksigner="$(find "$ANDROID_HOME/build-tools" -type f -name apksigner | sort -V | tail -1)"
aapt="$(dirname "$apksigner")/aapt"
root="$(mktemp -d)"
trap 'rm -rf "$root"' EXIT
version="${2:-1.7.5}"
case "$version" in
  1.7.4) code=15; sha=6172e93fee0ba9fca65cc6b34005a22bc0b8fa140de9d065325d2bf46efe2fa0 ;;
  1.7.5) code=16; sha=9e1197d757ec7d5eb4275ccb97454fe5128d572d8563ee0bed719da76cef0a3a ;;
  1.7.6) code=17; sha=663b555d4ad42a2f9d06eca31bb9b35ab8f6cb40d1595dc330e92bcf57947375 ;;
  *) echo "Unsupported baseline: $version" >&2; exit 1 ;;
esac
printf '%s  %s\n' "$sha" "$baseline" | sha256sum -c
"$aapt" dump badging "$baseline" > "$root/old.txt"
grep -F "package: name='$package' versionCode='$code' versionName='$version'" "$root/old.txt"
if [[ "${PREBUILT_UPGRADE_APKS:-0}" != 1 ]]; then
  ./gradlew --no-daemon --stacktrace :app:assembleDebug :app:assembleDebugAndroidTest
fi
debug=app/build/outputs/apk/debug/app-debug.apk
tests=app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
"$aapt" dump badging "$debug" > "$root/new.txt"
grep -F "package: name='$package' versionCode='18' versionName='2.0.0-alpha01'" "$root/new.txt"
# Re-sign all three APKs with one ephemeral key. The Android emulator action
# can use a different Android user home from Gradle; never depend on that key.
key="$root/fixture-signing.p12"
keytool -genkeypair -storetype PKCS12 -keystore "$key" -alias upgradefixture \
  -keyalg RSA -keysize 2048 -validity 30 -dname "CN=Emulator Test Only" -storepass testonly -keypass testonly
for apk in "$baseline" "$debug" "$tests"; do
  case "$apk" in
    "$baseline") out=previous-test ;;
    "$debug") out=candidate-test ;;
    *) out=instrumentation-test ;;
  esac
  "$apksigner" sign --ks "$key" --ks-key-alias upgradefixture --ks-pass pass:testonly \
    --key-pass pass:testonly --out "$root/$out.apk" "$apk"
  "$apksigner" verify "$root/$out.apk"
done
base64 -d > "$root/health360-upgrade-fixture.png" <<'PNG'
iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+/r9sAAAAASUVORK5CYII=
PNG
fixture_sha="$(sha256sum "$root/health360-upgrade-fixture.png" | cut -d ' ' -f 1)"
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb shell mkdir -p /sdcard/Download
adb push "$root/health360-upgrade-fixture.png" /sdcard/Download/health360-upgrade-fixture.png
adb install --no-incremental "$root/previous-test.apk"
# Keep the fixture focused on migration, not the unrelated first-launch prompt.
adb shell pm grant "$package" android.permission.POST_NOTIFICATIONS
adb install -t --no-incremental "$root/instrumentation-test.apk"
phase() {
  local mode="$1"
  adb shell am instrument -w -e class ru.health360.app.UpgradeTest -e phase "$mode" \
      -e fixtureSha "$fixture_sha" -e baselineVersion "$version" "$package.test/androidx.test.runner.AndroidJUnitRunner" |
    tee "$root/$mode.log"
  grep -F 'OK (1 test)' "$root/$mode.log"
}
phase seed
adb install -r --no-incremental "$root/candidate-test.apk"
phase check

# Verify the new full-archive backup on the candidate only.
adb shell am instrument -w -e class ru.health360.app.ArchiveRestoreTest "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee "$root/archive.log"
grep -F 'OK (1 test)' "$root/archive.log"

# Verify that a streamed encrypted backup can restore documents larger than the previous limit.
adb shell am instrument -w -e class ru.health360.app.StreamArchiveTest "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee "$root/stream-archive.log"
grep -F 'OK (1 test)' "$root/stream-archive.log"

# Verify both bundled OCR languages initialize without a network download.
adb shell am instrument -w -e class ru.health360.app.ai.OcrOfflineTest "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee "$root/ocr-offline.log"
grep -F 'OK (1 test)' "$root/ocr-offline.log"

# Verify independent copies of newly imported medical documents.
adb shell am instrument -w -e class ru.health360.app.DocumentStoreTest "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee "$root/document-copy.log"
grep -F 'OK (1 test)' "$root/document-copy.log"

# Verify paginated report creation on Android.
adb shell am instrument -w -e class ru.health360.app.DoctorReportDeviceTest "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee "$root/report.log"
grep -F 'OK (1 test)' "$root/report.log"

# Verify image orientation before OCR, including mirrored camera EXIF variants.
adb shell am instrument -w -e class ru.health360.app.ai.OcrOrientationTest "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee "$root/ocr-orientation.log"
grep -F 'OK (1 test)' "$root/ocr-orientation.log"

# Verify non-destructive Room adapter and actual crypto provider on the candidate.
adb shell am instrument -w -e class ru.health360.app.PreservingCipherFactoryTest ru.health360.app.test/androidx.test.runner.AndroidJUnitRunner | tee "$root/cipher-safe-open.log"
grep -F 'OK (1 test)' "$root/cipher-safe-open.log"
