#!/usr/bin/env python3
"""Fail-closed validator for the Android App Links trust list.

`hosting/public/.well-known/assetlinks.json` is a *trust* file: any certificate
listed there may claim to handle links for the canonical host. Nothing in CI
validated it, so a stale or wrong fingerprint could be published silently, and a
certificate nobody can attribute could keep App Links authority indefinitely.

This gate makes the served list a strict subset of `ci/assetlinks-trust.json`,
where every fingerprint must carry a status and a reason:

  production            the verified release identity (must be served)
  superseded            a real historical key kept for upgrade continuity
  unattributed-legacy   unproven; tolerated but counted so it can be retired
  rejected              must never be served (hard failure)

Usage:
    python3 ci/verify_assetlinks.py
    python3 ci/verify_assetlinks.py --strict   # also fail on unattributed-legacy
"""
from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ASSETLINKS = ROOT.parent / "hosting/public/.well-known/assetlinks.json"
TRUST = ROOT / "ci/assetlinks-trust.json"
PACKAGE = "gagachat.app"
RELATION = "delegate_permission/common.handle_all_urls"
ALLOWED_STATUS = {
    "production",
    "play-app-signing",
    "app-distribution",
    "superseded",
    "unattributed-legacy",
    "rejected",
}
FINGERPRINT = re.compile(r"^(?:[0-9A-F]{2}:){31}[0-9A-F]{2}$")


class AssetLinksError(RuntimeError):
    pass


def _norm(value: str) -> str:
    return value.replace(":", "").replace(" ", "").lower()


def load_json(path: Path) -> dict:
    return json.loads(path.read_text(encoding="utf-8"))


def served_fingerprints(document: dict) -> list[str]:
    statements = document if isinstance(document, list) else [document]
    if not statements:
        raise AssetLinksError("assetlinks.json is empty")
    if len(statements) != 1:
        raise AssetLinksError(
            f"expected exactly one statement, found {len(statements)}; "
            "extra statements widen the trust surface unintentionally"
        )
    statement = statements[0]
    target = statement.get("target") or {}
    if target.get("namespace") != "android_app":
        raise AssetLinksError("target.namespace must be android_app")
    if target.get("package_name") != PACKAGE:
        raise AssetLinksError(f"target.package_name must be {PACKAGE}")
    if statement.get("relation") != [RELATION]:
        raise AssetLinksError(f"relation must be exactly ['{RELATION}']")
    fingerprints = target.get("sha256_cert_fingerprints")
    if not isinstance(fingerprints, list) or not fingerprints:
        raise AssetLinksError("sha256_cert_fingerprints must be a non-empty list")
    return fingerprints


def validate(assetlinks: dict, trust: dict, strict: bool = False) -> list[str]:
    served = served_fingerprints(assetlinks)

    for raw in served:
        if not FINGERPRINT.match(raw):
            raise AssetLinksError(
                f"fingerprint {raw!r} is not uppercase colon-separated SHA-256"
            )
    normalised = [_norm(f) for f in served]
    duplicates = {f for f in normalised if normalised.count(f) > 1}
    if duplicates:
        raise AssetLinksError(f"duplicate fingerprints served: {sorted(duplicates)}")

    if trust.get("package") != PACKAGE:
        raise AssetLinksError("trust registry package does not match the app")

    registry: dict[str, dict] = {}
    for entry in trust.get("fingerprints", []):
        status = entry.get("status")
        if status not in ALLOWED_STATUS:
            raise AssetLinksError(f"unknown status {status!r} in trust registry")
        if not entry.get("reason"):
            raise AssetLinksError(
                f"fingerprint {entry.get('sha256')!r} has no documented reason"
            )
        key = _norm(entry.get("sha256", ""))
        if not re.fullmatch(r"[0-9a-f]{64}", key):
            raise AssetLinksError("trust registry contains a malformed fingerprint")
        if key in registry:
            raise AssetLinksError(f"trust registry lists {key} more than once")
        registry[key] = entry

    unattributed = []
    for key in normalised:
        entry = registry.get(key)
        if entry is None:
            raise AssetLinksError(
                f"served fingerprint {key} is absent from ci/assetlinks-trust.json; "
                "an unattributable certificate would gain App Links authority"
            )
        if entry["status"] == "rejected":
            raise AssetLinksError(
                f"served fingerprint {key} is marked rejected in the trust registry"
            )
        if entry["status"] == "unattributed-legacy":
            unattributed.append(key)

    production = [k for k, v in registry.items() if v["status"] == "production"]
    if len(production) != 1:
        raise AssetLinksError(
            f"trust registry must mark exactly one production identity, found {len(production)}"
        )
    if production[0] not in normalised:
        raise AssetLinksError(
            "the production signing certificate is not served in assetlinks.json; "
            "App Links would fail to verify for the real release build"
        )

    if strict and unattributed:
        raise AssetLinksError(
            f"{len(unattributed)} unattributed-legacy fingerprint(s) still served: "
            f"{', '.join(unattributed)}"
        )

    return [
        f"assetlinks OK: {len(normalised)} fingerprint(s) served, all attributable",
        f"production identity served: {production[0]}",
        f"unattributed-legacy still served: {len(unattributed)}",
    ]


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--strict",
        action="store_true",
        help="fail if any unattributed-legacy fingerprint is still served",
    )
    parser.add_argument("--assetlinks", type=Path, default=ASSETLINKS)
    parser.add_argument("--trust", type=Path, default=TRUST)
    args = parser.parse_args(argv)
    try:
        lines = validate(
            load_json(args.assetlinks), load_json(args.trust), strict=args.strict
        )
    except (AssetLinksError, OSError, json.JSONDecodeError) as error:
        print(f"assetlinks gate FAILED: {error}", file=sys.stderr)
        return 1
    for line in lines:
        print(line)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
