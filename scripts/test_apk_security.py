import io
import unittest
from zipfile import ZipFile, ZIP_DEFLATED
from apk_security import check_entries


class PackageTest(unittest.TestCase):
    def scan(self, data, release=True, name="classes2.dex"):
        with ZipFile(io.BytesIO(), "w", ZIP_DEFLATED) as apk:
            apk.writestr(name, data)
            check_entries(apk, release)

    def test_credentials(self):
        for prefix in ("ghp_", "github_pat_"):
            for encoding in ("ascii", "utf-16le"):
                with self.assertRaisesRegex(ValueError, "^Potential embedded credential in APK$"):
                    self.scan((prefix + "x"*40).encode(encoding), False)
        with self.assertRaises(ValueError):
            self.scan(b"", name="assets/key.JKS")
        self.scan(b"-----BEGIN PUBLIC KEY-----")

    def test_release(self):
        for marker in (b"AraShowcase", b"AraVisionCV", b"AraThumb", b"analysis_ns="):
            self.scan(marker, False)
            with self.assertRaises(ValueError):
                self.scan(marker)


if __name__ == "__main__":
    unittest.main()
