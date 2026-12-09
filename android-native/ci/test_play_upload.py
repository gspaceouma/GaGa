"""Unit tests for the Google Play upload helper (ci/play_upload.py).

Only the pure, credential-free surface is exercised: the release body Play
receives, the track wrapper, version parsing and the error translator. The
network path is covered by ``verify_play_upload.py``'s own tests plus the manual
``publish-to-play.yml`` dispatch, because it cannot be faked without inventing a
Play API that does not exist.
"""

from __future__ import annotations

import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))

import play_upload  # noqa: E402


class BuildReleaseTests(unittest.TestCase):
    def test_internal_draft_release_has_no_fraction(self) -> None:
        release = play_upload.build_release("2.13.0", 93, "draft", "internal")
        self.assertEqual(release["name"], "2.13.0 (93)")
        self.assertEqual(release["versionCodes"], ["93"])
        self.assertEqual(release["status"], "draft")
        self.assertNotIn("userFraction", release)

    def test_full_production_rollout_is_completed_without_fraction(self) -> None:
        release = play_upload.build_release("2.13.0", 93, "completed", "production", 100.0)
        self.assertEqual(release["status"], "completed")
        self.assertNotIn("userFraction", release)

    def test_partial_production_rollout_is_forced_to_in_progress(self) -> None:
        release = play_upload.build_release("2.13.0", 93, "completed", "production", 20.0)
        self.assertEqual(release["status"], "inProgress")
        self.assertEqual(release["userFraction"], 0.2)

    def test_partial_rollout_on_a_non_production_track_is_ignored(self) -> None:
        release = play_upload.build_release("2.13.0", 93, "completed", "beta", 20.0)
        self.assertEqual(release["status"], "completed")
        self.assertNotIn("userFraction", release)

    def test_draft_never_carries_a_fraction_even_on_production(self) -> None:
        release = play_upload.build_release("2.13.0", 93, "draft", "production", 20.0)
        self.assertEqual(release["status"], "draft")
        self.assertNotIn("userFraction", release)

    def test_unknown_status_or_track_is_refused(self) -> None:
        for status in ("published", "", "COMPLETED"):
            with self.subTest(status=status), self.assertRaises(play_upload.PlayUploadError):
                play_upload.build_release("2.13.0", 93, status, "internal")
        for track in ("stable", "PRODUCTION", ""):
            with self.subTest(track=track), self.assertRaises(play_upload.PlayUploadError):
                play_upload.build_release("2.13.0", 93, "draft", track)

    def test_rollout_bounds_are_enforced(self) -> None:
        for rollout in (0.0, -5.0, 100.1, 1000.0):
            with self.subTest(rollout=rollout), self.assertRaises(play_upload.PlayUploadError):
                play_upload.build_release("2.13.0", 93, "completed", "production", rollout)

    def test_version_code_is_sent_as_a_string(self) -> None:
        release = play_upload.build_release("2.13.0", 93, "draft", "internal")
        self.assertIsInstance(release["versionCodes"][0], str)


class TrackBodyTests(unittest.TestCase):
    def test_track_body_wraps_a_single_release(self) -> None:
        release = play_upload.build_release("2.13.0", 93, "draft", "internal")
        body = play_upload.build_track_body(release)
        self.assertEqual(body, {"releases": [release]})


class ReadVersionTests(unittest.TestCase):
    def test_reads_version_name_and_code(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            gradle = pathlib.Path(tmp) / "build.gradle.kts"
            gradle.write_text(
                'android {\n  defaultConfig {\n    versionCode = 93\n    versionName = "2.13.0"\n  }\n}\n',
                encoding="utf-8",
            )
            self.assertEqual(play_upload.read_version_from_gradle(gradle), ("2.13.0", 93))

    def test_missing_version_is_an_actionable_error(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            gradle = pathlib.Path(tmp) / "build.gradle.kts"
            gradle.write_text("android { }\n", encoding="utf-8")
            with self.assertRaises(play_upload.PlayUploadError):
                play_upload.read_version_from_gradle(gradle)


class ErrorTranslationTests(unittest.TestCase):
    class _FakeError(Exception):
        def __init__(self, status: int) -> None:
            super().__init__(f"HTTP {status}")
            self.resp = type("Resp", (), {"status": status})()

    def test_403_names_both_required_grants(self) -> None:
        message = play_upload.explain_error(self._FakeError(403))
        self.assertIn("403", message)
        self.assertIn("Release manager", message)
        self.assertIn("Users and permissions", message)

    def test_401_points_at_the_key(self) -> None:
        message = play_upload.explain_error(self._FakeError(401))
        self.assertIn("GAGA_PLAY_SERVICE_ACCOUNT_JSON", message)

    def test_404_points_at_the_missing_app_record(self) -> None:
        message = play_upload.explain_error(self._FakeError(404))
        self.assertIn("Play Console", message)

    def test_400_mentions_version_code_and_upload_key(self) -> None:
        message = play_upload.explain_error(self._FakeError(400))
        self.assertIn("versionCode", message)
        self.assertIn("upload key", message)


class CredentialLoadingTests(unittest.TestCase):
    def test_missing_secret_is_reported(self) -> None:
        import os

        previous = os.environ.pop("GAGA_PLAY_SERVICE_ACCOUNT_JSON", None)
        try:
            with self.assertRaises(play_upload.PlayUploadError) as caught:
                play_upload.load_credentials()
            self.assertIn("GAGA_PLAY_SERVICE_ACCOUNT_JSON", str(caught.exception))
        finally:
            if previous is not None:
                os.environ["GAGA_PLAY_SERVICE_ACCOUNT_JSON"] = previous

    def test_non_service_account_key_is_rejected(self) -> None:
        import os

        previous = os.environ.get("GAGA_PLAY_SERVICE_ACCOUNT_JSON")
        os.environ["GAGA_PLAY_SERVICE_ACCOUNT_JSON"] = '{"type": "authorized_user"}'
        try:
            with self.assertRaises(play_upload.PlayUploadError) as caught:
                play_upload.load_credentials()
            self.assertIn("service-account", str(caught.exception))
        finally:
            if previous is None:
                os.environ.pop("GAGA_PLAY_SERVICE_ACCOUNT_JSON", None)
            else:
                os.environ["GAGA_PLAY_SERVICE_ACCOUNT_JSON"] = previous

    def test_malformed_json_is_rejected(self) -> None:
        import os

        previous = os.environ.get("GAGA_PLAY_SERVICE_ACCOUNT_JSON")
        os.environ["GAGA_PLAY_SERVICE_ACCOUNT_JSON"] = "{not json"
        try:
            with self.assertRaises(play_upload.PlayUploadError):
                play_upload.load_credentials()
        finally:
            if previous is None:
                os.environ.pop("GAGA_PLAY_SERVICE_ACCOUNT_JSON", None)
            else:
                os.environ["GAGA_PLAY_SERVICE_ACCOUNT_JSON"] = previous


if __name__ == "__main__":
    unittest.main()
