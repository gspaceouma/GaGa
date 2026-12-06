"""Download redirects must point at the version being shipped."""
from __future__ import annotations

import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import check_download_targets as check  # noqa: E402


class DownloadTargetTests(unittest.TestCase):
    def test_extracts_only_download_redirects(self) -> None:
        config = {
            "hosting": {
                "redirects": [
                    {"source": "/downloads/gaga-latest.apk", "destination": "https://x/2.8.24/a.apk"},
                    {"source": "/chat/**", "destination": "/open.html"},
                    {"source": "/downloads/local", "destination": "/downloads/x"},
                ]
            }
        }
        found = check.download_redirects(config)
        self.assertEqual(len(found), 1)
        self.assertEqual(check.target_version(found[0]["destination"]), "2.8.24")

    def test_supports_multi_site_hosting_array(self) -> None:
        config = {
            "hosting": [
                {"redirects": [{"source": "/downloads/a", "destination": "https://x/2.8.20/a"}]},
                {"redirects": [{"source": "/downloads/b", "destination": "https://x/2.8.24/b"}]},
            ]
        }
        self.assertEqual(len(check.download_redirects(config)), 2)

    def test_offline_strict_fails_on_stale_version(self) -> None:
        config = {
            "hosting": {
                "redirects": [
                    {
                        "source": "/downloads/gaga-latest.apk",
                        "destination": "https://example.invalid/2.8.20/GaGa-2.8.20-release.apk",
                    }
                ]
            }
        }
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "firebase.json"
            path.write_text(json.dumps(config), encoding="utf-8")
            code = check.main(
                ["--config", str(path), "--expect-version", "2.8.24", "--offline", "--strict"]
            )
        self.assertEqual(code, 1)

    def test_offline_matching_version_passes(self) -> None:
        config = {
            "hosting": {
                "redirects": [
                    {
                        "source": "/downloads/gaga-latest.apk",
                        "destination": "https://example.invalid/2.8.24/GaGa-2.8.24-release.apk",
                    }
                ]
            }
        }
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "firebase.json"
            path.write_text(json.dumps(config), encoding="utf-8")
            code = check.main(
                ["--config", str(path), "--expect-version", "2.8.24", "--offline", "--strict"]
            )
        self.assertEqual(code, 0)


if __name__ == "__main__":
    unittest.main()
