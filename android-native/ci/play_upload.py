#!/usr/bin/env python3
"""Upload a signed release AAB to a Google Play track.

This is the network half of the Play pipeline. Everything that can be checked
without credentials lives in ``verify_play_upload.py`` and runs first; this
script only opens an Android Publisher edit, uploads the bundle, assigns it to a
track and commits.

Design notes
------------
* **Credentials come from the environment.** ``GAGA_PLAY_SERVICE_ACCOUNT_JSON``
  holds the full service-account JSON. Nothing is read from disk, so the secret
  never lands in the workspace or an artifact.
* **The release body is pure.** ``build_release`` and ``build_track_body`` are
  side-effect free and unit-tested in ``test_play_upload.py``. A rollout
  fraction is only legal on ``production``, and a partial production rollout is
  always ``inProgress`` - Play rejects ``completed`` with ``userFraction``.
* **403 is explained, not swallowed.** The single most common failure is a
  service account that exists but was never granted Play Console access. The
  error message says exactly which screen to fix instead of dumping a JSON blob.

Usage
-----
    GAGA_PLAY_SERVICE_ACCOUNT_JSON="$(cat sa.json)" \\
        python3 ci/play_upload.py --aab deliverables/GaGa-2.13.0-release.aab \\
        --track internal --status draft

    # staged production rollout
    ... --track production --status completed --rollout 20
"""

from __future__ import annotations

import argparse
import json
import os
import pathlib
import re
import sys
from typing import Any

PACKAGE_NAME = "gagachat.app"
SCOPE = "https://www.googleapis.com/auth/androidpublisher"
TRACKS = ("internal", "alpha", "beta", "production")
STATUSES = ("draft", "completed", "inProgress", "halted")


class PlayUploadError(RuntimeError):
    """A Play upload failed for a reason the operator can act on."""


def build_release(
    version_name: str,
    version_code: int,
    status: str,
    track: str,
    rollout: float = 100.0,
) -> dict[str, Any]:
    """Return the ``releases[]`` entry for a track update.

    Play's rules encoded here:

    * ``userFraction`` is only meaningful for ``production``.
    * A production release with ``userFraction < 1.0`` must be ``inProgress``;
      ``completed`` means "serving 100%" and rejects a fraction.
    * A ``draft`` release must not carry a fraction at all.
    """
    if status not in STATUSES:
        raise PlayUploadError(f"unknown release status {status!r}; expected one of {STATUSES}")
    if track not in TRACKS:
        raise PlayUploadError(f"unknown track {track!r}; expected one of {TRACKS}")
    if not 0.0 < rollout <= 100.0:
        raise PlayUploadError(f"rollout must be in (0, 100], got {rollout}")

    release: dict[str, Any] = {
        "name": f"{version_name} ({version_code})",
        "versionCodes": [str(version_code)],
        "status": status,
    }
    if track == "production" and status != "draft" and rollout < 100.0:
        release["status"] = "inProgress"
        release["userFraction"] = round(rollout / 100.0, 4)
    return release


def build_track_body(release: dict[str, Any]) -> dict[str, Any]:
    """Wrap a release entry in the body ``tracks().update`` expects."""
    return {"releases": [release]}


def read_version_from_gradle(path: pathlib.Path) -> tuple[str, int]:
    """Read ``versionName`` / ``versionCode`` from an app ``build.gradle.kts``."""
    text = path.read_text(encoding="utf-8")
    name = re.search(r'versionName\s*=\s*"([0-9.]+)"', text)
    code = re.search(r"versionCode\s*=\s*(\d+)", text)
    if not name or not code:
        raise PlayUploadError(f"cannot read versionName/versionCode from {path}")
    return name.group(1), int(code.group(1))


def load_credentials() -> Any:
    """Build Play credentials from ``GAGA_PLAY_SERVICE_ACCOUNT_JSON``."""
    raw = os.environ.get("GAGA_PLAY_SERVICE_ACCOUNT_JSON", "").strip()
    if not raw:
        raise PlayUploadError(
            "GAGA_PLAY_SERVICE_ACCOUNT_JSON is empty. Set it to the full service-account "
            "JSON for a Google Cloud service account that has been granted Play Console "
            "access (Users and permissions -> Release manager) for gagachat.app."
        )
    try:
        info = json.loads(raw)
    except json.JSONDecodeError as error:
        raise PlayUploadError(
            f"GAGA_PLAY_SERVICE_ACCOUNT_JSON is not valid JSON: {error}"
        ) from error
    if info.get("type") != "service_account":
        raise PlayUploadError(
            "GAGA_PLAY_SERVICE_ACCOUNT_JSON is not a service-account key "
            f"(type={info.get('type')!r})."
        )
    try:
        from google.oauth2 import service_account  # noqa: PLC0415 - optional dependency
    except ImportError as error:
        raise PlayUploadError(
            "google-auth is not installed. Run: pip install google-auth google-api-python-client"
        ) from error
    return service_account.Credentials.from_service_account_info(info, scopes=[SCOPE])


def explain_error(error: Exception) -> str:
    """Turn a googleapiclient HTTP error into an actionable message."""
    status = getattr(getattr(error, "resp", None), "status", None)
    if status is None:
        status = getattr(error, "status_code", None)

    if status == 403:
        return (
            "Google Play returned 403 PERMISSION_DENIED. The service account is not "
            "authorised for the Android Publisher API on gagachat.app. Two things must "
            "both be true: (1) the Play Developer API is enabled in the Google Cloud "
            "project that owns the service account, and (2) the service account's email "
            "is invited in Play Console -> Users and permissions with 'Release manager' "
            "or higher. Granting one without the other still returns 403."
        )
    if status == 401:
        return (
            "Google Play returned 401 UNAUTHENTICATED. The service-account JSON is "
            "invalid, revoked or expired. Generate a new key and update the "
            "GAGA_PLAY_SERVICE_ACCOUNT_JSON secret."
        )
    if status == 404:
        return (
            "Google Play returned 404 NOT_FOUND. The app record for gagachat.app does "
            "not exist for this developer account yet; the API cannot create the first "
            "listing. Create the app in Play Console first."
        )
    if status == 400:
        return (
            "Google Play returned 400 BAD_REQUEST. The usual causes are a versionCode "
            "that is not strictly greater than the highest code already on the track, or "
            "an AAB signed by a key that is not the registered upload key. "
            f"Detail: {error}"
        )
    return f"Google Play upload failed: {error}"


def upload(
    aab: pathlib.Path,
    track: str,
    status: str,
    rollout: float,
    version_name: str,
    version_code: int,
) -> dict[str, Any]:
    """Open an edit, upload ``aab``, assign it to ``track`` and commit."""
    if not aab.is_file():
        raise PlayUploadError(f"bundle not found: {aab}")

    release = build_release(version_name, version_code, status, track, rollout)

    try:
        from googleapiclient.discovery import build  # noqa: PLC0415 - optional dependency
        from googleapiclient.errors import HttpError  # noqa: PLC0415
        from googleapiclient.http import MediaFileUpload  # noqa: PLC0415
    except ImportError as error:
        raise PlayUploadError(
            "google-api-python-client is not installed. Run: "
            "pip install google-auth google-api-python-client"
        ) from error

    credentials = load_credentials()
    service = build("androidpublisher", "v3", credentials=credentials, cache_discovery=False)

    try:
        edit_id = service.edits().insert(body={}, packageName=PACKAGE_NAME).execute()["id"]
        print(f"Opened Play edit {edit_id} for {PACKAGE_NAME}")

        media = MediaFileUpload(str(aab), mimetype="application/octet-stream", resumable=True)
        uploaded = (
            service.edits()
            .bundles()
            .upload(packageName=PACKAGE_NAME, editId=edit_id, media_body=media)
            .execute()
        )
        uploaded_code = uploaded.get("versionCode")
        if str(uploaded_code) != str(version_code):
            raise PlayUploadError(
                f"Play stored versionCode {uploaded_code} but the build declares "
                f"{version_code}. Refusing to commit an edit that would ship a different build."
            )
        print(f"Uploaded bundle versionCode {version_code}")

        service.edits().tracks().update(
            packageName=PACKAGE_NAME,
            editId=edit_id,
            track=track,
            body=build_track_body(release),
        ).execute()

        committed = service.edits().commit(packageName=PACKAGE_NAME, editId=edit_id).execute()
    except HttpError as error:
        raise PlayUploadError(explain_error(error)) from error

    summary = {
        "packageName": PACKAGE_NAME,
        "versionName": version_name,
        "versionCode": version_code,
        "track": track,
        "status": release["status"],
        "userFraction": release.get("userFraction", ""),
        "editId": committed.get("id"),
        "uploadKeySha256": os.environ.get("GAGA_UPLOAD_SHA256", ""),
    }
    print(f"Committed edit {committed.get('id')} to track '{track}' as {release['status']}")
    return summary


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Upload a signed AAB to a Google Play track.",
        formatter_class=argparse.RawDescriptionHelpFormatter,
    )
    parser.add_argument("--aab", type=pathlib.Path, required=True, help="signed release .aab")
    parser.add_argument("--track", choices=TRACKS, default="internal")
    parser.add_argument("--status", choices=STATUSES, default="draft")
    parser.add_argument("--rollout", type=float, default=100.0, help="production rollout percent")
    parser.add_argument(
        "--gradle",
        type=pathlib.Path,
        default=pathlib.Path("android-native/app/build.gradle.kts"),
        help="build file to read versionName/versionCode from",
    )
    parser.add_argument("--version", dest="version_name", help="override versionName")
    parser.add_argument("--version-code", type=int, help="override versionCode")
    parser.add_argument("--summary", type=pathlib.Path, help="write a key=value summary here")
    args = parser.parse_args(argv)

    version_name, version_code = "", 0
    try:
        version_name, version_code = read_version_from_gradle(args.gradle)
    except (OSError, PlayUploadError) as error:
        if args.version_name is None or args.version_code is None:
            print(f"::error::{error}", file=sys.stderr)
            return 2
    if args.version_name:
        version_name = args.version_name
    if args.version_code:
        version_code = args.version_code

    try:
        summary = upload(
            aab=args.aab,
            track=args.track,
            status=args.status,
            rollout=args.rollout,
            version_name=version_name,
            version_code=version_code,
        )
    except PlayUploadError as error:
        print(f"::error::{error}", file=sys.stderr)
        return 1

    if args.summary:
        args.summary.parent.mkdir(parents=True, exist_ok=True)
        args.summary.write_text(
            "".join(f"{key}={value}\n" for key, value in summary.items()), encoding="utf-8"
        )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
