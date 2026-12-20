#!/usr/bin/env bash
set -euo pipefail
# Refuse to collect anything outside a fresh GitHub-hosted emulator.
test "${GITHUB_ACTIONS:-}" = true
test "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" = 1
mkdir -p ui-review
names=(01-home 02-diary 03-measurement 04-medicines 05-reminders 06-analytics 07-archive 08-lab 09-backup 10-light-appearance 11-dark-appearance 12-about 13-medication-event)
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
test "$missing" = 0
