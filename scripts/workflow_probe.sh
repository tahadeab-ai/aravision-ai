#!/usr/bin/env bash
set -euo pipefail
pkg=ai.tahadeab.aravision.emulator
base=https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/87416418657359cb625c412a48b6e1d6d41c29bd
adb shell run-as "$pkg" mkdir -p no_backup/ocr/tessdata
fetch() {
    local tmp="$RUNNER_TEMP/$1"
    curl -fsSL --proto '=https' --proto-redir '=https' --retry 3 --max-time 240 "$base/$2" -o "$tmp"
    test "$(stat -c %s "$tmp")" = "$3"
    echo "$4  $tmp" | sha256sum -c -
    adb push "$tmp" "/data/local/tmp/$1"
    adb shell "cat /data/local/tmp/$1 | run-as $pkg sh -c 'cat > no_backup/ocr/tessdata/$1'"
    adb shell run-as "$pkg" sha256sum "no_backup/ocr/tessdata/$1" | grep -F "$4"
}
fetch ara.traineddata ara.traineddata 1432056 e3206d3dc87fd50c24a0fb9f01838615911d25168f4e64415244b67d2bb3e729
fetch eng.traineddata eng.traineddata 4113088 7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2
base=https://huggingface.co/PaddlePaddle/arabic_PP-OCRv5_mobile_rec_onnx/resolve/14aaedcd75825982689ecf5cd64ab33ee083215a
fetch arabic.onnx inference.onnx 7998947 799113ebf267fbe742deb99eb36e8d42c9ddc5291ceacf92add41b4d52a59110
timeout 360 adb shell am instrument -w -e class ai.tahadeab.aravision.WorkflowProbeTest "$pkg.test/androidx.test.runner.AndroidJUnitRunner" | tee runtime-evidence/workflow-probe.txt
adb logcat -d -v raw -s AraWorkflow:I | tee runtime-evidence/workflow-metrics.txt
grep -q 'OK (3 tests)' runtime-evidence/workflow-probe.txt
