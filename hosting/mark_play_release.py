"""Record a completed Google Play upload in the public update manifest.

`hosting/public/app-updates/android.json` has two independent channels:

* ``channels.apk`` - the direct-download APK, rewritten by
  :mod:`hosting.prepare_android_release` from the bytes it just verified.
* ``channels.play`` - the Play listing. It is *not* written by that script,
  because a Play release goes live on Google's schedule, not the moment an AAB
  is built. Until this module existed the block was frozen at ``versionCode: 0``
  forever, so the in-app updater had no idea which build Play was serving and
  fell back to the APK channel even for users who installed from Play.

This module is the only writer of ``channels.play``. It runs after
``android-native/ci/play_upload.py`` reports a committed edit, so the manifest
only ever advertises a build Play actually accepted.

Safety rules encoded here:

* The version code may never move backwards. A re-run of an older workflow
  cannot silently downgrade the advertised Play build.
* ``versionName`` must be a three-part semantic version; the client parses it.
* The URL is always the canonical ``play.google.com`` listing for the package,
  never a mutable download alias (see ``hosting/release_policy.py``).
* ``channels.apk`` is preserved byte-for-byte. The two channels are independent.

Usage
-----
    python3 hosting/mark_play_release.py \
        --version 2.14.0 --version-code 94 --track internal --status draft
"""

from __future__ import annotations

import argparse
import json
import pathlib
import re
from datetime import datetime, timezone

ROOT = pathlib.Path(__file__).resolve().parents[1]
MANIFEST = ROOT / "hosting/public/app-updates/android.json"
PACKAGE_NAME = "gagachat.app"
PLAY_LISTING_URL = f"https://play.google.com/store/apps/details?id={PACKAGE_NAME}"
TRACKS = ("internal", "alpha", "beta", "production")
STATUSES = ("draft", "inProgress", "completed", "halted")


class PlayReleaseError(RuntimeError):
    """The manifest cannot be updated with the supplied Play release."""


def build_play_channel(
    version_name: str,
    version_code: int,
    track: str,
    status: str,
    uploaded_at: str | None = None,
) -> dict:
    """Return the ``channels.play`` block for a committed Play release."""
    if not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", version_name or ""):
        raise PlayReleaseError(f"versionName {version_name!r} is not a three-part version")
    if type(version_code) is not int or version_code <= 0:
        raise PlayReleaseError(f"versionCode {version_code!r} must be a positive integer")
    if track not in TRACKS:
        raise PlayReleaseError(f"unknown track {track!r}; expected one of {TRACKS}")
    if status not in STATUSES:
        raise PlayReleaseError(f"unknown status {status!r}; expected one of {STATUSES}")
    return {
        "versionCode": version_code,
        "versionName": version_name,
        "track": track,
        "status": status,
        "url": PLAY_LISTING_URL,
        "updatedAt": uploaded_at or _now(),
    }


def _now() -> str:
    return datetime.now(timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")


def apply_to_manifest(manifest: dict, release: dict) -> dict:
    """Return a copy of ``manifest`` with ``channels.play`` replaced.

    ``channels.apk`` and every top-level field are left untouched: the direct
    download channel is owned by :mod:`hosting.prepare_android_release`.
    """
    previous = manifest.get("channels", {}).get("play", {}).get("versionCode", 0)
    if type(previous) is not int:
        previous = 0
    if release["versionCode"] < previous:
        raise PlayReleaseError(
            f"refusing to move the Play channel backwards from {previous} to "
            f"{release['versionCode']}"
        )
    updated = json.loads(json.dumps(manifest))  # deep copy without importing copy
    updated.setdefault("channels", {})["play"] = release
    return updated


def mark(manifest_path: pathlib.Path, release: dict) -> dict:
    """Load, validate and rewrite the manifest at ``manifest_path``."""
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    if manifest.get("packageName") != PACKAGE_NAME:
        raise PlayReleaseError(
            f"manifest packageName is {manifest.get('packageName')!r}, expected {PACKAGE_NAME}"
        )
    updated = apply_to_manifest(manifest, release)
    manifest_path.write_text(json.dumps(updated, indent=2) + "\n", encoding="utf-8")
    return updated


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--version", required=True, help="versionName, e.g. 2.14.0")
    parser.add_argument("--version-code", required=True, type=int)
    parser.add_argument("--track", required=True, choices=TRACKS)
    parser.add_argument("--status", required=True, choices=STATUSES)
    parser.add_argument("--manifest", type=pathlib.Path, default=MANIFEST)
    args = parser.parse_args(argv)

    try:
        release = build_play_channel(
            args.version, args.version_code, args.track, args.status
        )
        mark(args.manifest, release)
    except PlayReleaseError as error:
        print(f"::error::{error}")
        return 1
    print(
        f"Recorded Play channel {release['versionName']} ({release['versionCode']}) "
        f"on track '{release['track']}' as {release['status']}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
