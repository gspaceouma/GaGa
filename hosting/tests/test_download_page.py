"""The download page must advertise the checksum and size of the APK it serves.

The page prints a SHA-256 so a user can verify the file they just downloaded.
Nothing used to rewrite that value, so from 2.9.1 through 2.9.5 the download
page still showed the 2.9.0 checksum. A user who checked it would have
concluded the official APK had been tampered with.
"""
import json
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
PUBLIC = ROOT / "hosting" / "public"


class DownloadPageConsistencyTest(unittest.TestCase):
    def setUp(self):
        self.manifest = json.loads(
            (PUBLIC / "app-updates/android.json").read_text()
        )
        self.page = (PUBLIC / "download.html").read_text()

    def test_displayed_checksum_matches_the_manifest(self):
        match = re.search(r"<b>SHA-256</b><br />\s*\n?\s*([0-9a-fA-F]{64})", self.page)
        self.assertIsNotNone(match, "download.html no longer prints an APK checksum")
        self.assertEqual(
            match.group(1).lower(),
            self.manifest["channels"]["apk"]["sha256"],
            "download.html advertises a checksum that is not the published APK",
        )

    def test_displayed_size_matches_the_manifest(self):
        match = re.search(r"<span><b>([0-9.]+) MB</b></span>", self.page)
        self.assertIsNotNone(match, "download.html no longer prints the APK size")
        expected = self.manifest["channels"]["apk"]["sizeBytes"] / 1000000
        self.assertAlmostEqual(float(match.group(1)), expected, delta=0.05)

    def test_displayed_version_matches_the_manifest(self):
        version = self.manifest["latestVersionName"]
        code = self.manifest["latestVersionCode"]
        self.assertIn(f"Version {version} (build {code})", self.page)
        self.assertIn(f'"softwareVersion":"{version}"', self.page)

    def test_file_sharing_limit_is_not_the_apk_size(self):
        """The 50 MB upload limit is a product constant, not the download size."""
        home = (PUBLIC / "index.html").read_text()
        self.assertIn("50 MB", home)
        size_label = f"{self.manifest['channels']['apk']['sizeBytes'] / 1000000:.1f} MB"
        self.assertNotIn(
            f"files up to {size_label}",
            home,
            "the file-sharing limit was overwritten with the APK size",
        )


if __name__ == "__main__":
    unittest.main()
