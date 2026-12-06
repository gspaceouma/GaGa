import base64
import json
import tempfile
import unittest
from pathlib import Path

from verify_release_privacy import credential_findings, public_assets


class ReleasePrivacyTests(unittest.TestCase):
    def test_service_credentials_are_rejected_without_returning_secret_values(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / 'config.json'
            path.write_text(json.dumps({'type': 'service_account', 'private_key': 'test-secret'}))
            findings = credential_findings(path)
            self.assertIn('service-account credential', findings)
            self.assertNotIn('test-secret', str(findings))

    def test_firebase_client_configuration_is_not_a_private_credential(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / 'google-services.json'
            path.write_text(json.dumps({'project_info': {'project_id': 'example'}, 'client': []}))
            self.assertEqual([], credential_findings(path))

    def test_privileged_jwt_is_rejected_but_anon_jwt_is_allowed(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / 'config.txt'
            for role, expected in [('anon', []), ('service_role', ['privileged server token'])]:
                payload = base64.urlsafe_b64encode(json.dumps({'role': role}).encode()).rstrip(b'=')
                path.write_bytes(b'eyJhbGciOiJIUzI1NiJ9.' + payload + b'.testsignature')
                self.assertEqual(expected, credential_findings(path))

    def test_public_release_excludes_sources_mappings_and_keystores(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            for name in ['GaGa-2.8.20-release.apk', 'SHA256SUMS.txt', 'complete-source.zip', 'mapping.txt', 'release.jks']:
                (root / name).write_bytes(b'test')
            self.assertEqual({'complete-source.zip', 'mapping.txt', 'release.jks'}, set(public_assets(root, '2.8.20')))

    def test_symlink_cannot_masquerade_as_public_apk(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / 'GaGa-2.8.20-release.apk').symlink_to('/tmp/private-key')
            self.assertEqual(['GaGa-2.8.20-release.apk'], public_assets(root, '2.8.20'))


if __name__ == '__main__':
    unittest.main()
