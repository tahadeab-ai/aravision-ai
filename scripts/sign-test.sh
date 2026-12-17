set -euo pipefail
export PATH="$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -1):$PATH"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
export PASS=$(openssl rand -hex 20)
keytool -genkeypair -alias ci -keystore "$tmp/test.p12" -storepass:env PASS -dname CN=Disposable -keyalg RSA -validity 2
for i in 1 2; do
  if [[ "$i" == 2 ]]; then ./gradlew :app:assembleRelease -PciNext=true; fi
  apksigner sign --ks "$tmp/test.p12" --ks-pass env:PASS --out "$tmp/$i.apk" app/build/outputs/apk/release/app-release-unsigned.apk
  apksigner verify --print-certs "$tmp/$i.apk" | grep '^Signer #1 certificate SHA-256 digest:' > "$tmp/$i.cert"
done
cmp "$tmp/1.cert" "$tmp/2.cert"

./gradlew :app:assembleDebug -Pplay=true
aapt dump permissions app/build/outputs/apk/debug/app-debug.apk > "$tmp/play.txt"
if grep -q REQUEST_INSTALL_PACKAGES "$tmp/play.txt"; then exit 1; fi
