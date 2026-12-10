#!/usr/bin/env bash
set -euo pipefail
adb install --no-incremental app/build/outputs/apk/debug/app-debug.apk
adb install -t --no-incremental app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
source ci/offline-test-network.sh
disable_test_network
adb shell run-as ru.health360.app mkdir -p files
adb exec-in run-as ru.health360.app dd of=files/local-qwen-15b-q4.gguf bs=65536 < model.gguf
adb shell run-as ru.health360.app sha256sum files/local-qwen-15b-q4.gguf | grep -F '6a1a2eb6d15622bf3c96857206351ba97e1af16c30d7a74ee38970e434e9407e'
# Bound the instrumentation even if a native library call cannot be interrupted.
set +e
timeout --kill-after=10s 10m adb shell am instrument -w -e class ru.health360.app.ai.NativeModelDeviceTest ru.health360.app.test/androidx.test.runner.AndroidJUnitRunner | tee model-test.log
status=${PIPESTATUS[0]}
set -e
adb logcat -d -s MzModelFixture:I '*:S' | tee model-stage.log
test "$status" = 0
grep -F 'OK (1 test)' model-test.log

assert_test_offline
