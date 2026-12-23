#!/usr/bin/env bash
set -euo pipefail
package=ru.health360.app
root="$(mktemp -d)"
trap 'rm -rf "$root"' EXIT
# This script is destructive ONLY on the disposable CI emulator. Never clear a user's diary.
test "${GITHUB_ACTIONS:-}" = true
test "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" = 1
# A previous emulator snapshot/test installation must not be mistaken for a fresh installation.
for p in "$package.test" "$package"; do
    if adb shell pm path "$p" | grep -q '^package:'; then
        adb uninstall "$p"
    fi
    if adb shell pm path "$p" | grep -q '^package:'; then
        echo "Unexpected existing package: $p" >&2
        exit 1
    fi
done
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb install --no-incremental app/build/outputs/apk/debug/app-debug.apk
adb install -t --no-incremental app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
# Record only existence/size information of synthetic files, never key contents.
adb shell run-as "$package" sh -c 'ls -ld databases no_backup no_backup/diary-db 2>/dev/null || true' || true
# Exercise normal first launch before instrumentation accesses Room.
adb shell svc wifi disable
adb shell svc data disable
adb shell cmd connectivity airplane-mode enable
adb shell pm grant "$package" android.permission.POST_NOTIFICATIONS
adb shell am start -W -n "$package/.MainActivity" | tee "$root/launch.log"
grep -F 'Status: ok' "$root/launch.log"
ready=0
for attempt in $(seq 1 30); do
    adb shell uiautomator dump /sdcard/clean-install-ui.xml >/dev/null 2>&1 || true
    ui="$(adb shell cat /sdcard/clean-install-ui.xml 2>/dev/null || true)"
    if grep -q 'Ещё' <<< "$ui"; then ready=1; break; fi
    sleep 2
done
if [[ "$ready" != 1 ]]; then
    adb shell run-as "$package" ls -la databases no_backup/diary-db || true
    exit 1
fi
adb shell am force-stop "$package"
source ci/offline-test-network.sh
disable_test_network
adb shell am instrument -w -e class ru.health360.app.CleanInstallFixtureTest "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee "$root/seed.log"
if ! grep -F 'OK (1 test)' "$root/seed.log"; then
    adb shell run-as "$package" ls -la databases no_backup/diary-db || true
    exit 1
fi

# Verify the new full-archive backup on the candidate only.
adb shell am instrument -w -e class ru.health360.app.ArchiveRestoreTest "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee "$root/archive.log"
grep -F 'OK (1 test)' "$root/archive.log"

# Verify that a streamed encrypted backup can restore documents larger than the previous limit.
adb shell am instrument -w -e class ru.health360.app.StreamArchiveTest "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee "$root/stream-archive.log"
grep -F 'OK (3 tests)' "$root/stream-archive.log"

# Verify both bundled OCR languages initialize without a network download.
adb shell am instrument -w -e class ru.health360.app.ai.OcrOfflineTest "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee "$root/ocr-offline.log"
grep -F 'OK (1 test)' "$root/ocr-offline.log"

# Verify independent copies of newly imported medical documents.
adb shell am instrument -w -e class ru.health360.app.DocumentStoreTest "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee "$root/document-copy.log"
grep -F 'OK (2 tests)' "$root/document-copy.log"

# Verify paginated report creation on Android.
adb shell am instrument -w -e class ru.health360.app.DoctorReportDeviceTest "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee "$root/report.log"
grep -F 'OK (2 tests)' "$root/report.log"

# Verify three years of synthetic measurements in isolated storage.
adb shell am instrument -w -e class ru.health360.app.MultiYearDiaryTest "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee "$root/multi-year.log"
grep -F 'OK (1 test)' "$root/multi-year.log"
adb logcat -d -s MultiYearDiaryTest:I '*:S'

# Verify report preparation, privacy and URI isolation.
adb shell am instrument -w -e class ru.health360.app.PreparedReportTest "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee "$root/prepared-report.log"
grep -F 'OK (2 tests)' "$root/prepared-report.log"
# Copy only the explicitly generated synthetic examples; never query the user diary.
mkdir -p report-review
for name in compact multipage empty; do
    for ext in pdf xlsx csv; do
        adb exec-out run-as "$package" cat "cache/synthetic-report-review/$name.$ext" > "report-review/$name.$ext"
        test -s "report-review/$name.$ext"
    done
done
adb shell run-as "$package" rm -r cache/synthetic-report-review

# Verify scheduled notification delivery, original icon, atomic completion and distinct skip status.
adb shell am instrument -w -e class ru.health360.app.ReminderCompletionTest "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee "$root/reminder-completion.log"
grep -F 'OK (2 tests)' "$root/reminder-completion.log"

# Verify voluntary medication confirmations are idempotent.
adb shell am instrument -w -e class ru.health360.app.MedicationConfirmationTest "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee "$root/medication-confirm.log"
grep -F 'OK (2 tests)' "$root/medication-confirm.log"

# Verify quantity resources in several device locales.
adb shell am instrument -w -e class ru.health360.app.RussianTextTest "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee "$root/russian-text.log"
grep -F 'OK (1 test)' "$root/russian-text.log"

# Verify lab-photo privacy preflight using only synthetic images.
adb shell am instrument -w -e class ru.health360.app.ai.LabPhotoPrivacyTest "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee "$root/lab-privacy.log"
grep -F 'OK (8 tests)' "$root/lab-privacy.log"

# Verify image orientation before OCR, including mirrored camera EXIF variants.
adb shell am instrument -w -e class ru.health360.app.ai.OcrOrientationTest "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee "$root/ocr-orientation.log"
grep -F 'OK (1 test)' "$root/ocr-orientation.log"

# Verify non-destructive Room adapter and actual crypto provider on the candidate.
adb shell am instrument -w -e class ru.health360.app.PreservingCipherFactoryTest ru.health360.app.test/androidx.test.runner.AndroidJUnitRunner | tee "$root/cipher-safe-open.log"
grep -F 'OK (1 test)' "$root/cipher-safe-open.log"

assert_test_offline
