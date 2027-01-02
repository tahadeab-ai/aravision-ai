#!/usr/bin/env bash
set -eu
mkdir -p runtime-evidence
adb shell wm size 1080x2400
adb shell wm density 440
pkg=ai.tahadeab.aravision.emulator
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb install --no-streaming -r app/build/outputs/apk/debug/app-debug.apk
adb install --no-streaming -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell pm clear "$pkg"
timeout 90 adb shell am instrument -w -e class ai.tahadeab.aravision.MiniIndexTest "$pkg.test/androidx.test.runner.AndroidJUnitRunner" | tee runtime-evidence/mini-index.txt
grep -q 'OK (1 test)' runtime-evidence/mini-index.txt
if [[ "${2:-offline}" == mini ]]; then
    bash scripts/mini_probe.sh
    adb shell pm clear "$pkg"
fi
if [[ "${3:-normal}" == workflows ]]; then
    bash scripts/workflow_probe.sh
    adb shell pm clear "$pkg"
fi
timeout 150 adb shell am instrument -w -e class ai.tahadeab.aravision.PerformanceTest ai.tahadeab.aravision.emulator.test/androidx.test.runner.AndroidJUnitRunner | tee runtime-evidence/performance.txt
grep -q 'OK (1 test)' runtime-evidence/performance.txt
adb logcat -d -s AraPerf:I -v raw | tee runtime-evidence/metrics.txt
adb shell pm clear ai.tahadeab.aravision.emulator
timeout 90 adb shell am instrument -w -e class ai.tahadeab.aravision.OrganizationTest "$pkg.test/androidx.test.runner.AndroidJUnitRunner" | tee runtime-evidence/organization.txt
grep -q 'OK (1 test)' runtime-evidence/organization.txt
adb shell pm clear "$pkg"
timeout 90 adb shell am instrument -w -e class ai.tahadeab.aravision.InteropTest "$pkg.test/androidx.test.runner.AndroidJUnitRunner" | tee runtime-evidence/interop.txt
grep -q 'OK (1 test)' runtime-evidence/interop.txt
adb shell pm clear "$pkg"
timeout 180 adb shell am instrument -w -e class ai.tahadeab.aravision.BackupTest "$pkg.test/androidx.test.runner.AndroidJUnitRunner" | tee runtime-evidence/backup.txt
grep -q 'OK (1 test)' runtime-evidence/backup.txt
adb shell pm clear "$pkg"
studio_status=0
adb logcat -c
(
    sleep 70
    adb exec-out screencap -p > runtime-evidence/studio-probe.png
    adb logcat -d -v raw -s AraUiTest:I | tail -40 > runtime-evidence/studio-steps.txt
    adb shell dumpsys activity top | grep -E 'ACTIVITY|mResumed' | head -5 || true
    adb logcat -d -v raw -s AndroidRuntime:E TestRunner:E | grep -E 'Exception|Error|StudioNavigationTest.kt' | tail -18 || true
) &
studio_probe=$!
timeout 180 adb shell am instrument -w -e class ai.tahadeab.aravision.StudioNavigationTest "$pkg.test/androidx.test.runner.AndroidJUnitRunner" > runtime-evidence/studio.txt 2>&1 || studio_status=$?
kill "$studio_probe" 2>/dev/null || true
wait "$studio_probe" 2>/dev/null || true
grep -q 'OK (1 test)' runtime-evidence/studio.txt || studio_status=1
if [ "$studio_status" -ne 0 ]; then
    adb logcat -d -v raw -s AraUiTest:I | tail -40
    adb exec-out screencap -p > runtime-evidence/studio-failure.png
    tail -30 runtime-evidence/studio.txt
    adb shell am force-stop "$pkg"
fi
# Preserve independent navigation evidence even when the studio check failed.
adb shell setprop log.tag.AraVisionCV DEBUG
status=0
navigation_timeout=270
endurance=false
attempts=(1 2)
if [[ "${1:-normal}" == endurance ]]; then
    navigation_timeout=2160
    endurance=true
    attempts=(1)
    adb logcat -T 1 -v epoch -s AraVisionCV:D AraEndurance:I > runtime-evidence/endurance.log &
    logger_pid=$!
    trap 'kill "$logger_pid" 2>/dev/null || true' EXIT
fi
for attempt in "${attempts[@]}"; do
    adb shell pm clear "$pkg"
    status=0
    (
        sleep 110
        adb logcat -d -v raw -s AraUiTest:I | tail -65 > "runtime-evidence/navigation-$attempt.txt"
        adb exec-out screencap -p > "runtime-evidence/navigation-$attempt.png"
        adb shell dumpsys activity top | grep -E 'ACTIVITY|mResumed' | head -5 || true
        adb logcat -d -v raw -s AndroidRuntime:E TestRunner:E | grep -E 'Exception|Error|RuntimeNavigationTest.kt' | tail -18 || true
    ) &
    probe=$!
    timeout "$navigation_timeout" adb shell am instrument -w -e endurance "$endurance" -e class ai.tahadeab.aravision.RuntimeNavigationTest "$pkg.test/androidx.test.runner.AndroidJUnitRunner" > "$RUNNER_TEMP/runtime.log" 2>&1 || status=$?
    kill "$probe" 2>/dev/null || true
    wait "$probe" 2>/dev/null || true
    adb logcat -d -v raw -s AraUiTest:I | tail -65
    if [ "$status" -ne 124 ]; then break; fi
    adb pull /sdcard/Android/data/ai.tahadeab.aravision.emulator/files/screens/. runtime-evidence/ || true
    echo "Instrumentation timeout on attempt $attempt"
    adb shell am force-stop "$pkg"
    adb shell dumpsys activity top | grep -E 'ACTIVITY|mResumed' | head -5 || true
    adb exec-out screencap -p > "runtime-evidence/attempt-$attempt.png"
done
if [[ "$endurance" == true && "$status" == 0 ]]; then
    python3 scripts/check_endurance.py runtime-evidence/endurance.log > runtime-evidence/endurance.txt
    cat runtime-evidence/endurance.txt
fi
grep -q 'OK (2 tests)' "$RUNNER_TEMP/runtime.log" || status=1
if [ "$status" -ne 0 ]; then
    adb exec-out screencap -p > runtime-evidence/emulator-failure.png
    adb shell run-as ai.tahadeab.aravision.emulator sh -c "'find no_backup/drafts -type f | wc -l'" > runtime-evidence/draft-count.txt || true
fi
adb pull /sdcard/Android/data/ai.tahadeab.aravision.emulator/files/screens/. runtime-evidence/ || true
grep -E 'FAILED|AssertionError|Caused by:|Exception:|[A-Za-z]+\.(kt|java):[0-9]+|tests completed|All tests passed|OK \(' "$RUNNER_TEMP/runtime.log" | sed -E 's@(content|file)://[^ ]+@[private]@g' | tail -30 | tee runtime-evidence/status.txt
if [ "$status" -ne 0 ]; then exit "$status"; fi
for route in home-empty library-empty tools settings chat-empty translation model-manager spatial-model merge-pdf book-gutter crop-adjusted enhance-adjusted library-list library-grid pdf-settings pdf-viewer pdf-thumbnails scanner-batch document pdf-editor; do
    test -s "runtime-evidence/$route.png"
    test -s "runtime-evidence/$route-ar-dark.png"
    test -s "runtime-evidence/$route-en-dark.png"
    test -s "runtime-evidence/$route-ar-light.png"
done
test "$(find runtime-evidence -name '0*.png' | wc -l)" -eq 9
pkg=ai.tahadeab.aravision.emulator
adb logcat -d -s AraVisionCV:D -v raw | grep "^analysis_ns=" > runtime-evidence/analysis.txt || true
python3 - <<'PY'
from pathlib import Path
import math
samples = sorted(int(row.split("=")[1]) / 1e6 for row in
                 Path("runtime-evidence/analysis.txt").read_text().splitlines()
                 if row.startswith("analysis_ns=") and row[12:].isdigit())
if samples:
    print(f"Camera analyzer (emulator): n={len(samples)}, "
          f"p50={samples[math.ceil(.50*len(samples))-1]:.3f} ms, "
          f"p95={samples[math.ceil(.95*len(samples))-1]:.3f} ms")
else:
    print("No camera timing samples recorded")
PY
adb logcat -d -s AraThumb:I -v raw > runtime-evidence/thumbnails-ms.txt
adb shell am start -S -W -n "$pkg/ai.tahadeab.aravision.MainActivity" > runtime-evidence/cold.txt
adb shell dumpsys gfxinfo "$pkg" reset >/dev/null
for i in 1 2 3 4 5; do
  adb shell input swipe 530 1630 530 440 350
  adb shell input swipe 530 440 530 1630 350
done
adb shell dumpsys gfxinfo "$pkg" > runtime-evidence/frames.txt
adb shell dumpsys meminfo "$pkg" > runtime-evidence/memory.txt
# The runner creates a disposable API 31 AVD. Run after recording normal-size metrics.
(
    set -eu
    test "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" = 1
    old_font=$(adb shell settings get system font_scale | tr -d '\r')
    old_ime=$(adb shell settings get secure show_ime_with_hard_keyboard | tr -d '\r')
    restore_setting() {
        if [ "$3" = null ]; then adb shell settings delete "$1" "$2"
        else adb shell settings put "$1" "$2" "$3"; fi
    }
    restore_viewport() {
        adb shell wm size 1080x2400
        adb shell wm density 440
        restore_setting system font_scale "$old_font"
        restore_setting secure show_ime_with_hard_keyboard "$old_ime"
    }
    trap restore_viewport EXIT
    adb shell settings put secure show_ime_with_hard_keyboard 1
    mkdir -p runtime-evidence/adaptive
    for profile in narrow note large tablet; do
        case "$profile" in
            narrow) size=720x1560; density=360; font=1.0 ;;
            note) size=1080x2280; density=420; font=1.0 ;;
            large) size=1080x2400; density=440; font=1.5 ;;
            tablet) size=1200x1920; density=240; font=1.0 ;;
        esac
        adb shell pm clear "$pkg"
        adb shell wm size "$size"
        adb shell wm density "$density"
        adb shell settings put system font_scale "$font"
        timeout 65 adb shell am instrument -w -e class ai.tahadeab.aravision.AdaptiveLayoutTest -e profile "$profile" "$pkg.test/androidx.test.runner.AndroidJUnitRunner" | tee "runtime-evidence/adaptive/$profile.txt"
        adb pull "/sdcard/Android/data/$pkg/files/adaptive/." runtime-evidence/adaptive/ || true
        grep -q 'OK (1 test)' "runtime-evidence/adaptive/$profile.txt"
        test -s "runtime-evidence/adaptive/$profile-ar-dark.png"
        test -s "runtime-evidence/adaptive/$profile-en-light.png"
    done
    test -s runtime-evidence/adaptive/note-keyboard.png
)
bash scripts/upgrade.sh

test "$studio_status" -eq 0
