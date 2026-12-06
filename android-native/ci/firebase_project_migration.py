"""Assess a Firebase project for GaGa readiness and generate the public block.

GaGa's Android release cannot simply point at a new Firebase project. The build
consumes seven identity fields, and several of them only exist once the project
has been provisioned in the console:

    project_id, gcm_defaultSenderId, google_app_id, google_api_key,
    google_storage_bucket, firebase_database_url, oauth_client_id

A project that has an Android app registered but no billing account, no
Firestore database, no Realtime Database instance and no OAuth client will
produce a google-services.json that *looks* valid and then fails at runtime:
FCM registers, but Google Sign-In has no client id and the chat mirror has
nowhere to write.

This module therefore separates the two questions:

  * ``assess``  -- is this project actually able to serve the app?
  * ``build_firebase_block`` -- emit the ``firebase`` object for
    ``ci/backend-public.json``, refusing to emit anything when ``assess``
    reports a blocking problem.

Both are pure functions over an injected ``fetch`` callable so they can be
unit-tested without network access or credentials.

Usage (needs a service-account key with cloud-platform scope):

    python3 android-native/ci/firebase_project_migration.py assess \
        --credentials /path/adminsdk.json

    python3 android-native/ci/firebase_project_migration.py generate \
        --credentials /path/adminsdk.json \
        --google-services /path/google-services.json \
        --out /tmp/firebase-block.json

The service-account file is read for its identity only; the key is never
printed, logged or written anywhere.
"""
from __future__ import annotations

import argparse
import base64
import json
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Callable

EXPECTED_PACKAGE = "gagachat.app"
TOKEN_URI = "https://oauth2.googleapis.com/token"
SCOPE = "https://www.googleapis.com/auth/cloud-platform"

# Fields that `ci/prepare.py` reads unconditionally. A project missing any of
# them cannot produce a build that installs and runs correctly.
REQUIRED_FIELDS = (
    "google_app_id",
    "google_api_key",
    "project_id",
    "gcm_defaultSenderId",
    "google_storage_bucket",
    "firebase_database_url",
    "oauth_client_id",
)

# The Spark (free) plan cannot provision Firestore, a Realtime Database
# instance, Cloud Storage or Identity Platform, because all four require a
# billing account. GaGa's shipped build only uses FCM and Crashlytics from
# Firebase -- the chat mirror and Google Sign-In are compiled out -- so on Spark
# the only genuinely blocking requirements are the Android app registration and
# its signing certificates. Everything else is reported as advisory so the gap
# stays visible without failing a build that cannot use those services anyway.
SPARK_BLOCKING_CHECKS = frozenset({"firebase_project", "android_app", "signing_certificates"})
SPARK_REQUIRED_FIELDS = (
    "google_app_id",
    "google_api_key",
    "project_id",
    "gcm_defaultSenderId",
)

PROFILES = ("full", "spark")


@dataclass
class Check:
    name: str
    ok: bool
    detail: str
    blocking: bool = True


@dataclass
class Assessment:
    project_id: str
    checks: list[Check] = field(default_factory=list)
    profile: str = "full"

    @property
    def blockers(self) -> list[Check]:
        return [c for c in self.checks if c.blocking and not c.ok]

    @property
    def ready(self) -> bool:
        return not self.blockers

    def report(self) -> str:
        lines = [
            f"Firebase project readiness: {self.project_id} (profile={self.profile})",
            "",
        ]
        for check in self.checks:
            mark = "PASS" if check.ok else ("FAIL" if check.blocking else "WARN")
            lines.append(f"  [{mark}] {check.name}: {check.detail}")
        lines.append("")
        if self.ready:
            lines.append("Result: READY - every blocking requirement is satisfied.")
        else:
            lines.append(f"Result: NOT READY - {len(self.blockers)} blocking problem(s):")
            for check in self.blockers:
                lines.append(f"  - {check.name}: {check.detail}")
        return "\n".join(lines)


# --------------------------------------------------------------------------- #
# Credential handling
# --------------------------------------------------------------------------- #
def _b64url(raw: bytes) -> str:
    return base64.urlsafe_b64encode(raw).rstrip(b"=").decode()


def service_account_token(credentials: dict[str, Any]) -> str:
    """Exchange a service-account key for an OAuth2 access token.

    Uses the JWT-bearer grant directly so this works in CI images that do not
    ship google-auth. The private key is used in memory only.
    """
    from cryptography.hazmat.primitives import hashes, serialization
    from cryptography.hazmat.primitives.asymmetric import padding

    if credentials.get("type") != "service_account":
        raise SystemExit("Not a service-account key: 'type' is not service_account")
    key = serialization.load_pem_private_key(
        credentials["private_key"].encode(), password=None
    )
    now = int(time.time())
    header = {"alg": "RS256", "typ": "JWT"}
    claims = {
        "iss": credentials["client_email"],
        "scope": SCOPE,
        "aud": credentials.get("token_uri", TOKEN_URI),
        "iat": now,
        "exp": now + 3600,
    }
    signing_input = (
        f"{_b64url(json.dumps(header).encode())}."
        f"{_b64url(json.dumps(claims).encode())}"
    ).encode()
    signature = key.sign(signing_input, padding.PKCS1v15(), hashes.SHA256())
    assertion = f"{signing_input.decode()}.{_b64url(signature)}"
    body = urllib.parse.urlencode(
        {
            "grant_type": "urn:ietf:params:oauth:grant-type:jwt-bearer",
            "assertion": assertion,
        }
    ).encode()
    request = urllib.request.Request(
        credentials.get("token_uri", TOKEN_URI),
        data=body,
        headers={"Content-Type": "application/x-www-form-urlencoded"},
    )
    try:
        with urllib.request.urlopen(request, timeout=30) as response:
            return json.load(response)["access_token"]
    except urllib.error.HTTPError as error:  # pragma: no cover - network path
        raise SystemExit(
            f"Could not mint an access token (HTTP {error.code}). "
            "Check that the key is active and the account still exists."
        ) from None


def http_fetch(token: str) -> Callable[[str], tuple[int, Any]]:
    """A GET helper returning (status, parsed-json-or-None)."""

    def fetch(url: str) -> tuple[int, Any]:
        request = urllib.request.Request(
            url, headers={"Authorization": f"Bearer {token}"}
        )
        try:
            with urllib.request.urlopen(request, timeout=30) as response:
                return response.status, json.load(response)
        except urllib.error.HTTPError as error:
            try:
                payload = json.load(error)
            except Exception:
                payload = None
            return error.code, payload
        except Exception:
            return 0, None

    return fetch


def _error_message(payload: Any) -> str:
    if isinstance(payload, dict):
        error = payload.get("error")
        if isinstance(error, dict):
            return str(error.get("message", ""))[:160]
    return ""


# --------------------------------------------------------------------------- #
# Assessment
# --------------------------------------------------------------------------- #
def _apply_profile(result: Assessment, blocking_names: frozenset[str] | None) -> Assessment:
    """Downgrade checks outside the profile's blocking set to advisory."""
    if blocking_names is not None:
        for check in result.checks:
            check.blocking = check.name in blocking_names
    return result


def assess(
    project_id: str,
    fetch: Callable[[str], tuple[int, Any]],
    *,
    package_name: str = EXPECTED_PACKAGE,
    profile: str = "full",
) -> Assessment:
    """Probe a project for everything the GaGa release build needs.

    ``profile="full"`` treats every check as blocking. ``profile="spark"``
    downgrades the billing-gated products (Firestore, Realtime Database,
    Storage, Auth, OAuth) to advisory, because the shipped build does not use
    them and a free-plan project can never provision them.
    """
    if profile not in PROFILES:
        raise ValueError(f"Unknown profile {profile!r}; expected one of {PROFILES}")
    blocking_names = SPARK_BLOCKING_CHECKS if profile == "spark" else None
    result = Assessment(project_id=project_id, profile=profile)

    # 1. Firebase project itself.
    status, payload = fetch(f"https://firebase.googleapis.com/v1beta1/projects/{project_id}")
    result.checks.append(
        Check(
            "firebase_project",
            status == 200,
            "active" if status == 200 else f"HTTP {status}: {_error_message(payload)}",
        )
    )
    if status != 200:
        return _apply_profile(result, blocking_names)

    # 2. Registered Android app for our package.
    status, payload = fetch(
        f"https://firebase.googleapis.com/v1beta1/projects/{project_id}/androidApps"
    )
    apps = (payload or {}).get("apps", []) if status == 200 else []
    match = [a for a in apps if a.get("packageName") == package_name]
    result.checks.append(
        Check(
            "android_app",
            bool(match),
            match[0].get("appId", "") if match else f"no app registered for {package_name}",
        )
    )
    app_id = match[0].get("appId", "") if match else ""

    # 3. SHA-1 certificates -> Google Sign-In OAuth clients.
    if app_id:
        status, payload = fetch(
            f"https://firebase.googleapis.com/v1beta1/projects/{project_id}"
            f"/androidApps/{app_id}/sha"
        )
        certs = (payload or {}).get("certificates", []) if status == 200 else []
        sha1 = [c for c in certs if c.get("certType") == "SHA_1"]
        result.checks.append(
            Check(
                "signing_certificates",
                bool(sha1),
                f"{len(sha1)} SHA-1 fingerprint(s) registered",
            )
        )

    # 4. Firestore database.
    status, payload = fetch(
        f"https://firestore.googleapis.com/v1/projects/{project_id}/databases"
    )
    databases = (payload or {}).get("databases", []) if status == 200 else []
    result.checks.append(
        Check(
            "firestore",
            bool(databases),
            f"{len(databases)} database(s)"
            if databases
            else f"HTTP {status}: {_error_message(payload) or 'no database'}",
        )
    )

    # 5. Realtime Database instance -> firebase_database_url.
    status, payload = fetch(
        f"https://firebasedatabase.googleapis.com/v1beta/projects/{project_id}"
        "/locations/-/instances"
    )
    instances = (payload or {}).get("instances", []) if status == 200 else []
    result.checks.append(
        Check(
            "realtime_database",
            bool(instances),
            instances[0].get("databaseUrl", "") if instances
            else f"HTTP {status}: {_error_message(payload) or 'no instance'}",
        )
    )

    # 6. Cloud Storage bucket. Firebase Storage requires a billing account.
    status, payload = fetch(
        f"https://storage.googleapis.com/storage/v1/b?project={project_id}"
    )
    buckets = (payload or {}).get("items", []) if status == 200 else []
    result.checks.append(
        Check(
            "storage_bucket",
            bool(buckets),
            ", ".join(b.get("name", "") for b in buckets) if buckets
            else f"HTTP {status}: {_error_message(payload) or 'no bucket (billing required)'}",
        )
    )

    # 7. Identity Platform / Firebase Auth configuration.
    status, payload = fetch(
        f"https://identitytoolkit.googleapis.com/admin/v2/projects/{project_id}/config"
    )
    result.checks.append(
        Check(
            "firebase_auth",
            status == 200,
            "configured" if status == 200
            else f"HTTP {status}: {_error_message(payload) or 'not initialised'}",
        )
    )

    # 8. The downloaded config must carry a web OAuth client (client_type 3),
    #    which is what `default_web_client_id` resolves to for Google Sign-In.
    status, payload = fetch(
        f"https://firebase.googleapis.com/v1beta1/projects/{project_id}"
        f"/androidApps/{app_id}/config"
    ) if app_id else (0, None)
    oauth_clients: list[dict[str, Any]] = []
    if status == 200 and isinstance(payload, dict) and payload.get("configFileContents"):
        try:
            config = json.loads(base64.b64decode(payload["configFileContents"]))
            for client in config.get("client", []):
                oauth_clients.extend(client.get("oauth_client", []))
        except Exception:
            pass
    web_clients = [c for c in oauth_clients if c.get("client_type") == 3]
    result.checks.append(
        Check(
            "oauth_web_client",
            bool(web_clients),
            web_clients[0].get("client_id", "") if web_clients
            else "no client_type 3 entry; Google Sign-In cannot resolve a client id",
        )
    )

    return _apply_profile(result, blocking_names)


# --------------------------------------------------------------------------- #
# Generation
# --------------------------------------------------------------------------- #
def build_firebase_block(
    google_services: dict[str, Any],
    assessment: Assessment,
    *,
    package_name: str = EXPECTED_PACKAGE,
    database_url: str | None = None,
    oauth_client_id: str | None = None,
    required_fields: tuple[str, ...] = REQUIRED_FIELDS,
) -> dict[str, Any]:
    """Emit the ``firebase`` object for ci/backend-public.json.

    Refuses to emit when the assessment has blocking problems, so a
    half-provisioned project can never be committed as the production target.
    """
    if not assessment.ready:
        details = "; ".join(f"{c.name}: {c.detail}" for c in assessment.blockers)
        raise ValueError(f"Project is not ready for a production switch. {details}")

    info = google_services.get("project_info", {})
    clients = [
        c
        for c in google_services.get("client", [])
        if c.get("client_info", {})
        .get("android_client_info", {})
        .get("package_name")
        == package_name
    ]
    if len(clients) != 1:
        raise ValueError(
            f"Expected exactly one client for {package_name}, found {len(clients)}"
        )
    client = clients[0]
    api_keys = [k.get("current_key") for k in client.get("api_key", []) if k.get("current_key")]
    if not api_keys:
        raise ValueError("google-services.json has no API key for the release package")

    if info.get("project_id") != assessment.project_id:
        raise ValueError(
            f"google-services.json is for {info.get('project_id')!r}, "
            f"assessment was for {assessment.project_id!r}"
        )

    android_clients = [
        {
            "client_id": entry["client_id"],
            "certificate_hash": entry["android_info"]["certificate_hash"],
        }
        for entry in client.get("oauth_client", [])
        if entry.get("client_type") == 1 and entry.get("android_info")
    ]
    web = oauth_client_id or next(
        (
            entry.get("client_id")
            for entry in client.get("oauth_client", [])
            if entry.get("client_type") == 3
        ),
        None,
    )

    block = {
        "google_app_id": client["client_info"]["mobilesdk_app_id"],
        "google_api_key": api_keys[0],
        "project_id": info["project_id"],
        "gcm_defaultSenderId": info["project_number"],
        "google_storage_bucket": info.get("storage_bucket", ""),
        "firebase_database_url": database_url or info.get("firebase_url", ""),
        "oauth_client_id": web or "",
        "android_oauth_clients": android_clients,
        "pending_android_oauth_clients": [],
    }

    missing = [field_name for field_name in required_fields if not block.get(field_name)]
    if missing:
        raise ValueError(
            "Generated block is missing required field(s): " + ", ".join(missing)
        )
    return block


def replace_firebase_block(public_config: dict[str, Any], block: dict[str, Any]) -> dict[str, Any]:
    """Return a copy of backend-public.json with only the firebase block swapped."""
    updated = json.loads(json.dumps(public_config))
    updated["firebase"] = block
    return updated


# --------------------------------------------------------------------------- #
# CLI
# --------------------------------------------------------------------------- #
def _load(path: Path) -> dict[str, Any]:
    return json.loads(path.read_text(encoding="utf-8"))


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("command", choices=("assess", "generate"))
    parser.add_argument("--credentials", required=True, type=Path)
    parser.add_argument("--google-services", type=Path)
    parser.add_argument("--out", type=Path)
    parser.add_argument(
        "--profile",
        choices=PROFILES,
        default="full",
        help="'spark' treats billing-gated products as advisory (free plan)",
    )
    args = parser.parse_args(argv)

    credentials = _load(args.credentials)
    project_id = credentials.get("project_id", "")
    if not project_id:
        parser.error("credentials file has no project_id")

    token = service_account_token(credentials)
    assessment = assess(project_id, http_fetch(token), profile=args.profile)
    print(assessment.report())

    if args.command == "assess":
        return 0 if assessment.ready else 1

    if not args.google_services:
        parser.error("generate requires --google-services")
    try:
        required = SPARK_REQUIRED_FIELDS if args.profile == "spark" else REQUIRED_FIELDS
        block = build_firebase_block(
            _load(args.google_services), assessment, required_fields=required
        )
    except ValueError as error:
        print(f"\nRefusing to generate: {error}", file=sys.stderr)
        return 1

    rendered = json.dumps(block, indent=2) + "\n"
    if args.out:
        args.out.write_text(rendered, encoding="utf-8")
        print(f"\nWrote {args.out}")
    else:
        print("\n" + rendered)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
