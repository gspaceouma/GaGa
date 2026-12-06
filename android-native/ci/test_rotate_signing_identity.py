"""Rotation must be all-or-nothing and must leave every guard green.

A half-applied rotation is worse than no rotation: the signing workflow would
reject the build, or worse, the Play Integrity verifier would deny every
genuine install while the tree still looked committed. These tests drive the
real script against a copy of the repository and then run the real guards.
"""
from __future__ import annotations

import json
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
CI = REPO / "android-native/ci"
HAVE_OPENSSL = shutil.which("openssl") is not None


def _certificate(directory: Path, name: str, *, ca: bool) -> Path:
    key = directory / f"{name}.key"
    pem = directory / f"{name}.pem"
    der = directory / f"{name}.der"
    constraints = "critical,CA:TRUE" if ca else "critical,CA:FALSE"
    subprocess.run(
        [
            "openssl", "req", "-x509", "-newkey", "rsa:4096", "-nodes",
            "-keyout", str(key), "-out", str(pem), "-days", "3650",
            "-addext", f"basicConstraints={constraints}",
            "-subj", "/C=SD/L=Khartoum/O=GaGa/OU=Mobile/CN=GaGa Chat",
        ],
        check=True,
        capture_output=True,
    )
    subprocess.run(
        ["openssl", "x509", "-in", str(pem), "-outform", "DER", "-out", str(der)],
        check=True,
        capture_output=True,
    )
    return der


@unittest.skipUnless(HAVE_OPENSSL, "openssl is required to build test certificates")
class RotationTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls._tmp = tempfile.TemporaryDirectory()
        root = Path(cls._tmp.name)
        cls.leaf = _certificate(root, "leaf", ca=False)
        cls.ca = _certificate(root, "ca", ca=True)

    @classmethod
    def tearDownClass(cls) -> None:
        cls._tmp.cleanup()

    def setUp(self) -> None:
        self._work = tempfile.TemporaryDirectory()
        self.repo = Path(self._work.name) / "repo"
        shutil.copytree(
            REPO,
            self.repo,
            ignore=shutil.ignore_patterns(".git", "__pycache__", "build", ".gradle"),
        )
        # verify_release_privacy.py scans `git ls-files`, so the copy needs a
        # repository. Stage only the paths the guards read: indexing the whole
        # tree would dominate the test's runtime for no extra coverage.
        subprocess.run(["git", "init", "-q"], cwd=self.repo, check=True)
        subprocess.run(
            ["git", "add", "-A", "android-native/ci", "hosting/public",
             "supabase/functions/play-integrity", "docs"],
            cwd=self.repo,
            check=True,
        )

    def tearDown(self) -> None:
        self._work.cleanup()

    def _run(self, *args: str) -> subprocess.CompletedProcess:
        return subprocess.run(
            ["python3", str(self.repo / "android-native/ci/rotate_signing_identity.py"), *args],
            capture_output=True,
            text=True,
            cwd=self.repo,
        )

    def test_ca_certificate_is_refused_before_any_write(self) -> None:
        before = (self.repo / "android-native/ci/release-signing-public.json").read_text()
        result = self._run("--certificate", str(self.ca))
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("certificate is a CA", result.stderr + result.stdout)
        after = (self.repo / "android-native/ci/release-signing-public.json").read_text()
        self.assertEqual(before, after, "a refused rotation must not modify the pin")

    def test_rotating_to_the_current_identity_is_refused(self) -> None:
        current = self.repo / "android-native/ci/certificates/release-upload.der"
        result = self._run("--certificate", str(current))
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("already the pinned identity", result.stderr + result.stdout)

    def test_rotation_leaves_every_guard_green(self) -> None:
        result = self._run("--certificate", str(self.leaf), "--reason", "Test rotation.")
        self.assertEqual(result.returncode, 0, result.stderr)

        for guard in ("check_certificate_pins.py", "verify_assetlinks.py", "verify_release_privacy.py"):
            completed = subprocess.run(
                ["python3", str(self.repo / "android-native/ci" / guard)],
                capture_output=True,
                text=True,
                cwd=self.repo,
            )
            self.assertEqual(completed.returncode, 0, f"{guard} failed:\n{completed.stdout}{completed.stderr}")

    def test_rotation_demotes_the_outgoing_key_instead_of_deleting_it(self) -> None:
        previous = json.loads(
            (self.repo / "android-native/ci/release-signing-public.json").read_text()
        )["sha256"]
        self.assertEqual(self._run("--certificate", str(self.leaf)).returncode, 0)

        trust = json.loads((self.repo / "android-native/ci/assetlinks-trust.json").read_text())
        statuses = [
            entry["status"]
            for entry in trust["fingerprints"]
            if entry["sha256"].replace(":", "").lower() == previous
        ]
        self.assertEqual(statuses, ["superseded"], "the old key must stay served for existing installs")

        identities = json.loads((self.repo / "android-native/ci/signing-identities.json").read_text())
        self.assertIn(f"production_superseded_{previous[:8]}", identities["channels"])

    def test_rotation_is_recorded_in_the_play_integrity_verifier(self) -> None:
        self.assertEqual(self._run("--certificate", str(self.leaf)).returncode, 0)
        new = json.loads(
            (self.repo / "android-native/ci/release-signing-public.json").read_text()
        )["sha256"]
        source = (self.repo / "supabase/functions/play-integrity/integrity.mjs").read_text()
        self.assertIn(new, source, "the verifier would deny every genuine install")


if __name__ == "__main__":
    unittest.main()
