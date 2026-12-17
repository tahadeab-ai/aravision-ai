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
