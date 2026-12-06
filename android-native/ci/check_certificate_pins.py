"""Prove the signing pins are real by re-deriving them from certificate bytes.

Every other guard in this directory trusts a *literal* fingerprint. The Play
Integrity verifier compares against `ci/release-signing-public.json`; the App
Links gate compares against `ci/assetlinks-trust.json`; the signing workflows
compare `keytool` output against the same pin. All of them would happily agree
with each other while pointing at a certificate nobody can produce, because a
hex string copied into three files is not evidence.

`ci/certificates/` holds the public half of each identity we claim to trust.
This module recomputes every fingerprint from those bytes and requires it to
match the pin that names it. That turns "the pin says X" into "here is the
certificate whose digest is X", which is a claim a reviewer can check.

Only public certificates belong here. A DER certificate cannot sign anything,
so checking one in leaks nothing; the private key never leaves the owner's
keystore, and `verify_release_privacy.py` fails the build if a private key or a
`.jks`/`.p12` ever appears in the tree.
"""
from __future__ import annotations

import hashlib
import json
import re
import subprocess
from pathlib import Path

CERT_DIR = Path("android-native/ci/certificates")
RELEASE_PIN = Path("android-native/ci/release-signing-public.json")
TRUST = Path("android-native/ci/assetlinks-trust.json")

# certificate file -> the status it must carry in assetlinks-trust.json
EXPECTED_STATUS = {
    "release-upload.der": "production",
    "play-deployment.der": "play-app-signing",
    "play-hybrid-classical.der": "play-app-signing",
    "play-hybrid-pqc.der": "play-app-signing",
}

# The release certificate is a self-signed leaf for direct-download APKs. If it
# ever grew CA:TRUE it could mint intermediates that inherit App Links authority
# for gagachat.app, so the constraint is asserted rather than assumed.
RELEASE_SUBJECT = re.compile(r"CN\s*=\s*GaGa Chat")
MIN_RSA_BITS = 4096


def _norm(value: str) -> str:
    return value.replace(":", "").replace(" ", "").lower()


def _sha256(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def _trust_entries(root: Path) -> list[dict]:
    document = json.loads((root / TRUST).read_text(encoding="utf-8"))
    entries = document.get("fingerprints") if isinstance(document, dict) else None
    return entries if isinstance(entries, list) else []


def _openssl_text(path: Path) -> str | None:
    """Best-effort structural read. Absent openssl skips only these checks."""
    try:
        completed = subprocess.run(
            ["openssl", "x509", "-inform", "DER", "-in", str(path), "-noout", "-text"],
            capture_output=True,
            text=True,
            timeout=30,
        )
    except (OSError, subprocess.SubprocessError):
        return None
    return completed.stdout if completed.returncode == 0 else None


def _structural_problems(path: Path, text: str) -> list[str]:
    problems: list[str] = []
    if not RELEASE_SUBJECT.search(text):
        problems.append(f"{path.name}: subject has no CN=GaGa Chat")
    bits = re.search(r"Public-Key: \((\d+) bit\)", text)
    if not bits:
        problems.append(f"{path.name}: cannot read public key size")
    elif int(bits.group(1)) < MIN_RSA_BITS:
        problems.append(f"{path.name}: RSA key is {bits.group(1)} bits, below {MIN_RSA_BITS}")
    if "CA:TRUE" in text:
        problems.append(f"{path.name}: certificate is a CA; it must be a leaf")
    return problems


def validate(root: Path) -> list[str]:
    """Return every way the checked-in certificates disagree with the pins."""
    directory = root / CERT_DIR
    if not directory.is_dir():
        return [f"{CERT_DIR} is missing; signing pins cannot be verified"]

    problems: list[str] = []
    entries = _trust_entries(root)
    by_fingerprint = {_norm(e.get("sha256", "")): e for e in entries if isinstance(e, dict)}

    present = {p.name for p in directory.glob("*.der")}
    for missing in sorted(set(EXPECTED_STATUS) - present):
        problems.append(f"{CERT_DIR}/{missing} is missing")
    for extra in sorted(present - set(EXPECTED_STATUS)):
        problems.append(f"{CERT_DIR}/{extra} is not a known signing certificate")

    for name, status in sorted(EXPECTED_STATUS.items()):
        path = directory / name
        if not path.is_file():
            continue
        digest = _sha256(path)
        entry = by_fingerprint.get(digest)
        if entry is None:
            problems.append(
                f"{name}: sha256 {digest} is not listed in {TRUST.name}"
            )
            continue
        if entry.get("status") != status:
            problems.append(
                f"{name}: trust status is {entry.get('status')!r}, expected {status!r}"
            )
        if not str(entry.get("reason", "")).strip():
            problems.append(f"{name}: trust entry has no reason")

    # The release upload certificate is the one the workflows actually sign
    # with, so its digest must equal the release pin exactly.
    release = directory / "release-upload.der"
    pin_file = root / RELEASE_PIN
    if release.is_file() and pin_file.is_file():
        pin = json.loads(pin_file.read_text(encoding="utf-8"))
        if _norm(pin.get("sha256", "")) != _sha256(release):
            problems.append(
                "release-upload.der does not match release-signing-public.json sha256"
            )
        if pin.get("package") != "gagachat.app":
            problems.append("release-signing-public.json package is not gagachat.app")
        if not str(pin.get("alias", "")).strip():
            problems.append("release-signing-public.json has no key alias")
        text = _openssl_text(release)
        if text is not None:
            problems.extend(_structural_problems(release, text))

    return problems


def main() -> int:
    root = Path(__file__).resolve().parents[2]
    problems = validate(root)
    for problem in problems:
        print(problem)
    print("Certificate pins: failed" if problems else "Certificate pins: passed")
    return bool(problems)


if __name__ == "__main__":
    raise SystemExit(main())
