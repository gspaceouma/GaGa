"""Rotate GaGa's server signing secrets using an authenticated Supabase CLI.

The service-account file stays local. No key or password is printed or committed.

The accepted project is read from `android-native/ci/backend-public.json` rather
than hard-coded, so rotating to a new Firebase project does not require editing
this script. The service-account identity must belong to that same project --
otherwise the app would register FCM tokens against one project while the
`send-fcm-push` function tried to deliver through another, and every push would
fail with a 404 UNREGISTERED.
"""
import argparse
import base64
import json
import os
import re
import shutil
import subprocess
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
BACKEND = ROOT / "android-native" / "ci" / "backend-public.json"

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--credentials', required=True, type=Path)
args = parser.parse_args()

expected_project = json.loads(BACKEND.read_text())["firebase"]["project_id"]
credentials = json.loads(args.credentials.read_text())
if credentials.get('type') != 'service_account':
    parser.error('Not a service-account JSON file')
if credentials.get('project_id') != expected_project:
    parser.error(
        f"Service account belongs to {credentials.get('project_id')!r}, but the app is "
        f"configured for {expected_project!r}. Push would be delivered to the wrong project."
    )
email = credentials.get('client_email', '')
key = credentials.get('private_key', '')
key = key.replace('\r\n', '\n')
email_pattern = (
    r'[A-Za-z0-9._-]+@' + re.escape(expected_project) + r'\.iam\.gserviceaccount\.com'
)
if not re.fullmatch(email_pattern, email) or not re.fullmatch(
    r'-----BEGIN PRIVATE KEY-----\n[A-Za-z0-9+/=\n]+\n-----END PRIVATE KEY-----\n?', key
):
    parser.error('Invalid Firebase service-account identity or private-key format')
base64.b64decode(''.join(key.splitlines()[1:-1]), validate=True)
if not shutil.which('supabase'):
    parser.error('Install and authenticate the Supabase CLI first')
help_result = subprocess.run(['supabase', 'secrets', 'set', '--help'], capture_output=True, text=True)
if help_result.returncode or '--env-file' not in help_result.stdout:
    parser.error('This Supabase CLI does not support the required secrets --env-file operation')

values = {}
for prefix in ('FCM', 'FIREBASE'):
    values[prefix + '_PROJECT_ID'] = expected_project
    values[prefix + '_CLIENT_EMAIL'] = email
    # Store escaped newlines; both deployed functions normalize them on read.
    values[prefix + '_PRIVATE_KEY'] = key.replace('\n', '\\n')

fd, name = tempfile.mkstemp(prefix='gaga-firebase-', suffix='.env')
try:
    os.chmod(name, 0o600)
    with os.fdopen(fd, 'w') as output:
        for setting, value in values.items():
            output.write(setting + '=' + value + '\n')
    result = subprocess.run(
        ['supabase', 'secrets', 'set', '--project-ref', 'fcjgbbmfqdkucfpqjxae', '--env-file', name],
        capture_output=True, text=True,
    )
    if result.returncode:
        raise SystemExit(
            'Secret update failed. Check Supabase CLI authentication and project access; '
            'no credentials were printed.'
        )
    print(f'Firebase and FCM signing secrets updated for {expected_project}. '
          'Re-run backend qualification before claiming push success.')
finally:
    Path(name).unlink(missing_ok=True)
