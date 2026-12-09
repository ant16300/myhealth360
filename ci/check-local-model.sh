#!/usr/bin/env bash
set -euo pipefail
adb install --no-incremental app/build/outputs/apk/debug/app-debug.apk
adb install -t --no-incremental app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell run-as ru.health360.app mkdir -p files
adb exec-in run-as ru.health360.app dd of=files/local-qwen-q4.gguf bs=65536 < model.gguf
adb shell run-as ru.health360.app sha256sum files/local-qwen-q4.gguf | grep -F '74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db'
adb shell am instrument -w -e class ru.health360.app.ai.NativeModelDeviceTest ru.health360.app.test/androidx.test.runner.AndroidJUnitRunner | tee model-test.log
grep -F 'OK (1 test)' model-test.log
