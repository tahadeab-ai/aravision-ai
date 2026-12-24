"""Verify the actual packaged identities, without accessing signing material."""
from pathlib import Path
import hashlib
import os
import re
import subprocess
import sys

tools = Path(os.environ["ANDROID_HOME"]) / "build-tools/35.0.0"
production = "ai.tahadeab.aravision"


def inspect(file, expected, code, version, signed=True):
    path = Path(file)
    def run(tool, *args):
        return subprocess.check_output([tools / tool, *args], text=True)
    badging = run("aapt", "dump", "badging", path)
    package = re.search(r"package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", badging)
    assert package and package.groups() == (expected, str(code), version), badging.splitlines()[0]
    manifest = run("aapt", "dump", "xmltree", path, "AndroidManifest.xml")
    authorities = set(re.findall(r'android:authorities[^=]*="([^"]+)"', manifest))
    assert "android:sharedUserId" not in manifest
    if expected == production and code > 3:
        assert not re.search(r"android:debuggable.*0xffffffff", manifest)
    assert not re.search(r"android:versionCodeMajor[^=]*=", manifest)
    assert expected + ".files" in authorities, authorities
    assert all(name.startswith(expected + ".") for name in authorities), authorities
    assert ("android.permission.REQUEST_INSTALL_PACKAGES" in manifest) == (code >= 5)
    if signed:
        output = run("apksigner", "verify", "--print-certs", path)
        cert, = re.findall(r"Signer #\d+ certificate SHA-256 digest: ([a-f0-9]{64})",output)
    else:
        result = subprocess.run([tools / "apksigner", "verify", path],
                                capture_output=True, text=True)
        if not result.returncode or "Missing META-INF/MANIFEST.MF" not in result.stderr:
            sys.exit("Expected an unsigned release APK: " + result.stderr)
        cert = "unsigned"
    sha = hashlib.sha256(path.read_bytes()).hexdigest()
    print(expected, code, version, path.stat().st_size, sha, cert, sorted(authorities))
    return cert, sha


if __name__ == "__main__":
    if not __debug__:
        sys.exit("Identity checks require Python assertions")
    old, digest = inspect(sys.argv[1], production, 3, "0.2.1")
    assert digest == "b94aa8664174c56fa762607e6098a723103bce5d2910c903a0886a8a780ac22a"
    assert old == "0197ae213045ceb6ff9d2b271eb4bec532b61ce54aa300304c6cc0960d9171c9"
    code, version = 10, "0.5.0"
    # Protected signing also requires code > LAST_RELEASE_CODE.
    assert code > 9, "Release code must exceed all previous candidate codes"
    preview, _ = inspect(sys.argv[2], production + ".preview23", code, version)
    inspect(sys.argv[3], production, code, version, signed=False)
    print("Preview is isolated. RC1 signer matches preview:", old == preview)
    if len(sys.argv) == 5:
        candidate, _ = inspect(sys.argv[4], production, code, version)
        if candidate != old:
            sys.exit("RC1 signing mismatch. Stop upgrade and retain installed app and data.")
        print("RC1 package, version ordering and signer verified. Device upgrade still required.")
    elif len(sys.argv) == 4:
        print("RC1 production upgrade NOT VERIFIED: signed candidate unavailable.")
    else:
        sys.exit("Expected RC1, preview, unsigned release and optional signed release")
    print("Debug size delta vs RC1:", Path(sys.argv[2]).stat().st_size - 23469095)
