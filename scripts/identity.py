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
    assert expected + ".files" in authorities, authorities
    assert all(name.startswith(expected + ".") for name in authorities), authorities
    assert ("android.permission.REQUEST_INSTALL_PACKAGES" in manifest) == (code >= 5)
    if signed:
        output = run("apksigner", "verify", "--print-certs", path)
        cert, = re.findall(r"Signer #\d+ certificate SHA-256 digest: ([a-f0-9]{64})",output)
    else:
        cert = "unsigned"
    sha = hashlib.sha256(path.read_bytes()).hexdigest()
    print(expected, code, version, path.stat().st_size, sha, cert, sorted(authorities))
    return cert, sha


if __name__ == "__main__":
    old, digest = inspect(sys.argv[1], production, 3, "0.2.1")
    assert digest == "b94aa8664174c56fa762607e6098a723103bce5d2910c903a0886a8a780ac22a"
    new, sha = inspect(sys.argv[2], production + ".preview23", 5, "0.2.3")
    inspect(sys.argv[3], production, 5, "0.2.3", signed=False)
    print("RC1 certificate matches:", old == new)
    print("Upgrade path disabled. Separate test installation only.")
    print("Debug size delta vs RC1:", Path(sys.argv[2]).stat().st_size - 23469095)
