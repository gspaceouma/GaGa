"""The certificate pin guard must fail closed, not merely pass on a good tree."""
from __future__ import annotations

import json
import shutil
import tempfile
import unittest
from pathlib import Path

import check_certificate_pins

REPO = Path(__file__).resolve().parents[2]


class CertificatePinTests(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.root = Path(self._tmp.name)
        shutil.copytree(REPO / "android-native/ci/certificates", self.root / "android-native/ci/certificates")
        for name in ("release-signing-public.json", "assetlinks-trust.json"):
            shutil.copy(REPO / "android-native/ci" / name, self.root / "android-native/ci" / name)

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def _edit(self, relative: str, mutate) -> None:
        path = self.root / relative
        document = json.loads(path.read_text())
        mutate(document)
        path.write_text(json.dumps(document))

    def test_repository_certificates_match_their_pins(self) -> None:
        self.assertEqual(check_certificate_pins.validate(REPO), [])

    def test_release_pin_drift_is_rejected(self) -> None:
        def mutate(document: dict) -> None:
            document["sha256"] = "0" * 64

        self._edit("android-native/ci/release-signing-public.json", mutate)
        problems = check_certificate_pins.validate(self.root)
        self.assertTrue(any("release-signing-public.json" in p for p in problems), problems)

    def test_trust_status_drift_is_rejected(self) -> None:
        def mutate(document: dict) -> None:
            for entry in document["fingerprints"]:
                if entry["status"] == "production":
                    entry["status"] = "superseded"

        self._edit("android-native/ci/assetlinks-trust.json", mutate)
        problems = check_certificate_pins.validate(self.root)
        self.assertTrue(any("expected 'production'" in p for p in problems), problems)

    def test_unlisted_certificate_is_rejected(self) -> None:
        shutil.copy(
            self.root / "android-native/ci/certificates/release-upload.der",
            self.root / "android-native/ci/certificates/extra.der",
        )
        problems = check_certificate_pins.validate(self.root)
        self.assertTrue(any("not a known signing certificate" in p for p in problems), problems)

    def test_missing_certificate_is_rejected(self) -> None:
        (self.root / "android-native/ci/certificates/play-deployment.der").unlink()
        problems = check_certificate_pins.validate(self.root)
        self.assertTrue(any("play-deployment.der is missing" in p for p in problems), problems)

    def test_swapped_certificate_is_rejected(self) -> None:
        directory = self.root / "android-native/ci/certificates"
        shutil.copy(directory / "play-deployment.der", directory / "release-upload.der")
        problems = check_certificate_pins.validate(self.root)
        self.assertTrue(any("does not match release-signing-public.json" in p for p in problems), problems)


if __name__ == "__main__":
    unittest.main()
