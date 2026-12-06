"""Ensure Google Services includes only approved PUBLIC client config.

The assertions are capability-driven: OAuth certificate checks only run when
`firebase_capabilities.google_sign_in` is true, because a project without
Identity Platform has no OAuth clients to compare against. The secret-leak and
identity checks always run.
"""
from pathlib import Path
import json
import subprocess
import sys
import unittest

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "ci"))
# Run the separate Firebase Firestore rules regression suite as part of
# the already-enabled Android CI public-Firebase-config test gate.
sys.path.insert(0, str(ROOT.parent / "firebase" / "tests"))
from test_firestore_security_rules import FirebaseRulesHardeningTests  # noqa: F401


def setUpModule() -> None:
    """Generate the public Firebase config if the checkout is clean.

    `app/google-services.json` is gitignored and produced by `ci/prepare.py`.
    CI runs prepare first, but a bare `python3 -m unittest discover -s ci` used
    to fail with FileNotFoundError instead of exercising the real assertions.
    Generating it here keeps the gate meaningful and order-independent.
    """
    if not (ROOT / "app/google-services.json").is_file():
        subprocess.run(
            [sys.executable, str(ROOT / "ci/prepare.py")],
            check=True,
            stdout=subprocess.DEVNULL,
        )


def _public() -> dict:
    return json.loads((ROOT / "ci/backend-public.json").read_text())


def _release_client() -> dict:
    clients = json.loads((ROOT / "app/google-services.json").read_text())["client"]
    return next(
        c
        for c in clients
        if c["client_info"]["android_client_info"]["package_name"] == "gagachat.app"
    )


class FirebaseClientConfigTest(unittest.TestCase):
    def test_android_oauth_certificate_matches_public_manifest(self):
        config = _public()
        if not config.get("firebase_capabilities", {}).get("google_sign_in"):
            # No Identity Platform on this project: the release client must not
            # claim OAuth clients it cannot back with a real registration.
            self.assertEqual(_release_client()["oauth_client"], [])
            return
        firebase = config["firebase"]
        registered = {
            (x["client_id"], x["android_info"]["certificate_hash"])
            for x in _release_client()["oauth_client"]
            if x["client_type"] == 1
        }
        expected = {
            (x["client_id"], x["certificate_hash"])
            for x in firebase["android_oauth_clients"]
        }
        self.assertEqual(registered, expected)
        self.assertIn(
            "cd2f9de5f1932c836d79573726e1033de44bedf9",
            {hash for _, hash in registered},
        )
        self.assertIn(
            "10de83966c5e2bcde5d85aec2bec2f8042205cb4",
            {hash for _, hash in registered},
        )

    def test_no_admin_sdk_secrets_in_android_client_config(self):
        root = json.loads((ROOT / "app/google-services.json").read_text())
        raw = json.dumps(root).lower()
        for forbidden in ("private_key", "service_account", "firebase-adminsdk", "-----begin private key-----"):
            self.assertNotIn(forbidden, raw)
        self.assertEqual(
            root["project_info"]["project_id"],
            _public()["firebase"]["project_id"],
        )
        self.assertTrue(any(
            c["client_info"]["android_client_info"]["package_name"] == "gagachat.app.debug"
            for c in root["client"]
        ))

    def test_generated_config_mirrors_the_public_source_of_truth(self):
        """prepare.py must not invent or drop identity fields."""
        firebase = _public()["firebase"]
        project = json.loads((ROOT / "app/google-services.json").read_text())["project_info"]
        self.assertEqual(project["project_id"], firebase["project_id"])
        self.assertEqual(project["project_number"], firebase["gcm_defaultSenderId"])
        self.assertEqual(project["storage_bucket"], firebase["google_storage_bucket"])
        if firebase.get("firebase_database_url"):
            self.assertEqual(project["firebase_url"], firebase["firebase_database_url"])
        else:
            self.assertNotIn("firebase_url", project)


    def test_android_firebase_project_and_hosting_are_both_oumaga_chat_app(self):
        """Hosting was migrated to oumaga-chat-app; the repo must agree."""
        public = _public()
        firebase = public["firebase"]
        self.assertEqual(firebase["project_id"], "oumaga-chat-app")
        self.assertEqual(str(firebase["gcm_defaultSenderId"]), "685284450078")
        self.assertEqual(
            firebase["google_app_id"],
            "1:685284450078:android:5c09355b760faa9fa5730f",
        )

        hosting_project = public.get("firebase_hosting_project")
        self.assertEqual(hosting_project, "oumaga-chat-app")
        root_config = json.loads((ROOT.parent / "firebase.json").read_text())
        hosting_config = json.loads((ROOT.parent / "hosting/firebase.json").read_text())
        firebaserc = json.loads((ROOT.parent / ".firebaserc").read_text())
        self.assertEqual(root_config["hosting"]["site"], hosting_project)
        self.assertEqual(hosting_config["hosting"]["site"], hosting_project)
        self.assertEqual(firebaserc["projects"]["default"], hosting_project)

    def test_migration_keeps_supabase_as_the_app_backend_source(self):
        """Firebase project changes must not silently replace Supabase config."""
        public = _public()
        self.assertEqual(
            public["SUPABASE_URL"],
            "https://fcjgbbmfqdkucfpqjxae.supabase.co",
        )
        self.assertTrue(public["SUPABASE_ANON_KEY"])
        self.assertTrue(public["SUPABASE_REALTIME_ANON_KEY"])


if __name__ == "__main__":
    unittest.main()
