"""Unit tests for the Firebase project readiness gate.

These run without network access or credentials: every probe is answered by an
injected fake ``fetch`` so the gate's decisions are deterministic.
"""
from __future__ import annotations

import base64
import json
import unittest

import firebase_project_migration as migration

PROJECT = "new-project"
APP_ID = "1:123456789:android:abcdef1234567890"
PACKAGE = "gagachat.app"


def _config_file(oauth_clients: list[dict]) -> str:
    """Build the base64 payload the Firebase config endpoint returns."""
    payload = {
        "project_info": {"project_id": PROJECT, "project_number": "123456789"},
        "client": [{"oauth_client": oauth_clients}],
    }
    return base64.b64encode(json.dumps(payload).encode()).decode()


WEB_CLIENT = {"client_type": 3, "client_id": "123456789-abc.apps.googleusercontent.com"}
ANDROID_CLIENT = {
    "client_type": 1,
    "client_id": "123456789-and.apps.googleusercontent.com",
    "android_info": {"package_name": PACKAGE, "certificate_hash": "a" * 40},
}


def healthy_fetch(url: str) -> tuple[int, object]:
    """Answer every endpoint the way a fully provisioned project would."""
    if url.endswith(f"/projects/{PROJECT}"):
        return 200, {"projectId": PROJECT, "state": "ACTIVE"}
    if url.endswith("/androidApps"):
        return 200, {"apps": [{"packageName": PACKAGE, "appId": APP_ID}]}
    if url.endswith(f"/androidApps/{APP_ID}/sha"):
        return 200, {"certificates": [{"certType": "SHA_1", "sha1Hash": "a" * 40}]}
    if url.endswith("/databases"):
        return 200, {"databases": [{"name": "projects/p/databases/(default)"}]}
    if url.endswith("/locations/-/instances"):
        return 200, {"instances": [{"databaseUrl": f"https://{PROJECT}-default-rtdb.firebaseio.com"}]}
    if "/storage/v1/b" in url:
        return 200, {"items": [{"name": f"{PROJECT}.firebasestorage.app"}]}
    if url.endswith("/config") and "identitytoolkit" in url:
        return 200, {"signIn": {"email": {"enabled": True}}}
    if url.endswith(f"/androidApps/{APP_ID}/config"):
        return 200, {"configFileContents": _config_file([WEB_CLIENT, ANDROID_CLIENT])}
    return 404, {"error": {"message": "not found"}}


def google_services(project_id: str = PROJECT) -> dict:
    return {
        "project_info": {
            "project_number": "123456789",
            "project_id": project_id,
            "storage_bucket": f"{project_id}.firebasestorage.app",
        },
        "client": [
            {
                "client_info": {
                    "mobilesdk_app_id": APP_ID,
                    "android_client_info": {"package_name": PACKAGE},
                },
                "oauth_client": [WEB_CLIENT, ANDROID_CLIENT],
                "api_key": [{"current_key": "AIzaSyTestKey"}],
            }
        ],
    }


def ready_assessment() -> migration.Assessment:
    return migration.assess(PROJECT, healthy_fetch)


class AssessTest(unittest.TestCase):
    def test_fully_provisioned_project_is_ready(self) -> None:
        result = ready_assessment()
        self.assertTrue(result.ready, result.report())
        self.assertEqual(result.blockers, [])
        names = [check.name for check in result.checks]
        self.assertEqual(
            names,
            [
                "firebase_project",
                "android_app",
                "signing_certificates",
                "firestore",
                "realtime_database",
                "storage_bucket",
                "firebase_auth",
                "oauth_web_client",
            ],
        )

    def test_unprovisioned_project_reports_every_gap(self) -> None:
        def bare(url: str) -> tuple[int, object]:
            if url.endswith(f"/projects/{PROJECT}"):
                return 200, {"projectId": PROJECT}
            if url.endswith("/androidApps"):
                return 200, {"apps": [{"packageName": PACKAGE, "appId": APP_ID}]}
            return 403, {"error": {"message": "API has not been used in project"}}

        result = migration.assess(PROJECT, bare)
        self.assertFalse(result.ready)
        self.assertEqual(
            {check.name for check in result.blockers},
            {
                "signing_certificates",
                "firestore",
                "realtime_database",
                "storage_bucket",
                "firebase_auth",
                "oauth_web_client",
            },
        )

    def test_missing_project_stops_after_first_check(self) -> None:
        result = migration.assess(PROJECT, lambda url: (403, {"error": {"message": "denied"}}))
        self.assertFalse(result.ready)
        self.assertEqual(len(result.checks), 1)
        self.assertEqual(result.blockers[0].name, "firebase_project")

    def test_report_marks_blockers(self) -> None:
        result = migration.assess(PROJECT, lambda url: (403, {"error": {"message": "denied"}}))
        report = result.report()
        self.assertIn("NOT READY", report)
        self.assertIn("[FAIL] firebase_project", report)


class GenerateTest(unittest.TestCase):
    def test_emits_every_field_prepare_py_requires(self) -> None:
        block = migration.build_firebase_block(
            google_services(),
            ready_assessment(),
            database_url=f"https://{PROJECT}-default-rtdb.firebaseio.com",
        )
        for field_name in migration.REQUIRED_FIELDS:
            self.assertTrue(block[field_name], field_name)
        self.assertEqual(block["project_id"], PROJECT)
        self.assertEqual(block["gcm_defaultSenderId"], "123456789")
        self.assertEqual(block["oauth_client_id"], WEB_CLIENT["client_id"])
        self.assertEqual(
            block["android_oauth_clients"],
            [{"client_id": ANDROID_CLIENT["client_id"], "certificate_hash": "a" * 40}],
        )

    def test_refuses_when_project_is_not_ready(self) -> None:
        not_ready = migration.assess(PROJECT, lambda url: (403, {"error": {"message": "denied"}}))
        with self.assertRaises(ValueError) as caught:
            migration.build_firebase_block(google_services(), not_ready)
        self.assertIn("not ready", str(caught.exception))

    def test_refuses_mismatched_google_services_file(self) -> None:
        with self.assertRaises(ValueError) as caught:
            migration.build_firebase_block(google_services("other-project"), ready_assessment())
        self.assertIn("other-project", str(caught.exception))

    def test_refuses_when_database_url_cannot_be_derived(self) -> None:
        with self.assertRaises(ValueError) as caught:
            migration.build_firebase_block(google_services(), ready_assessment())
        self.assertIn("firebase_database_url", str(caught.exception))

    def test_explicit_overrides_win(self) -> None:
        block = migration.build_firebase_block(
            google_services(),
            ready_assessment(),
            database_url="https://override.firebaseio.com",
            oauth_client_id="override.apps.googleusercontent.com",
        )
        self.assertEqual(block["firebase_database_url"], "https://override.firebaseio.com")
        self.assertEqual(block["oauth_client_id"], "override.apps.googleusercontent.com")

    def test_refuses_when_package_client_is_absent(self) -> None:
        config = google_services()
        config["client"][0]["client_info"]["android_client_info"]["package_name"] = "other.app"
        with self.assertRaises(ValueError) as caught:
            migration.build_firebase_block(
                config,
                ready_assessment(),
                database_url="https://x.firebaseio.com",
            )
        self.assertIn("Expected exactly one client", str(caught.exception))


class SparkProfileTest(unittest.TestCase):
    """The free plan cannot provision billing-gated products.

    A build that only uses FCM and Crashlytics must not be blocked by the
    absence of Firestore, Realtime Database, Storage, Auth or an OAuth client.
    """

    def bare_fetch(self, url: str) -> tuple[int, object]:
        if url.endswith(f"/projects/{PROJECT}"):
            return 200, {"projectId": PROJECT}
        if url.endswith("/androidApps"):
            return 200, {"apps": [{"packageName": PACKAGE, "appId": APP_ID}]}
        if url.endswith(f"/androidApps/{APP_ID}/sha"):
            return 200, {"certificates": [{"certType": "SHA_1", "sha1Hash": "a" * 40}]}
        return 403, {"error": {"message": "API has not been used in project"}}

    def test_spark_profile_is_ready_without_billing_gated_products(self) -> None:
        result = migration.assess(PROJECT, self.bare_fetch, profile="spark")
        self.assertTrue(result.ready, result.report())
        self.assertEqual(result.blockers, [])
        # The gaps must still be visible, just not fatal.
        advisory = {c.name for c in result.checks if not c.blocking}
        self.assertEqual(
            advisory,
            {"firestore", "realtime_database", "storage_bucket", "firebase_auth", "oauth_web_client"},
        )
        self.assertIn("[WARN] firestore", result.report())

    def test_spark_profile_still_blocks_on_missing_signing_certificates(self) -> None:
        def no_certs(url: str) -> tuple[int, object]:
            if url.endswith(f"/androidApps/{APP_ID}/sha"):
                return 200, {"certificates": []}
            return self.bare_fetch(url)

        result = migration.assess(PROJECT, no_certs, profile="spark")
        self.assertFalse(result.ready)
        self.assertEqual([c.name for c in result.blockers], ["signing_certificates"])

    def test_spark_profile_still_blocks_on_a_missing_android_app(self) -> None:
        def no_app(url: str) -> tuple[int, object]:
            if url.endswith("/androidApps"):
                return 200, {"apps": []}
            return self.bare_fetch(url)

        result = migration.assess(PROJECT, no_app, profile="spark")
        self.assertFalse(result.ready)
        self.assertIn("android_app", {c.name for c in result.blockers})

    def test_spark_generation_omits_billing_gated_fields(self) -> None:
        # The console download for a project without Identity Platform carries
        # an empty oauth_client list, so mirror that here.
        config = google_services()
        config["client"][0]["oauth_client"] = []
        block = migration.build_firebase_block(
            config,
            migration.assess(PROJECT, self.bare_fetch, profile="spark"),
            required_fields=migration.SPARK_REQUIRED_FIELDS,
        )
        for field_name in migration.SPARK_REQUIRED_FIELDS:
            self.assertTrue(block[field_name], field_name)
        self.assertEqual(block["firebase_database_url"], "")
        self.assertEqual(block["oauth_client_id"], "")
        self.assertEqual(block["android_oauth_clients"], [])

    def test_full_profile_still_requires_billing_gated_fields(self) -> None:
        block = migration.build_firebase_block(
            google_services(),
            ready_assessment(),
            database_url="https://x.firebaseio.com",
            oauth_client_id="x.apps.googleusercontent.com",
        )
        self.assertTrue(block["firebase_database_url"])

    def test_unknown_profile_is_rejected(self) -> None:
        with self.assertRaises(ValueError):
            migration.assess(PROJECT, healthy_fetch, profile="enterprise")


class ReplaceTest(unittest.TestCase):
    def test_only_the_firebase_block_changes(self) -> None:
        original = {
            "supabase_url": "https://example.supabase.co",
            "firebase": {"project_id": "old"},
        }
        block = {"project_id": "new"}
        updated = migration.replace_firebase_block(original, block)
        self.assertEqual(updated["firebase"], block)
        self.assertEqual(updated["supabase_url"], original["supabase_url"])
        # The input must not be mutated in place.
        self.assertEqual(original["firebase"], {"project_id": "old"})


if __name__ == "__main__":
    unittest.main()
