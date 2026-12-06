"""Unit tests for safe GaGa production artifact labeling."""
import importlib.util
import tempfile
import unittest
from unittest.mock import patch
from pathlib import Path

MODULE_PATH = Path(__file__).with_name("verify_production_release.py")
spec = importlib.util.spec_from_file_location("gaga_release_gate", MODULE_PATH)
gate = importlib.util.module_from_spec(spec)
spec.loader.exec_module(gate)


class ProductionReleaseGateTests(unittest.TestCase):
    VERSION = "2.7.4"

    def make_artifacts(self, directory: Path) -> None:
        for filename in (
            f"GaGa-{self.VERSION}-release-unsigned.apk",
            f"GaGa-{self.VERSION}-release-unsigned.aab",
        ):
            (directory / filename).write_bytes(b"unsigned-test-artifact")

    def test_development_ci_labels_unsigned_without_promising_play_release(self):
        with tempfile.TemporaryDirectory() as tmp:
            location = Path(tmp)
            self.make_artifacts(location)
            self.assertTrue(gate.check(location, False, self.VERSION, "refs/pull/68/merge"))
            report = (location / "PRODUCTION-READINESS.txt").read_text()
            self.assertIn("NOT PRESENT", report)
            self.assertIn("NOT Play-ready", report)

    def test_unsigned_production_release_must_fail(self):
        with tempfile.TemporaryDirectory() as tmp:
            location = Path(tmp)
            self.make_artifacts(location)
            self.assertFalse(gate.check(location, True, self.VERSION, "refs/tags/android-2.7.4"))
            self.assertIn("PRODUCTION RELEASE BLOCKED",
                          (location / "PRODUCTION-READINESS.txt").read_text())

    def test_signed_and_verified_outputs_allow_gate(self):
        with tempfile.TemporaryDirectory() as tmp:
            location = Path(tmp)
            self.make_artifacts(location)
            for filename in (
                f"GaGa-{self.VERSION}-release.apk",
                f"GaGa-{self.VERSION}-release.aab",
                "signature-verification.txt",
                "UPDATE-COMPATIBILITY.txt",
            ):
                (location / filename).write_bytes(b"verified-in-upstream-signing-step")
            with patch.object(gate, "verify_signed_artifacts", return_value=True) as verify:
                self.assertTrue(gate.check(location, True, self.VERSION, "refs/tags/android-2.7.4"))
                verify.assert_called_once()

    def test_present_but_invalid_signatures_block_production(self):
        with tempfile.TemporaryDirectory() as tmp:
            location = Path(tmp)
            self.make_artifacts(location)
            for filename in (f"GaGa-{self.VERSION}-release.apk", f"GaGa-{self.VERSION}-release.aab",
                             "signature-verification.txt", "UPDATE-COMPATIBILITY.txt"):
                (location / filename).write_bytes(b"not a signed artifact")
            with patch.object(gate, "verify_signed_artifacts", return_value=False):
                self.assertFalse(gate.check(location, True, self.VERSION, "refs/tags/android-2.7.4"))

    def test_signature_verifier_rejects_invalid_apk_bytes(self):
        import subprocess
        with patch.object(gate.shutil, "which", return_value="apksigner"), patch.object(
            gate.subprocess, "check_output", side_effect=subprocess.CalledProcessError(1, "apksigner")
        ):
            self.assertFalse(gate.verify_signed_artifacts(Path("bad.apk"), Path("bad.aab"), self.VERSION))

    def test_verifier_checks_both_certificates_and_apk_identity(self):
        import json
        # Use a synthetic certificate fixture. The production pin is deliberately
        # fail-closed until the direct APK and Play upload keys are reconciled.
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "ci").mkdir()
            pin = {"package": "gagachat.app", "sha256": "a" * 64}
            (root / "ci/release-signing-public.json").write_text(json.dumps(pin))
            cert = pin["sha256"]
            valid = [f"Signer #1 certificate SHA-256 digest: {cert}", "jar verified.",
                     f"SHA256: {cert}", f"package: name='{pin['package']}' versionCode='73' versionName='{self.VERSION}'"]
            def verify(outputs):
                with patch.object(gate, "ROOT", root), patch.object(
                    gate.shutil, "which", side_effect=lambda name: name
                ), patch.object(gate.subprocess, "check_output", side_effect=outputs):
                    return gate.verify_signed_artifacts(Path("candidate.apk"), Path("candidate.aab"), self.VERSION)
            self.assertTrue(verify(valid))
            self.assertFalse(verify(["Signer #1 certificate SHA-256 digest: " + "0" * 64]))
            self.assertFalse(verify(valid[:2] + ["SHA256: " + "0" * 64]))
            self.assertFalse(verify(valid[:3] + ["package: name='wrong.app' versionCode='73' versionName='2.7.4'"]))
            self.assertFalse(verify(valid[:3] + [f"package: name='{pin['package']}' versionCode='73' versionName='0.0.1'"]))

    def test_verifier_accepts_build_tools_35_report_shape(self):
        """Regression: build-tools 35 renamed the signer line.

        apksigner used to print `Signer #1 certificate SHA-256 digest: ...`.
        Build-tools 35 prints `V3.0 Signer: certificate SHA-256 digest: ...`.
        The gate only matched the old shape, so a correctly signed 2.9.6 APK was
        reported as "NOT PRESENT" and the production release was blocked.
        """
        import json
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "ci").mkdir()
            pin = {"package": "gagachat.app", "sha256": "b" * 64}
            (root / "ci/release-signing-public.json").write_text(json.dumps(pin))
            cert = pin["sha256"]
            outputs = [
                "Verifies\nVerified using v3 scheme (APK Signature Scheme v3): true\n"
                "Number of signers: 1\n"
                f"V3.0 Signer: certificate SHA-256 digest: {cert}\n"
                f"V3.0 Signer: public key SHA-256 digest: {'c' * 64}\n",
                "jar verified.",
                f"SHA256: {cert}",
                f"package: name='{pin['package']}' versionCode='89' versionName='{self.VERSION}'",
            ]
            with patch.object(gate, "ROOT", root), patch.object(
                gate.shutil, "which", side_effect=lambda name: name
            ), patch.object(gate.subprocess, "check_output", side_effect=outputs):
                self.assertTrue(
                    gate.verify_signed_artifacts(
                        Path("candidate.apk"), Path("candidate.aab"), self.VERSION
                    )
                )

    def test_verifier_rejects_two_signers_in_the_new_report_shape(self):
        """A multi-signer APK must still fail closed, not just pick the first."""
        import json
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "ci").mkdir()
            pin = {"package": "gagachat.app", "sha256": "b" * 64}
            (root / "ci/release-signing-public.json").write_text(json.dumps(pin))
            cert = pin["sha256"]
            outputs = [
                f"V3.0 Signer: certificate SHA-256 digest: {cert}\n"
                f"V3.0 Signer: certificate SHA-256 digest: {'d' * 64}\n",
                "jar verified.",
                f"SHA256: {cert}",
                f"package: name='{pin['package']}' versionCode='89' versionName='{self.VERSION}'",
            ]
            with patch.object(gate, "ROOT", root), patch.object(
                gate.shutil, "which", side_effect=lambda name: name
            ), patch.object(gate.subprocess, "check_output", side_effect=outputs):
                self.assertFalse(
                    gate.verify_signed_artifacts(
                        Path("candidate.apk"), Path("candidate.aab"), self.VERSION
                    )
                )

    def test_tag_must_match_app_version(self):
        with tempfile.TemporaryDirectory() as tmp:
            location = Path(tmp)
            self.make_artifacts(location)
            with self.assertRaises(AssertionError):
                gate.check(location, True, self.VERSION, "refs/tags/android-2.7.3")

    def test_build_numbered_tag_is_accepted_for_the_same_version(self):
        """GitHub tags are immutable, so re-cuts use android-<version>-build<n>."""
        with tempfile.TemporaryDirectory() as tmp:
            location = Path(tmp)
            self.make_artifacts(location)
            for filename in (
                f"GaGa-{self.VERSION}-release.apk",
                f"GaGa-{self.VERSION}-release.aab",
                "signature-verification.txt",
                "UPDATE-COMPATIBILITY.txt",
            ):
                (location / filename).write_bytes(b"verified-in-upstream-signing-step")
            with patch.object(gate, "verify_signed_artifacts", return_value=True):
                self.assertTrue(
                    gate.check(location, True, self.VERSION,
                               f"refs/tags/android-{self.VERSION}-build87")
                )

    def test_tag_validation_rejects_near_miss_shapes(self):
        version = "2.9.4"
        accepted = [
            "refs/tags/android-2.9.4",
            "refs/tags/android-2.9.4-build87",
            "refs/tags/android-2.9.4-build0",
        ]
        rejected = [
            "refs/tags/android-2.9.40",
            "refs/tags/android-2.9.4-rc1",
            "refs/tags/android-2.9.4-build",
            "refs/tags/android-2.9.4-build87-extra",
            "refs/tags/android-2.9.4build87",
            "refs/tags/bundle-2.9.4-build87",
            "refs/heads/android-2.9.4-build87",
            "refs/tags/android-2.9.3-build86",
        ]
        for ref in accepted:
            self.assertTrue(gate.tag_matches_version(ref, version), ref)
        for ref in rejected:
            self.assertFalse(gate.tag_matches_version(ref, version), ref)

    def test_build_numbered_tag_still_blocks_unsigned_production_release(self):
        """Accepting the tag shape must not weaken the signing requirement."""
        with tempfile.TemporaryDirectory() as tmp:
            location = Path(tmp)
            self.make_artifacts(location)
            self.assertFalse(
                gate.check(location, True, self.VERSION,
                           f"refs/tags/android-{self.VERSION}-build87")
            )
            self.assertIn("PRODUCTION RELEASE BLOCKED",
                          (location / "PRODUCTION-READINESS.txt").read_text())


if __name__ == "__main__":
    unittest.main()
