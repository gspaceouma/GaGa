"""Invalid public artifacts must fail before Firebase credentials are used."""
import hashlib
import importlib
import io
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
# These tests stop before OAuth; do not require its optional crypto dependency.
with mock.patch.dict(sys.modules, {"google_release_identity": mock.Mock()}):
    deployment = importlib.import_module("deploy_verified_release")


class DeploymentGateTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        (self.root / "hosting/public/app-updates").mkdir(parents=True)
        (self.root / "android-native/ci").mkdir(parents=True)
        self.payload = b"downloaded artifact fixture"
        self.pin = "d" * 64
        self.manifest = {
            "packageName": "gagachat.app", "latestVersionName": "2.8.20", "latestVersionCode": 75,
            "channels": {"apk": {
                "versionCode": 75,
                "url": "https://github.com/omarouma/GaGa/releases/download/android-2.8.20/GaGa-2.8.20-release.apk",
                "sha256": hashlib.sha256(self.payload).hexdigest(), "sizeBytes": len(self.payload),
            }},
        }
        (self.root / "firebase.json").write_text(json.dumps({"hosting": {"site": "oumaga-chat-app", "public": "hosting/public"}}))
        (self.root / "android-native/ci/direct-apk-signing-public.json").write_text(json.dumps({"sha256": self.pin}))

    def run_rejected(self, outputs=()):
        (self.root / "hosting/public/app-updates/android.json").write_text(json.dumps(self.manifest))
        with mock.patch.object(deployment, "ROOT", self.root), \
                mock.patch.object(deployment.urllib.request, "urlopen", return_value=io.BytesIO(self.payload)), \
                mock.patch.object(deployment.shutil, "which", side_effect=lambda name: name), \
                mock.patch.object(deployment.subprocess, "check_output", side_effect=outputs), \
                mock.patch.object(deployment, "google_token") as credential:
            with self.assertRaises(AssertionError):
                deployment.deploy(publish=True)
            credential.assert_not_called()

    def test_tampered_download_cannot_reach_authenticated_deployment(self):
        self.manifest["channels"]["apk"]["sha256"] = "a" * 64
        self.run_rejected()

    def test_correct_hash_with_wrong_signing_key_cannot_publish(self):
        self.run_rejected(["Signer #1 certificate SHA-256 digest: " + "a" * 64])

    def test_correct_signer_with_wrong_package_cannot_publish(self):
        self.run_rejected([
            "Signer #1 certificate SHA-256 digest: " + self.pin,
            "package: name='other.app' versionCode='75' versionName='2.8.20'",
        ])


if __name__ == "__main__":
    unittest.main()
