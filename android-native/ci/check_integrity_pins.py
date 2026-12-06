"""Keep the Play Integrity verifier pinned to the key we actually ship.

The verifier in `supabase/functions/play-integrity/` decides whether a request
came from a genuine install of `gagachat.app`. It does that by comparing the
certificate digest Google reports against a hard-coded pin. If that pin drifts
from `ci/release-signing-public.json`, the failure mode is silent and total:
Google says `PLAY_RECOGNIZED`, our code says `CERTIFICATE_NOT_PINNED`, and every
legitimate user is denied. The opposite drift — a pin left pointing at a retired
key — fails the same way.

Nothing else in the repository compares those two files, so a keystore rotation
would have shipped a verifier that rejects the very build it was written for.
This module is that comparison. It is wired into `verify_release_privacy.py`,
which CI already runs on every push, so it needs no workflow change.
"""
from __future__ import annotations

import json
import re
from pathlib import Path

INTEGRITY_MJS = Path("supabase/functions/play-integrity/integrity.mjs")
SIGNING_PIN = Path("android-native/ci/release-signing-public.json")
APP_GRADLE = Path("android-native/app/build.gradle.kts")
MIGRATION_GLOB = "2026*_play_integrity.sql"


def _read(root: Path, relative: Path) -> str | None:
    path = root / relative
    return path.read_text(encoding="utf-8") if path.is_file() else None


def _js_string(source: str, name: str) -> str | None:
    match = re.search(rf'export const {name}\s*=\s*"([^"]*)"', source)
    return match.group(1) if match else None


def _js_int(source: str, name: str) -> int | None:
    match = re.search(rf"export const {name}\s*=\s*(\d+)", source)
    return int(match.group(1)) if match else None


def _js_digest_array(source: str, name: str) -> list[str] | None:
    match = re.search(rf"export const {name}\s*=\s*\[(.*?)\]", source, re.DOTALL)
    if not match:
        return None
    return [value.lower() for value in re.findall(r'"([0-9a-fA-F]{64})"', match.group(1))]


def _gradle_int(source: str, name: str) -> int | None:
    match = re.search(rf"\b{name}\s*=\s*(\d+)", source)
    return int(match.group(1)) if match else None


def validate(root: Path) -> list[str]:
    """Return human-readable problems; an empty list means the pins agree."""
    problems: list[str] = []

    integrity = _read(root, INTEGRITY_MJS)
    if integrity is None:
        return [f"missing verifier module {INTEGRITY_MJS}"]

    pin_text = _read(root, SIGNING_PIN)
    if pin_text is None:
        return [f"missing signing pin {SIGNING_PIN}"]
    try:
        signing = json.loads(pin_text)
    except ValueError as error:
        return [f"{SIGNING_PIN} is not valid JSON: {error}"]

    shipped_digest = str(signing.get("sha256", "")).lower()
    if not re.fullmatch(r"[0-9a-f]{64}", shipped_digest):
        problems.append(f"{SIGNING_PIN} sha256 is not a 64-character hex digest")

    pinned = _js_digest_array(integrity, "PINNED_CERTIFICATE_SHA256")
    if pinned is None:
        problems.append("PINNED_CERTIFICATE_SHA256 is missing or malformed")
    elif shipped_digest not in pinned:
        problems.append(
            "Play Integrity pin does not include the shipping certificate: "
            f"verifier has {pinned}, release signs with {shipped_digest!r}. "
            "A rotated keystore would make the verifier reject every real install."
        )

    package = _js_string(integrity, "PACKAGE_NAME")
    if package is None:
        problems.append("PACKAGE_NAME is missing from the verifier")
    elif package != signing.get("package"):
        problems.append(
            f"verifier PACKAGE_NAME {package!r} != signing package {signing.get('package')!r}"
        )

    gradle = _read(root, APP_GRADLE)
    if gradle is None:
        problems.append(f"missing {APP_GRADLE}")
    else:
        version_code = _gradle_int(gradle, "versionCode")
        minimum = _js_int(integrity, "MIN_VERSION_CODE")
        if version_code is None:
            problems.append("could not read versionCode from app/build.gradle.kts")
        elif minimum is None:
            problems.append("MIN_VERSION_CODE is missing from the verifier")
        elif minimum > version_code:
            problems.append(
                f"MIN_VERSION_CODE {minimum} is above the shipping versionCode {version_code}: "
                "the verifier would deny the build it ships with"
            )
        app_id = re.search(r'applicationId\s*=\s*"([^"]+)"', gradle)
        if app_id and package and app_id.group(1) != package:
            problems.append(
                f"applicationId {app_id.group(1)!r} != verifier PACKAGE_NAME {package!r}"
            )

    migrations = sorted((root / "supabase/migrations").glob(MIGRATION_GLOB))
    if not migrations:
        problems.append("no play_integrity migration found under supabase/migrations")
    else:
        sql = migrations[-1].read_text(encoding="utf-8")
        if "enable row level security" not in sql.lower():
            problems.append(f"{migrations[-1].name} does not enable row level security")
        if "revoke all" not in sql.lower():
            problems.append(f"{migrations[-1].name} does not revoke anon/authenticated access")

    return problems


def main() -> int:
    root = Path(__file__).resolve().parents[2]
    problems = validate(root)
    for problem in problems:
        print(f"Play Integrity pins: {problem}")
    print("Play Integrity pins: failed" if problems else "Play Integrity pins: passed")
    return bool(problems)


if __name__ == "__main__":
    raise SystemExit(main())
