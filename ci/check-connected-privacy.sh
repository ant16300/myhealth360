#!/usr/bin/env bash
set -euo pipefail
adb install --no-incremental app/build/outputs/apk/debug/app-debug.apk
adb install -t --no-incremental app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb shell pm grant ru.health360.app android.permission.POST_NOTIFICATIONS
adb shell am instrument -w -e class ru.health360.app.ConnectedPrivacyTest ru.health360.app.test/androidx.test.runner.AndroidJUnitRunner | tee /tmp/connected-privacy.log
grep -F 'OK (1 test)' /tmp/connected-privacy.log
