import io
from xml.etree import ElementTree as XML
import unittest
from zipfile import ZipFile, ZIP_DEFLATED
from apk_security import check_entries


class PackageTest(unittest.TestCase):
    def scan(self, data, release=True, name="classes2.dex"):
        with ZipFile(io.BytesIO(), "w", ZIP_DEFLATED) as apk:
            apk.writestr(name, data)
            check_entries(apk, release)

    def test_manifests(self):
        key = "{http://schemas.android.com/apk/res/android}"
        for variant in ("main", "direct"):
            root = XML.parse(f"app/src/{variant}/AndroidManifest.xml")
            app = root.find("application")
            for flag in ("allowBackup", "usesCleartextTraffic"):
                self.assertEqual(app.get(key + flag), "false")
            self.assertEqual([c.get(key + "name") for c in app if c.get(key + "exported") == "true"],
                             [".MainActivity"])
            self.assertEqual(app.find("provider").get(key + "exported"), "false")
            permissions = {e.get(key + "name") for e in root.findall("uses-permission")}
            self.assertEqual("android.permission.REQUEST_INSTALL_PACKAGES" in permissions, variant == "direct")
        paths = XML.parse("app/src/main/res/xml/paths.xml").getroot()
        self.assertEqual([(e.tag, e.get("path")) for e in paths],
                         [("cache-path", "exports/"), ("files-path", "updates/")])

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
