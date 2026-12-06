"""Tests for the Play Integrity pin guard."""

from __future__ import annotations

import tempfile
import unittest
from pathlib import Path

import check_integrity_pins as guard

DIGEST = "89194484e993214024c86af422c97153abc475d768b81c11b1e2ffcaca015b40"
RETIRED = "dd6b6f16" + "0" * 56

INTEGRITY = f"""
export const PACKAGE_NAME = "gagachat.app";
export const PINNED_CERTIFICATE_SHA256 = ["{DIGEST}"];
export const MIN_VERSION_CODE = 82;
"""

SIGNING = '{"package": "gagachat.app", "alias": "gaga-release", "sha256": "%s"}' % DIGEST

GRADLE = """
android {
    defaultConfig {
        applicationId = "gagachat.app"
        versionCode = 82
        versionName = "2.9.0"
    }
}
"""

SQL = """
alter table public.play_integrity_challenges enable row level security;
revoke all on public.play_integrity_verdicts from anon, authenticated;
"""


class IntegrityPinGuardTest(unittest.TestCase):
    def build(self, *, integrity=INTEGRITY, signing=SIGNING, gradle=GRADLE, sql=SQL):
        root = Path(tempfile.mkdtemp())
        (root / "supabase/functions/play-integrity").mkdir(parents=True)
        (root / "supabase/migrations").mkdir(parents=True)
        (root / "android-native/app").mkdir(parents=True)
        (root / "android-native/ci").mkdir(parents=True)
        (root / guard.INTEGRITY_MJS).write_text(integrity)
        (root / guard.SIGNING_PIN).write_text(signing)
        (root / guard.APP_GRADLE).write_text(gradle)
        (root / "supabase/migrations/20261204000400_play_integrity.sql").write_text(sql)
        return root

    def test_matching_pins_pass(self):
        self.assertEqual([], guard.validate(self.build()))

    def test_rotated_keystore_without_updated_pin_fails(self):
        """The exact mistake this guard exists for: sign with a new key, forget the pin."""
        signing = '{"package": "gagachat.app", "sha256": "%s"}' % RETIRED
        problems = guard.validate(self.build(signing=signing))
        self.assertTrue(any("does not include the shipping certificate" in p for p in problems))

    def test_pin_pointing_at_a_retired_key_fails(self):
        integrity = INTEGRITY.replace(DIGEST, RETIRED)
        problems = guard.validate(self.build(integrity=integrity))
        self.assertTrue(any("does not include the shipping certificate" in p for p in problems))

    def test_minimum_version_above_shipping_version_fails(self):
        """A minimum of 83 against a shipping 82 denies the build it ships with."""
        integrity = INTEGRITY.replace("MIN_VERSION_CODE = 82", "MIN_VERSION_CODE = 83")
        problems = guard.validate(self.build(integrity=integrity))
        self.assertTrue(any("above the shipping versionCode" in p for p in problems))

    def test_minimum_version_below_shipping_version_is_allowed(self):
        """Older minimums are legitimate: 2.9.1 (83) still accepts 2.9.0 clients."""
        gradle = GRADLE.replace("versionCode = 82", "versionCode = 83")
        self.assertEqual([], guard.validate(self.build(gradle=gradle)))

    def test_package_name_must_match_signing_pin(self):
        integrity = INTEGRITY.replace('"gagachat.app"', '"com.example.clone"')
        problems = guard.validate(self.build(integrity=integrity))
        self.assertTrue(any("PACKAGE_NAME" in p for p in problems))

    def test_application_id_must_match_verifier(self):
        gradle = GRADLE.replace('applicationId = "gagachat.app"', 'applicationId = "com.example.clone"')
        problems = guard.validate(self.build(gradle=gradle))
        self.assertTrue(any("applicationId" in p for p in problems))

    def test_missing_migration_fails(self):
        root = self.build()
        (root / "supabase/migrations/20261204000400_play_integrity.sql").unlink()
        problems = guard.validate(root)
        self.assertTrue(any("no play_integrity migration" in p for p in problems))

    def test_migration_without_rls_or_revoke_fails(self):
        problems = guard.validate(self.build(sql="create table public.x (id int);"))
        self.assertTrue(any("row level security" in p for p in problems))
        self.assertTrue(any("revoke anon/authenticated" in p for p in problems))

    def test_missing_verifier_module_fails_closed(self):
        root = self.build()
        (root / guard.INTEGRITY_MJS).unlink()
        self.assertTrue(guard.validate(root))

    def test_malformed_pin_file_fails_closed(self):
        problems = guard.validate(self.build(signing="not json"))
        self.assertTrue(any("not valid JSON" in p for p in problems))


if __name__ == "__main__":
    unittest.main()
