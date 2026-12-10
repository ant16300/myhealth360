#!/usr/bin/env bash
set -euo pipefail
adb install --no-incremental app/build/outputs/apk/debug/app-debug.apk
adb install -t --no-incremental app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb shell pm grant ru.health360.app android.permission.POST_NOTIFICATIONS
adb shell wm size 1080x1920
adb shell wm density 440
adb shell am instrument -w -e class ru.health360.app.StoreScreenshotFixtureTest ru.health360.app.test/androidx.test.runner.AndroidJUnitRunner | tee /tmp/store-preview.log
grep -F 'OK (1 test)' /tmp/store-preview.log
mkdir -p store-preview
for name in 01-home 02-diary 03-medicines 04-reminders 05-analytics 06-archive; do
  adb exec-out run-as ru.health360.app cat "files/store-screenshots/$name.png" > "store-preview/$name.png"
done
python3 - <<'PY'
from pathlib import Path
import struct
for p in Path("store-preview").glob("*.png"):
    with p.open("rb") as f:
        h = f.read(24)
    assert h[:8] == b"\x89PNG\r\n\x1a\n", p
    w, h = struct.unpack(">II", h[16:24])
    assert (w, h) == (1080, 1920), (p, w, h)
    print(p, w, h)
assert len(list(Path("store-preview").glob("*.png"))) == 6
PY
