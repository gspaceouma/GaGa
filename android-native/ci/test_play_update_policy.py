"""Release regression: GaGa updates must never install code themselves.

GaGa is now published on Google Play, so the update surface has two channels and
each one has a different correct answer:

* **Play-installed copy** -> open the Play listing. Play re-signs with the
  managed deployment key, so handing this user the website APK would fail with
  "App not installed" and leave them unable to update at all.
* **Direct-download copy** -> open the first-party releases page. That build is
  signed with the upload key, which is the right key for that channel.

What must never change: the app does not download and install APKs itself. It
holds no `REQUEST_INSTALL_PACKAGES` permission and has no in-app installer, so
every update is user-initiated in a store or a browser. These tests pin that.
"""
from pathlib import Path
from xml.etree import ElementTree
import unittest

ROOT = Path(__file__).resolve().parents[1]

SCREEN = (
    ROOT
    / "feature/settings/src/main/kotlin/app/gagachat/feature/settings/presentation/AppUpdateScreen.kt"
)
VIEW_MODEL = (
    ROOT
    / "feature/settings/src/main/kotlin/app/gagachat/feature/settings/presentation/AppUpdateViewModel.kt"
)
REPOSITORY = (
    ROOT / "core/data/src/main/kotlin/app/gagachat/core/data/updates/AppUpdateRepository.kt"
)


class PlayUpdatePolicyTests(unittest.TestCase):
    def test_manifest_does_not_request_install_packages(self):
        manifest = ElementTree.parse(ROOT / "app/src/main/AndroidManifest.xml")
        android = "{http://schemas.android.com/apk/res/android}"
        permissions = {
            element.get(android + "name") for element in manifest.findall("uses-permission")
        }
        self.assertNotIn("android.permission.REQUEST_INSTALL_PACKAGES", permissions)

    def test_screen_never_installs_code_itself(self):
        screen = SCREEN.read_text()
        vm = VIEW_MODEL.read_text()
        for forbidden in (
            "downloadAndInstall",
            "ApkInstaller",
            "AppUpdateDownloader",
            "REQUEST_INSTALL_PACKAGES",
        ):
            self.assertNotIn(forbidden, screen, forbidden)
            self.assertNotIn(forbidden, vm, forbidden)

    def test_screen_delegates_the_destination_to_the_repository(self):
        # The screen must never hardcode a URL: the repository decides per channel
        # and the allow-list lives beside it, so the two cannot drift apart.
        screen = SCREEN.read_text()
        self.assertIn("update.destination", screen)
        self.assertIn("AppUpdateRepository.isAllowedDestination(update.destination)", screen)
        self.assertNotIn("https://play.google.com", screen)
        self.assertNotIn("https://github.com", screen)

    def test_screen_offers_a_channel_appropriate_action(self):
        screen = SCREEN.read_text()
        # Play installs get the listing; direct installs get the download page.
        self.assertIn("Open Google Play", screen)
        self.assertIn("Open official download", screen)
        self.assertIn("GaGaUpdate.CHANNEL_PLAY", screen)

    def test_play_channel_targets_the_play_listing(self):
        repository = REPOSITORY.read_text()
        self.assertIn(
            'PLAY_STORE_URL = "https://play.google.com/store/apps/details?id=gagachat.app"',
            repository,
        )
        # The Play destination must be the listing, not the website APK.
        self.assertIn("private const val PLAY_DESTINATION = PLAY_STORE_URL", repository)
        self.assertNotIn(
            'PLAY_DESTINATION = "https://oumaga-chat-app.web.app/download"',
            repository,
        )

    def test_play_listing_url_is_an_allowed_destination(self):
        # The allow-list is what actually gates the tap, so it must accept the
        # listing URL the repository now hands the screen.
        repository = REPOSITORY.read_text()
        self.assertIn('"https://play.google.com/"', repository)


if __name__ == "__main__":
    unittest.main()
