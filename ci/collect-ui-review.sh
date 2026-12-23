#!/usr/bin/env bash
set -euo pipefail
# Refuse to collect anything outside a fresh GitHub-hosted emulator.
test "${GITHUB_ACTIONS:-}" = true
test "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" = 1
mkdir -p ui-review
names=(01-home 02-diary 03-measurement 04-medicines 05-reminders 06-analytics 07-archive 08-lab 09-backup 10-light-appearance 11-dark-appearance 12-about 13-medication-event report-options report-ready report-preview report-preview-save-picker report-preview-save-cancelled report-preview-page2 home-vitals)
missing=0
for name in "${names[@]}"; do
    if adb exec-out run-as ru.health360.app cat "cache/ui-review/$name.png" > "ui-review/$name.png"; then
        if ! python3 -c 'import sys,struct; f=open(sys.argv[1],"rb"); assert f.read(8)==b"\x89PNG\r\n\x1a\n"; assert f.read(8)==b"\x00\x00\x00\rIHDR"; w,h=struct.unpack(">II",f.read(8)); assert w>0 and h>0' "ui-review/$name.png"; then
            rm -f "ui-review/$name.png"
            missing=1
        fi
    else
        rm -f "ui-review/$name.png"
        missing=1
    fi
done
# Include diagnostics from a failed card test; optional, not part of the 13 required screens.
for i in 0 1 2; do
    for j in 0 1 2; do
        for name in "card-before-$i-$j.png" "card-failure-$i-$j.png" "card-failure-$i-$j.xml" "card-tap-$i-$j.txt"; do
            if ! adb exec-out run-as ru.health360.app cat "cache/ui-review/$name" > "ui-review/$name" 2>/dev/null; then
                rm -f "ui-review/$name"
            fi
        done
    done
done
# Collect the exact failed manual form before another test replaces its window.
# These files contain only synthetic CI test data.
for name in manual-lab-failure.png manual-lab-failure.xml manual-lab-failure-window.txt manual-lab-failure-ime.txt analytics-failure.png analytics-failure.xml medicine-editor-failure.png medicine-editor-failure.xml backup-verified-top.png backup-verified-counts.png backup-verified-failure.png backup-verified-failure.xml backup-picker-open.png backup-picker-cancelled.png backup-picker-failure.png backup-picker-failure.xml backup-picker-failure-window.txt report-preview-save-failure.png report-preview-save-failure.xml report-preview-scroll-failure.png report-preview-scroll-failure.xml; do
    if ! adb exec-out run-as ru.health360.app cat "cache/ui-review/$name" > "ui-review/$name" 2>/dev/null; then
        rm -f "ui-review/$name"
    elif [ ! -s "ui-review/$name" ] || grep -aq '^cat: ' "ui-review/$name"; then
        rm -f "ui-review/$name"
    fi
done
test "$missing" = 0
