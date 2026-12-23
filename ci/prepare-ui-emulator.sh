#!/usr/bin/env bash
set -euo pipefail
# Only disposable GitHub-hosted emulators may be rebooted by this script.
test "${GITHUB_ACTIONS:-}" = true
test "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" = 1
api=$1; size=$2; density=$3; font=$4; night=$5; navigation=$6
shell() { timeout 15 adb shell "$@" | tr -d '\r'; }
configure() {
    if shell wm size | grep -F 'Override size:'; then shell wm size reset; fi
    if shell wm density | grep -F 'Override density:'; then shell wm density reset; fi
    shell wm size | grep -Fx "Physical size: $size"
    shell wm density | grep -Fx "Physical density: $density"
    if [ "$(shell settings get system font_scale)" != "$font" ]; then
        shell settings put system font_scale "$font"
    fi
    if [ "$night" != default ]; then
        if ! shell cmd uimode night | grep -Fx "Night mode: $night"; then shell cmd uimode night "$night"; fi
    fi
    if [ "$navigation" != default ]; then
        local overlay="com.android.internal.systemui.navbar.$navigation"
        if ! shell cmd overlay list --user 0 | grep -Fx "[x] $overlay"; then
            shell cmd overlay enable-exclusive --category --user 0 "$overlay"
        fi
    fi
}
verify_configuration() {
    shell wm size | grep -Fx "Physical size: $size"
    shell wm density | grep -Fx "Physical density: $density"
    test "$(shell settings get system font_scale)" = "$font"
    if [ "$night" != default ]; then
        shell cmd uimode night | tee ui-mode.log | grep -Fx "Night mode: $night"
    fi
    if [ "$navigation" != default ]; then
        shell cmd overlay list --user 0 | tee nav-overlays.log | grep -Fx "[x] com.android.internal.systemui.navbar.$navigation"
    fi
}
wait_for_home() {
    local component home focus stable=0
    component=$(shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME | tail -n 1) || return 1
    [[ "$component" =~ ^[[:alnum:]_.]+/[^[:space:]]+$ ]] || return 1
    home=${component%%/*}
    shell am start -W -a android.intent.action.MAIN -c android.intent.category.HOME || return 1
    for _ in {1..15}; do
        focus=$(shell dumpsys window | grep 'mCurrentFocus=' || true)
        printf 'Preflight focus: %s\n' "$focus"
        if [[ "$focus" == *'Application Not Responding:'* ]]; then return 1; fi
        if [[ "$focus" == *"$home/"* ]]; then
            stable=$((stable+1))
            if [ "$stable" -ge 3 ]; then return 0; fi
        else
            stable=0
        fi
        sleep 2
    done
    return 1
}
boot_after_reboot() {
    timeout 90 adb wait-for-device || return 1
    for _ in {1..60}; do
        if [ "$(shell getprop sys.boot_completed || true)" = 1 ]; then return 0; fi
        sleep 2
    done
    return 1
}
configure
# Android 16 has intermittently shown a SystemUI/Quickstep ANR before the app
# starts. Recover only the test environment, before installing either APK.
if [ "$api" = 36 ] && ! wait_for_home; then
    echo 'Infrastructure preflight failed; capturing system state and rebooting once before app installation.'
    shell dumpsys window > ui-preflight-before-reboot-window.log || true
    timeout 15 adb exec-out screencap -p > ui-preflight-before-reboot.png || true
    timeout 30 adb reboot
    boot_after_reboot
    if ! wait_for_home; then
        shell dumpsys window > ui-preflight-final-window.log || true
        timeout 15 adb exec-out screencap -p > ui-preflight-final.png || true
        echo 'Infrastructure preflight failed after one reboot; app UI tests have not run.' >&2
        exit 1
    fi
fi
verify_configuration
