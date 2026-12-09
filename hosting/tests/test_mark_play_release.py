"""Guard the Play channel writer against downgrades and malformed input."""

import json
import pathlib
import sys
import tempfile

import pytest

ROOT = pathlib.Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "hosting"))

import mark_play_release as mpr  # noqa: E402

BASE_MANIFEST = {
    "packageName": "gagachat.app",
    "latestVersionCode": 93,
    "latestVersionName": "2.13.0",
    "channels": {
        "apk": {
            "versionCode": 93,
            "url": "https://fcjgbbmfqdkucfpqjxae.supabase.co/storage/v1/object/public/"
            "gaga-app-releases/2.13.0/GaGa-2.13.0-release.apk",
            "sha256": "a" * 64,
            "sizeBytes": 52539788,
        },
        "play": {"versionCode": 0, "url": "https://oumaga-chat-app.web.app/download"},
    },
}


def test_build_play_channel_uses_the_canonical_listing_url():
    release = mpr.build_play_channel("2.13.0", 93, "internal", "draft")
    assert release["url"] == "https://play.google.com/store/apps/details?id=gagachat.app"
    assert release["versionCode"] == 93
    assert release["versionName"] == "2.13.0"
    assert release["track"] == "internal"
    assert release["status"] == "draft"
    assert release["updatedAt"].endswith("Z")


def test_build_play_channel_rejects_malformed_versions():
    for version in ("2.13", "v2.13.0", "", "2.13.0-beta", None):
        with pytest.raises(mpr.PlayReleaseError):
            mpr.build_play_channel(version, 93, "internal", "draft")


def test_build_play_channel_rejects_non_positive_version_codes():
    for code in (0, -1, "93", None):
        with pytest.raises(mpr.PlayReleaseError):
            mpr.build_play_channel("2.13.0", code, "internal", "draft")


def test_build_play_channel_rejects_unknown_track_or_status():
    with pytest.raises(mpr.PlayReleaseError):
        mpr.build_play_channel("2.13.0", 93, "stable", "draft")
    with pytest.raises(mpr.PlayReleaseError):
        mpr.build_play_channel("2.13.0", 93, "internal", "published")


def test_apply_preserves_the_apk_channel_untouched():
    release = mpr.build_play_channel("2.13.0", 93, "production", "completed")
    updated = mpr.apply_to_manifest(BASE_MANIFEST, release)
    assert updated["channels"]["apk"] == BASE_MANIFEST["channels"]["apk"]
    assert updated["channels"]["play"] == release
    # The input must not be mutated in place.
    assert BASE_MANIFEST["channels"]["play"]["versionCode"] == 0


def test_apply_refuses_to_move_the_play_channel_backwards():
    manifest = json.loads(json.dumps(BASE_MANIFEST))
    manifest["channels"]["play"] = {"versionCode": 95, "versionName": "2.14.0"}
    release = mpr.build_play_channel("2.13.0", 93, "internal", "draft")
    with pytest.raises(mpr.PlayReleaseError):
        mpr.apply_to_manifest(manifest, release)


def test_apply_allows_a_repeat_of_the_same_version_code():
    manifest = json.loads(json.dumps(BASE_MANIFEST))
    manifest["channels"]["play"] = {"versionCode": 93}
    release = mpr.build_play_channel("2.13.0", 93, "beta", "inProgress")
    updated = mpr.apply_to_manifest(manifest, release)
    assert updated["channels"]["play"]["track"] == "beta"


def test_mark_round_trips_through_disk():
    with tempfile.TemporaryDirectory() as tmp:
        path = pathlib.Path(tmp) / "android.json"
        path.write_text(json.dumps(BASE_MANIFEST), encoding="utf-8")
        release = mpr.build_play_channel("2.13.0", 93, "internal", "draft")
        mpr.mark(path, release)
        written = json.loads(path.read_text(encoding="utf-8"))
        assert written["channels"]["play"]["versionCode"] == 93
        assert written["channels"]["apk"] == BASE_MANIFEST["channels"]["apk"]
        # The file must end with exactly one newline so git diffs stay clean.
        assert path.read_text(encoding="utf-8").endswith("}\n")


def test_mark_refuses_a_foreign_package():
    with tempfile.TemporaryDirectory() as tmp:
        path = pathlib.Path(tmp) / "android.json"
        broken = json.loads(json.dumps(BASE_MANIFEST))
        path.write_text(json.dumps(dict(broken, packageName="other.app")), encoding="utf-8")
        release = mpr.build_play_channel("2.13.0", 93, "internal", "draft")
        with pytest.raises(mpr.PlayReleaseError):
            mpr.mark(path, release)


def test_main_returns_nonzero_on_a_downgrade():
    with tempfile.TemporaryDirectory() as tmp:
        path = pathlib.Path(tmp) / "android.json"
        manifest = json.loads(json.dumps(BASE_MANIFEST))
        manifest["channels"]["play"] = {"versionCode": 99}
        path.write_text(json.dumps(manifest), encoding="utf-8")
        code = mpr.main(
            [
                "--version", "2.13.0",
                "--version-code", "93",
                "--track", "internal",
                "--status", "draft",
                "--manifest", str(path),
            ]
        )
        assert code == 1
