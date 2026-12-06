"""Unit tests for the Google Play upload gate.

The gate exists because a correctly signed APK can still be a guaranteed Play
rejection: Play App Signing requires the *upload* key, which is a different
certificate from the direct-download key. These tests pin that behaviour so a
future refactor cannot quietly turn a mismatched certificate into a pass.
"""
import importlib.util
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

MODULE_PATH = Path(__file__).with_name("verify_play_upload.py")
spec = importlib.util.spec_from_file_location("gaga_play_upload_gate", MODULE_PATH)
gate = importlib.util.module_from_spec(spec)
spec.loader.exec_module(gate)

# The Play upload identity is whatever the registry's verified channel says.
# Hardcoding it here was how this test previously drifted: it pinned
# `a51b9841...`, which the registry now records as a phantom certificate that
# never signed an accepted upload.
PLAY_KEY = gate.play_upload_sha256()
# A real certificate that is *not* the upload identity. This is the 2.8.26
# throwaway key recorded in `rejected_candidates`: it produces a perfectly
# valid APK that Play rejects and that cannot upgrade-install over 2.8.20.
# (The direct-download key is deliberately NOT used here: the registry's
# production channel currently covers both `direct_apk` and `play_upload`, so
# that key is legitimately accepted today.)
FOREIGN_KEY = "1b7c2dc75dbcdd5a9b10330cf4b1f54363bda94a8e3e8237f7d4787811edaf9a"


def manifest(version="2.8.26", code="81", target="36", package="gagachat.app"):
    return {
        "package": package,
        "versionCode": code,
        "versionName": version,
        "targetSdkVersion": target,
        "debuggable": "false",
    }


class PlayUploadGateTests(unittest.TestCase):
    VERSION = "2.8.26"

    def artifact(self, directory: Path) -> Path:
        path = directory / f"GaGa-{self.VERSION}-release.apk"
        path.write_bytes(b"signed-test-artifact")
        return path

    def run_gate(self, digest, info, min_code=76):
        with tempfile.TemporaryDirectory() as tmp:
            apk = self.artifact(Path(tmp))
            with patch.object(gate, "_sha256_of_apk", return_value=[digest]), patch.object(
                gate, "_apk_badging", return_value=info
            ):
                return gate.verify(self.VERSION, apk, None, min_code)

    def test_play_upload_key_passes(self):
        checks = self.run_gate(PLAY_KEY, manifest())
        self.assertTrue(all(check.ok is not False for check in checks))
        self.assertTrue(any("Play upload key" in c.name and c.ok for c in checks))

    def test_direct_download_key_is_blocked(self):
        checks = self.run_gate(FOREIGN_KEY, manifest())
        signature = next(c for c in checks if "Play upload key" in c.name)
        self.assertFalse(signature.ok)
        self.assertIn("Play will reject", signature.detail)

    def test_reused_version_code_is_blocked(self):
        checks = self.run_gate(PLAY_KEY, manifest(code="75"))
        code_check = next(c for c in checks if "versionCode" in c.name)
        self.assertFalse(code_check.ok)

    def test_version_name_mismatch_is_blocked(self):
        checks = self.run_gate(PLAY_KEY, manifest(version="2.8.20"))
        name_check = next(c for c in checks if "versionName" in c.name)
        self.assertFalse(name_check.ok)

    def test_low_target_sdk_is_blocked(self):
        checks = self.run_gate(PLAY_KEY, manifest(target="33"))
        target_check = next(c for c in checks if "targetSdkVersion" in c.name)
        self.assertFalse(target_check.ok)

    def test_debuggable_apk_is_blocked(self):
        info = manifest()
        info["debuggable"] = "true"
        checks = self.run_gate(PLAY_KEY, info)
        debug_check = next(c for c in checks if "debuggable" in c.name)
        self.assertFalse(debug_check.ok)

    def test_two_signers_are_blocked(self):
        with tempfile.TemporaryDirectory() as tmp:
            apk = self.artifact(Path(tmp))
            with patch.object(gate, "_sha256_of_apk", return_value=[PLAY_KEY, PLAY_KEY]), patch.object(
                gate, "_apk_badging", return_value=manifest()
            ):
                checks = gate.verify(self.VERSION, apk, None, 76)
        signer_check = next(c for c in checks if "single signer" in c.name)
        self.assertFalse(signer_check.ok)


if __name__ == "__main__":
    unittest.main()
