#!/usr/bin/env bash
set -eu
mkdir -p runtime-evidence
adb shell wm size 1080x2400
adb shell wm density 440
status=0
./gradlew -PemulatorTest=true :app:connectedDebugAndroidTest -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true > "$RUNNER_TEMP/runtime.log" 2>&1 || status=$?
if [ "$status" -ne 0 ]; then
    adb exec-out screencap -p > runtime-evidence/emulator-failure.png
    adb shell run-as ai.tahadeab.aravision.emulator sh -c "'find no_backup/drafts -type f | wc -l'" > runtime-evidence/draft-count.txt || true
fi
adb pull /sdcard/Android/data/ai.tahadeab.aravision.emulator/files/screens/. runtime-evidence/ || true
grep -E 'FAILED|AssertionError|Caused by:|Exception:|RuntimeNavigationTest.kt:|tests completed|All tests passed' "$RUNNER_TEMP/runtime.log" | sed -E 's@(content|file)://[^ ]+@[private]@g' | tail -30 | tee runtime-evidence/status.txt
if [ "$status" -ne 0 ]; then exit "$status"; fi
test "$(find runtime-evidence -name '*.png' | wc -l)" -eq 9
pkg=ai.tahadeab.aravision.emulator
adb logcat -d -s AraThumb:I -v raw > runtime-evidence/thumbnails-ms.txt
adb shell am start -S -W -n "$pkg/ai.tahadeab.aravision.MainActivity" > runtime-evidence/cold.txt
adb shell dumpsys gfxinfo "$pkg" reset >/dev/null
for i in 1 2 3 4 5; do
  adb shell input swipe 530 1630 530 440 350
  adb shell input swipe 530 440 530 1630 350
done
adb shell dumpsys gfxinfo "$pkg" > runtime-evidence/frames.txt
adb shell dumpsys meminfo "$pkg" > runtime-evidence/memory.txt
bash scripts/upgrade.sh
