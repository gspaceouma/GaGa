"""Public APK preparation must work while the development repository is private."""
import importlib
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
preparation = importlib.import_module('prepare_android_release')
from release_policy import validate_manifest


class PrivateRepositoryReleaseTest(unittest.TestCase):
    def test_prepares_public_apk_without_publishing_private_bundle(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            for folder in ['android-native/app', 'android-native/ci', 'hosting/public/app-updates', 'artifacts']:
                (root / folder).mkdir(parents=True)
            (root / 'android-native/app/build.gradle.kts').write_text('versionCode = 76\nversionName = "2.8.21"\n')
            pin = 'd' * 64
            (root / 'android-native/ci/direct-apk-signing-public.json').write_text(json.dumps({'sha256': pin}))
            (root / 'artifacts/GaGa-2.8.21-release.apk').write_bytes(b'signed apk fixture')
            play = {'versionCode': 0, 'url': 'https://play.google.com/store/apps/details?id=gagachat.app'}
            path = root / 'hosting/public/app-updates/android.json'
            path.write_text(json.dumps({'packageName': 'gagachat.app', 'latestVersionName': '2.8.20', 'latestVersionCode': 75, 'channels': {'play': play}, 'artifacts': {'aab': {'url': 'private'}}}))
            config = {'hosting': {'public': 'hosting/public', 'headers': [], 'redirects': [
                {'source': source, 'destination': 'old', 'type': 302}
                for source in ['/downloads/gaga-latest.apk', '/downloads/gaga-latest.aab', '/downloads/SHA256SUMS.txt']
            ]}}
            (root / 'firebase.json').write_text(json.dumps(config))
            for name in ['index.html', 'download.html']:
                (root / 'hosting/public' / name).write_text('Version 2.8.20 (build 75) 31.0 MB')
            with mock.patch.object(preparation, 'ROOT', root), mock.patch.object(preparation.subprocess, 'check_output', return_value='Signer #1 certificate SHA-256 digest: ' + pin):
                preparation.prepare(root / 'artifacts', Path('apksigner.jar'))
            manifest = json.loads(path.read_text())
            validate_manifest(manifest)
            self.assertEqual(manifest['channels']['play'], play)
            self.assertEqual(manifest['channels']['apk']['url'], 'https://fcjgbbmfqdkucfpqjxae.supabase.co/storage/v1/object/public/gaga-app-releases/2.8.21/GaGa-2.8.21-release.apk')
            self.assertNotIn('artifacts', manifest)
            # The client needs the signing certificate to detect a key rotation.
            # It must be written from the digest verified against the APK, never
            # carried over blindly from the previous manifest.
            self.assertEqual(manifest['channels']['apk']['signingCertSha256'], pin)
            redirects = {r['source']: r['destination'] for r in json.loads((root / 'firebase.json').read_text())['hosting']['redirects']}
            self.assertNotIn('/downloads/gaga-latest.aab', redirects)
            self.assertEqual(redirects['/downloads/SHA256SUMS.txt'], '/downloads/releases/2.8.21/SHA256SUMS.txt')
            self.assertFalse(list((root / 'hosting/public').rglob('*.apk')))

    def test_bundle_publication_is_rejected_before_reading_or_signing_files(self):
        with mock.patch.object(preparation.subprocess, 'check_output') as signer:
            with self.assertRaisesRegex(ValueError, 'private build metadata'):
                preparation.prepare(Path('missing'), Path('missing'), include_bundle=True)
            signer.assert_not_called()


if __name__ == '__main__':
    unittest.main()
