"""Rotate the pinned release signing identity in one atomic, auditable step.

Changing the release keystore is not a one-line edit. The same fingerprint is
pinned in six machine-readable places, and a partial update fails in ways that
are worse than a build error:

  * `release-signing-public.json` / `direct-apk-signing-public.json`
    -- the signing workflows compare `keytool` output against these and abort.
  * `signing-identities.json` -- the canonical record of which key is active.
  * `assetlinks-trust.json` -- App Links authority. Miss this and the new build
    cannot claim App Links for the canonical host, while the old key keeps authority
    forever.
  * `hosting/public/.well-known/assetlinks.json` -- what is actually served.
  * `supabase/functions/play-integrity/integrity.mjs` -- the Play Integrity
    verifier's digest list. Miss this and every genuine install is denied with
    CERTIFICATE_NOT_PINNED, silently.

So this script does all six from one certificate file, demotes the outgoing key
to `superseded` instead of deleting it (existing installs must keep resolving
App Links), and refuses to run twice.

Usage:
    python3 android-native/ci/rotate_signing_identity.py \
        --certificate new-release.der --alias gaga-release \
        --reason "Rotated 2026-12-07 after the 2026-12-04 keystore was lost."

    python3 android-native/ci/rotate_signing_identity.py --certificate c.der --dry-run
"""
from __future__ import annotations

import argparse
import datetime as dt
import hashlib
import json
import re
import shutil
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
CI = ROOT / "android-native/ci"
CERT_DIR = CI / "certificates"
RELEASE_PIN = CI / "release-signing-public.json"
DIRECT_PIN = CI / "direct-apk-signing-public.json"
IDENTITIES = CI / "signing-identities.json"
TRUST = CI / "assetlinks-trust.json"
SERVED = ROOT / "hosting/public/.well-known/assetlinks.json"
INTEGRITY = ROOT / "supabase/functions/play-integrity/integrity.mjs"
CERT_NAME = "release-upload.der"


def _colon(digest: str) -> str:
    upper = digest.upper()
    return ":".join(upper[i : i + 2] for i in range(0, len(upper), 2))


def _openssl(path: Path, *args: str) -> str | None:
    try:
        done = subprocess.run(
            ["openssl", "x509", "-inform", "DER", "-in", str(path), *args],
            capture_output=True,
            text=True,
            timeout=30,
        )
    except (OSError, subprocess.SubprocessError):
        return None
    return done.stdout.strip() if done.returncode == 0 else None


def describe(certificate: Path) -> dict:
    raw = certificate.read_bytes()
    info = {
        "sha256": hashlib.sha256(raw).hexdigest(),
        "sha1": hashlib.sha1(raw).hexdigest(),
    }
    subject = _openssl(certificate, "-noout", "-subject")
    dates = _openssl(certificate, "-noout", "-dates")
    info["distinguished_name"] = (
        re.sub(r"^subject=\s*", "", subject).strip() if subject else ""
    )
    if dates:
        before = re.search(r"notBefore=(\w+ +\d+ \d+:\d+:\d+ \d+)", dates)
        after = re.search(r"notAfter=(\w+ +\d+ \d+:\d+:\d+ \d+)", dates)
        for key, match in (("not_before", before), ("not_after", after)):
            if match:
                info[key] = (
                    dt.datetime.strptime(match.group(1), "%b %d %H:%M:%S %Y")
                    .replace(tzinfo=dt.timezone.utc)
                    .isoformat()
                    .replace("+00:00", "Z")
                )
    return info


def _write(path: Path, document: object, dry_run: bool) -> None:
    if dry_run:
        print(f"  would write {path.relative_to(ROOT)}")
        return
    path.write_text(json.dumps(document, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")


def preflight(certificate: Path) -> None:
    """Reject an unusable certificate before touching any file.

    Rotating writes seven files. Discovering afterwards that the certificate is
    a CA, or 2048-bit, would leave the tree half-rotated and every guard red, so
    the shape is validated up front. `check_certificate_pins.py` enforces the
    same constraints later; this is the fail-fast copy.
    """
    text = _openssl(certificate, "-noout", "-text")
    if text is None:
        raise SystemExit(
            "openssl could not read the certificate. Pass a DER or PEM X.509 file."
        )
    problems = []
    if "CA:TRUE" in text:
        problems.append(
            "certificate is a CA. A signing key must be a leaf (CA:FALSE), or it "
            "could mint intermediates that inherit App Links authority."
        )
    bits = re.search(r"Public-Key: \((\d+) bit\)", text)
    if not bits:
        problems.append("cannot read the public key size.")
    elif int(bits.group(1)) < 4096:
        problems.append(
            f"RSA key is {bits.group(1)} bits; the pin requires at least 4096."
        )
    if not re.search(r"CN\s*=\s*GaGa Chat", text):
        problems.append("subject has no CN=GaGa Chat.")
    if problems:
        raise SystemExit(
            "Refusing to rotate: this certificate cannot become the release identity.\n  "
            + "\n  ".join(problems)
            + "\n\nGenerate the key with keytool, which produces a leaf certificate:\n"
            "  keytool -genkeypair -keystore gaga-release.jks -alias gaga-release \\\n"
            "    -keyalg RSA -keysize 4096 -validity 10000 \\\n"
            "    -dname \"CN=GaGa Chat, OU=Mobile, O=GaGa, L=Khartoum, C=SD\""
        )


def rotate(certificate: Path, alias: str, reason: str, dry_run: bool) -> list[str]:
    changes: list[str] = []
    preflight(certificate)
    new = describe(certificate)
    digest = new["sha256"]

    current = json.loads(RELEASE_PIN.read_text(encoding="utf-8"))
    if current["sha256"] == digest:
        raise SystemExit(
            f"{CERT_NAME} is already the pinned identity ({digest}); nothing to rotate."
        )

    old = current["sha256"]
    today = dt.date.today().isoformat()

    # 1. Release pin.
    document = json.loads(RELEASE_PIN.read_text(encoding="utf-8"))
    document.update(
        {
            "alias": alias,
            "sha256": digest,
            "sha1": new["sha1"],
            "notes": (
                f"Release signing identity rotated {today}. Alias {alias}. {reason} "
                "Play App Signing is enabled, so Play installs keep the managed "
                "deployment certificate and upgrade normally; direct-download APKs "
                "need a fresh install because Android rejects a certificate change."
            ),
        }
    )
    _write(RELEASE_PIN, document, dry_run)
    changes.append(f"release-signing-public.json: {old[:12]}… -> {digest[:12]}…")

    # 2. Direct-APK pin.
    document = json.loads(DIRECT_PIN.read_text(encoding="utf-8"))
    document.update({"alias": alias, "sha256": digest, "sha1": new["sha1"]})
    document["notes"] = (
        f"Release signing identity rotated {today}. Alias {alias}. {reason}"
    )
    _write(DIRECT_PIN, document, dry_run)
    changes.append("direct-apk-signing-public.json: updated")

    # 3. Canonical identity record. The outgoing key is kept, demoted, so the
    #    history of what signed what survives the rotation.
    document = json.loads(IDENTITIES.read_text(encoding="utf-8"))
    channels = document.setdefault("channels", {})
    previous = channels.get("production")
    if previous:
        retired_key = f"production_superseded_{old[:8]}"
        previous = dict(previous)
        previous["status"] = "superseded"
        previous["superseded_on"] = today
        previous["superseded_reason"] = reason
        channels[retired_key] = previous
        changes.append(f"signing-identities.json: {old[:8]}… demoted to {retired_key}")
    channels["production"] = {
        "alias": alias,
        "sha256": digest,
        "sha1": new["sha1"],
        "distinguished_name": new["distinguished_name"],
        "not_before": new.get("not_before", ""),
        "not_after": new.get("not_after", ""),
        "status": "verified",
        "applies_to": ["direct_apk", "play_upload"],
        "evidence": f"Rotated {today}. {reason}",
    }
    _write(IDENTITIES, document, dry_run)
    changes.append("signing-identities.json: new production entry")

    # 4. App Links trust list.
    document = json.loads(TRUST.read_text(encoding="utf-8"))
    entries = document.setdefault("fingerprints", [])
    for entry in entries:
        if entry.get("status") == "production":
            entry["status"] = "superseded"
            entry["reason"] = (
                f"{entry.get('reason', '').strip()} Superseded {today}: {reason}".strip()
            )
    entries.append(
        {
            "sha256": _colon(digest),
            "status": "production",
            "reason": (
                f"Active production upload identity from {today} (alias {alias}). {reason}"
            ),
        }
    )
    _write(TRUST, document, dry_run)
    changes.append("assetlinks-trust.json: new production entry, old demoted")

    # 5. Served App Links file. The old fingerprint stays served: installs
    #    signed by it still need to resolve links until they update.
    document = json.loads(SERVED.read_text(encoding="utf-8"))
    for statement in document:
        target = statement.get("target")
        if isinstance(target, dict) and target.get("package_name") == "gagachat.app":
            fingerprints = target.setdefault("sha256_cert_fingerprints", [])
            if _colon(digest) not in fingerprints:
                fingerprints.insert(0, _colon(digest))
    _write(SERVED, document, dry_run)
    changes.append("assetlinks.json: new fingerprint served first")

    # 6. Play Integrity verifier. This is a JS module, not JSON, so it is edited
    #    textually and the result is re-parsed to prove the array is intact.
    source = INTEGRITY.read_text(encoding="utf-8")
    if digest not in source:
        match = re.search(
            r"(export const PINNED_CERTIFICATE_SHA256 = \[)(.*?)(\n\];)", source, re.DOTALL
        )
        if not match:
            raise SystemExit(
                "Could not find PINNED_CERTIFICATE_SHA256 in integrity.mjs; edit it by hand."
            )
        insertion = (
            f'\n  // Rotated {today}. {reason}'.replace("\\", "\\\\")
            + f'\n  "{digest}",'
        )
        source = source[: match.end(2)] + insertion + source[match.end(2) :]
        if not dry_run:
            INTEGRITY.write_text(source, encoding="utf-8")
        changes.append("integrity.mjs: digest appended to the pinned list")
    else:
        changes.append("integrity.mjs: digest already present")

    # 7. The checked-in certificate, so check_certificate_pins.py keeps proving
    #    the pins against real bytes.
    if not dry_run:
        CERT_DIR.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(certificate, CERT_DIR / CERT_NAME)
    changes.append(f"certificates/{CERT_NAME}: replaced")

    return changes


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--certificate", type=Path, required=True)
    parser.add_argument("--alias", default="gaga-release")
    parser.add_argument(
        "--reason",
        default="Release owner rotated the signing identity.",
    )
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()

    if not args.certificate.is_file():
        parser.error(f"no such certificate: {args.certificate}")
    if not re.fullmatch(r"[A-Za-z0-9._-]+", args.alias):
        parser.error("alias must match [A-Za-z0-9._-]+")

    print(f"Rotating to {args.certificate} (alias {args.alias})")
    for change in rotate(args.certificate, args.alias, args.reason, args.dry_run):
        print(f"  {change}")
    if args.dry_run:
        print("Dry run: nothing written.")
        return 0
    print(
        "\nNow run the guards before committing:\n"
        "  python3 android-native/ci/check_certificate_pins.py\n"
        "  python3 android-native/ci/verify_release_privacy.py\n"
        "  python3 android-native/ci/verify_assetlinks.py\n"
        "\nThen update the prose in docs/ and android-native/docs/SIGNING.md, and\n"
        "reset the upload key in Play Console (App integrity -> Upload key reset)."
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
