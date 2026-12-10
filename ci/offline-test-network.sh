#!/usr/bin/env bash
# Sourced only by disposable emulator jobs; never changes a user's device.
disable_test_network() {
    adb shell cmd connectivity airplane-mode enable
    adb shell svc wifi disable
    adb shell svc data disable
    sleep 5
    adb shell dumpsys connectivity > /tmp/health-offline-connectivity.txt
    assert_test_offline
}
assert_test_offline() {
    local output
    output="$(adb shell am instrument -w -e class ru.health360.app.OfflineConnectivityTest ru.health360.app.test/androidx.test.runner.AndroidJUnitRunner)"
    printf '%s\n' "$output"
    grep -F 'OK (1 test)' <<< "$output"
}
