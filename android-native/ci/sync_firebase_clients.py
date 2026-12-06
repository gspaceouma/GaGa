#!/usr/bin/env python3
"""Promote Firebase Android OAuth registrations into the public manifest.

Firebase issues a *new* OAuth client_id for every SHA-1 fingerprint you add to
an Android app. Those ids cannot be guessed, so `ci/backend-public.json` keeps
fingerprints that are registered in the console but not yet captured under
`firebase.pending_android_oauth_clients` (hash only, no client_id).

This script reads a real `google-services.json` downloaded from the Firebase
console, extracts every `(client_id, certificate_hash)` pair for the release
package, and rewrites `android_oauth_clients` to match exactly. Anything still
missing from the console is reported so you know what to add.

Usage:
    python3 ci/sync_firebase_clients.py path/to/google-services.json
    python3 ci/sync_firebase_clients.py --check      # report only, no writes
"""
from __future__ import annotations

import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
BACKEND = ROOT / "ci/backend-public.json"
DEFAULT_CONFIG = ROOT / "app/google-services.json"
PACKAGE = "gagachat.app"


def norm(value: str) -> str:
    return value.replace(":", "").replace(" ", "").lower()


def load(path: Path) -> dict:
    return json.loads(path.read_text(encoding="utf-8"))


def release_clients(config: dict) -> list[tuple[str, str]]:
    """Every (client_id, certificate_hash) for the release package."""
    for client in config.get("client", []):
        info = client.get("client_info", {})
        if info.get("android_client_info", {}).get("package_name") != PACKAGE:
            continue
        pairs = [
            (oauth["client_id"], norm(oauth["android_info"]["certificate_hash"]))
            for oauth in client.get("oauth_client", [])
            if oauth.get("client_type") == 1 and oauth.get("android_info")
        ]
        return sorted(set(pairs))
    raise SystemExit(f"no client entry for {PACKAGE} in the supplied config")


def main(argv: list[str]) -> int:
    check_only = "--check" in argv
    args = [a for a in argv if not a.startswith("--")]
    config_path = Path(args[0]) if args else DEFAULT_CONFIG
    if not config_path.is_file():
        raise SystemExit(
            f"{config_path} not found. Download it from Firebase console -> "
            "Project settings -> Your apps -> Android -> google-services.json"
        )

    pairs = release_clients(load(config_path))
    backend = load(BACKEND)
    firebase = backend.setdefault("firebase", {})
    pending = {norm(e["certificate_hash"]) for e in firebase.get("pending_android_oauth_clients", [])}

    print(f"config: {config_path}")
    print(f"release package: {PACKAGE}")
    print(f"registered fingerprints in config: {len(pairs)}")
    for client_id, cert in pairs:
        tag = "  (was pending)" if cert in pending else ""
        print(f"  {cert}  {client_id}{tag}")

    resolved = {cert for _, cert in pairs}
    still_pending = pending - resolved
    if still_pending:
        print("\nSTILL NOT IN THE CONSOLE — add these SHA-1s in Firebase Console:")
        for cert in sorted(still_pending):
            print(f"  {cert}")

    if check_only:
        print("\n--check: no files written")
        return 0

    firebase["android_oauth_clients"] = [
        {"client_id": client_id, "certificate_hash": cert} for client_id, cert in pairs
    ]
    firebase["pending_android_oauth_clients"] = [
        e for e in firebase.get("pending_android_oauth_clients", [])
        if norm(e["certificate_hash"]) in still_pending
    ]
    BACKEND.write_text(json.dumps(backend, indent=2) + "\n", encoding="utf-8")
    print(f"\nwrote {BACKEND.relative_to(ROOT)}")
    print(f"  android_oauth_clients: {len(pairs)}")
    print(f"  pending_android_oauth_clients: {len(firebase['pending_android_oauth_clients'])}")
    print("\nNext: python3 -m unittest discover -s ci -p 'test_*.py'")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
