#!/usr/bin/env bash
set -eu
mkdir -p runtime-evidence
adb shell wm size 1080x2400
adb shell wm density 440
status=0
./gradlew -PemulatorTest=true :app:connectedDebugAndroidTest -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true > "$RUNNER_TEMP/runtime.log" 2>&1 || status=$?
adb pull /sdcard/Android/data/ai.tahadeab.aravision.emulator/files/screens/. runtime-evidence/ || true
grep -E 'FAILED|AssertionError|Caused by:|Exception:|RuntimeNavigationTest.kt:|tests completed|All tests passed' "$RUNNER_TEMP/runtime.log" | sed -E 's@(content|file)://[^ ]+@[private]@g' | tail -30 | tee runtime-evidence/status.txt
if [ "$status" -ne 0 ]; then exit "$status"; fi
test "$(find runtime-evidence -name '*.png' | wc -l)" -eq 8
