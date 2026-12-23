#!/usr/bin/env bash
set -euo pipefail
if [ "$1" -lt 33 ]; then exit 0; fi
adb uninstall ru.health360.app.test
adb uninstall ru.health360.app
adb install --no-incremental app/build/outputs/apk/debug/app-debug.apk
adb install -t --no-incremental app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell appops set ru.health360.app SCHEDULE_EXACT_ALARM deny
adb shell am instrument -w -e class ru.health360.app.ReminderPermissionFlowTest ru.health360.app.test/androidx.test.runner.AndroidJUnitRunner > permission-flow.log
cat permission-flow.log
grep -F 'OK (1 test)' permission-flow.log
