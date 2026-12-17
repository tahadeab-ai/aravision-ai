set -euo pipefail
pkg=ai.tahadeab.aravision.emulator
apk=app/build/outputs/apk/debug/app-debug.apk
tests=app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
phase() {
  adb shell am instrument -w -e class ai.tahadeab.aravision.UpgradeTest -e phase "$1" "$pkg.test/androidx.test.runner.AndroidJUnitRunner" | tee "runtime-evidence/$1.txt"
  grep -q 'OK (1 test)' "runtime-evidence/$1.txt"
}
adb install -r "$apk"
adb install -r "$tests"
adb shell pm clear "$pkg"
phase seed
adb exec-out run-as "$pkg" cat files/bridge.avb > "$RUNNER_TEMP/bridge.avb"
adb uninstall "$pkg"
adb install "$apk"
adb shell run-as "$pkg" mkdir -p files
adb shell -T "run-as $pkg sh -c 'cat > files/bridge.avb'" < "$RUNNER_TEMP/bridge.avb"
phase restore
adb shell am force-stop "$pkg"
cp "$apk" "$RUNNER_TEMP/prior.apk"
./gradlew -PemulatorTest=true -PciNext=true :app:assembleDebug
adb install -r "$apk"
phase upgrade
if adb install -r "$RUNNER_TEMP/prior.apk"; then exit 1; fi

export PATH="$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -1):$PATH"
export PASS=$(openssl rand -hex 20)
keytool -genkeypair -alias wrong -keystore "$RUNNER_TEMP/wrong.p12" -storepass:env PASS -dname CN=Disposable -keyalg RSA -validity 2
apksigner sign --ks "$RUNNER_TEMP/wrong.p12" --ks-pass env:PASS --out "$RUNNER_TEMP/wrong.apk" "$apk"
if adb install -r "$RUNNER_TEMP/wrong.apk" > "$RUNNER_TEMP/rejected" 2>&1; then exit 1; fi
grep -q 'INSTALL_FAILED_UPDATE_INCOMPATIBLE' "$RUNNER_TEMP/rejected"
head -c 1024 "$apk" > "$RUNNER_TEMP/corrupt.apk"
if adb install -r "$RUNNER_TEMP/corrupt.apk"; then exit 1; fi
phase upgrade
