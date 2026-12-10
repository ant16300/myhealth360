#!/usr/bin/env bash
# Sourced only by disposable emulator jobs; never changes a user's device.
disable_test_network() {
    local sdk
    sdk="$(adb shell getprop ro.build.version.sdk | tr -d '\r')"
    [[ "$sdk" =~ ^[0-9]+$ ]]
    if (( sdk < 30 )); then
        # Older Android lacks the connectivity airplane-mode shell command.
        # Disposable emulator only: set the legacy global flag and broadcast.
        adb shell settings put global airplane_mode_on 1
        adb shell am broadcast -a android.intent.action.AIRPLANE_MODE --ez state true
    else
        adb shell cmd connectivity airplane-mode enable
    fi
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
