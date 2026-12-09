"""Reject private credentials and source archives without printing their contents."""
from __future__ import annotations

import argparse
import base64
import json
import re
import subprocess
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import check_certificate_pins  # noqa: E402  (same-directory CI guard)
import check_integrity_pins  # noqa: E402  (same-directory CI guard)
import check_settings_truth  # noqa: E402  (same-directory CI guard)
import check_wallet_flag_parity  # noqa: E402  (same-directory CI guard)

ROOT = Path(__file__).resolve().parents[2]
PRIVATE_KEY = re.compile(rb"-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----\s+[A-Za-z0-9+/=\r\n]{80,}-----END (?:RSA |EC |OPENSSH )?PRIVATE KEY-----")
GITHUB_TOKEN = re.compile(rb"\b(?:gh[pousr]_[A-Za-z0-9]{30,}|github_pat_[A-Za-z0-9_]{40,})\b")
JWT = re.compile(rb"eyJ[A-Za-z0-9_-]+\.([A-Za-z0-9_-]+)\.[A-Za-z0-9_-]+")


def credential_findings(path: Path) -> list[str]:
    findings = []
    if path.suffix.lower() in {'.jks', '.keystore', '.p12', '.pfx'} or path.name == '.env':
        findings.append('private credential filename')
    data = path.read_bytes()
    if PRIVATE_KEY.search(data):
        findings.append('private key')
    if GITHUB_TOKEN.search(data):
        findings.append('GitHub credential')
    try:
        value = json.loads(data)
    except (ValueError, UnicodeError):
        value = None
    if isinstance(value, dict) and value.get('type') == 'service_account' and value.get('private_key'):
        findings.append('service-account credential')
    for match in JWT.finditer(data):
        try:
            payload = match[1]
            claims = json.loads(base64.urlsafe_b64decode(payload + b'=' * (-len(payload) % 4)))
            if isinstance(claims, dict) and claims.get('role') == 'service_role':
                findings.append('privileged server token')
        except (ValueError, UnicodeError):
            pass
    return findings


def public_assets(directory: Path, version: str) -> list[str]:
    allowed = {f'GaGa-{version}-release.apk', f'GaGa-{version}-release.aab',
               'SHA256SUMS.txt', 'signature-verification.txt'}
    return [path.name for path in directory.iterdir()
            if path.is_symlink() or not path.is_file() or path.name not in allowed]


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument('--public-dir', type=Path)
    parser.add_argument('--version')
    args = parser.parse_args()
    if args.public_dir:
        parser.error('--version is required with --public-dir') if not args.version else None
        rejected = public_assets(args.public_dir, args.version)
        for name in rejected:
            print(f'Rejected public asset: {name}')
        return bool(rejected)
    names = subprocess.check_output(['git', 'ls-files', '-z'], cwd=ROOT).decode().split('\0')
    failures = []
    for name in filter(None, names):
        path = ROOT / name
        if path.is_file():
            failures.extend(f'{name}: {kind}' for kind in credential_findings(path))
    # Settings Truth is a source-level check too, and this script is the one
    # source scan that CI already runs on every push and pull request. Wiring it
    # here means the guard is enforced without a second workflow entry.
    failures.extend(
        f'Settings Truth: {problem}' for problem in check_settings_truth.validate(ROOT)
    )
    # The Play Integrity verifier hard-codes the certificate digest it trusts.
    # Nothing else compares that pin to the keystore we actually sign with, so a
    # rotation could ship a verifier that denies every genuine install.
    failures.extend(
        f'Play Integrity pins: {problem}' for problem in check_integrity_pins.validate(ROOT)
    )
    # Every other guard trusts a fingerprint literal. This one re-derives those
    # literals from the checked-in public certificates, so a pin that no
    # certificate can produce fails here instead of shipping.
    failures.extend(
        f'Certificate pins: {problem}' for problem in check_certificate_pins.validate(ROOT)
    )
    # The wallet feature flags exist twice: as a seeded row in
    # `public.wallet_feature_flags` and as a constant mirror in Kotlin. A client
    # that believes a feature is on while the server says off (or the reverse)
    # either shows a dead button or hides a live one, and nothing else compares
    # the two. Same reasoning as above: this is the source scan CI already runs
    # on every push and pull request, so the guard is enforced without a second
    # workflow entry.
    failures.extend(
        f'Wallet flag parity: {problem}'
        for problem in check_wallet_flag_parity.check(ROOT)
    )
    for failure in failures:
        print(failure)
    print('Source scan: failed' if failures else 'Source scan: passed (tracked working tree only)')
    return bool(failures)


if __name__ == '__main__':
    raise SystemExit(main())
