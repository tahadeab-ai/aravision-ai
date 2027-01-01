#!/usr/bin/env bash
set -euo pipefail
pkg=ai.tahadeab.aravision.emulator
base=https://huggingface.co/sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2/resolve/e8f8c211226b894fcb81acc59f3b34ba3efd5f42
adb shell run-as "$pkg" mkdir -p no_backup/mini
fetch() {
    local tmp="$RUNNER_TEMP/$1"
    curl -fsSL --proto '=https' --proto-redir '=https' --retry 3 --max-time 240 "$base/$2" -o "$tmp"
    test "$(stat -c %s "$tmp")" = "$3"
    echo "$4  $tmp" | sha256sum -c -
    adb push "$tmp" "/data/local/tmp/$1"
    adb shell "cat /data/local/tmp/$1 | run-as $pkg sh -c 'cat > no_backup/mini/$1'"
    adb shell run-as "$pkg" sha256sum "no_backup/mini/$1" | grep -F "$4"
}
fetch tokenizer.json tokenizer.json 9081518 2c3387be76557bd40970cec13153b3bbf80407865484b209e655e5e4729076b8
fetch model.onnx onnx/model_qint8_arm64.onnx 118412398 783fea82d71a58179b830a4dbd2d58447e640609e98eedf9ffa12622d375a672
for suite in MiniTokenizerTest MiniRankerTest; do
    timeout 180 adb shell am instrument -w -e class "ai.tahadeab.aravision.$suite" "$pkg.test/androidx.test.runner.AndroidJUnitRunner" | tee "runtime-evidence/$suite.txt"
    grep -q 'OK (1 test)' "runtime-evidence/$suite.txt"
done
adb logcat -d -v raw -s AraMini:I | tee runtime-evidence/mini-timings.txt
