"""Check decompressed APK members without logging matched material."""
import re

SECRET = re.compile(
    rb"(?:gh[pousr]_|github_pat_)[A-Za-z0-9_]{30,}"
    rb"|-----BEGIN (?:RSA |EC |OPENSSH |ENCRYPTED )?PRIVATE KEY-----"
    rb"|AKIA[A-Z0-9]{16}|AIza[A-Za-z0-9_-]{35}"
)
DEBUG = (b"AraShowcase", b"AraVisionCV", b"analysis_ns=", b"AraThumb")


def check_entries(apk, release):
    for entry in apk.infolist():
        if entry.filename.lower().endswith((".jks", ".keystore", ".p12", ".pfx")):
            raise ValueError("Signing material in APK")
        data = apk.read(entry)
        if SECRET.search(data) or (b"\0" in data and SECRET.search(data.replace(b"\0", b""))):
            raise ValueError("Potential embedded credential in APK")
        if release and any(marker in data for marker in DEBUG):
            raise ValueError("Debug marker in release APK")
