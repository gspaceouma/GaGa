"""Tests for the Settings Truth guard (issue #205)."""

from __future__ import annotations

import tempfile
import unittest
from pathlib import Path

import check_settings_truth as guard

REGISTRY = """
object SettingsEffects {
    val all: List<SettingsEffect> = listOf(
        SettingsEffect(
            key = "chats.enterToSend",
            status = SettingsStatus.LIVE,
            consumer = "ChatViewModel.enterToSend",
        ),
        SettingsEffect(
            key = "ai.enabled",
            status = SettingsStatus.PLANNED,
            consumer = "No production consumer yet",
        ),
    )
}
"""

COMPONENTS = "if (key != null && !SettingsEffects.isLive(key)) { ComingSoonRow() }"
VIEWMODEL = "if (!SettingsEffects.isLive(key)) { return }"


class SettingsTruthTest(unittest.TestCase):
    def make_root(self, screens: str, registry: str = REGISTRY) -> Path:
        root = Path(tempfile.mkdtemp())
        (root / guard.REGISTRY_REL).parent.mkdir(parents=True)
        (root / guard.REGISTRY_REL).write_text(registry)
        (root / guard.COMPONENTS_REL).parent.mkdir(parents=True, exist_ok=True)
        (root / guard.COMPONENTS_REL).write_text(COMPONENTS)
        (root / guard.VIEWMODEL_REL).write_text(VIEWMODEL)
        (root / "android-native/feature/settings/src/main/kotlin/app/gagachat/feature/settings/presentation/SettingsCenterScreens.kt").write_text(screens)
        consumer = root / "android-native/feature/chat/src/main/kotlin/ChatViewModel.kt"
        consumer.parent.mkdir(parents=True)
        consumer.write_text("val enterToSend = settingsCenter.enterToSend")
        return root

    def test_parses_registry(self):
        effects = guard.parse_registry(REGISTRY)
        self.assertEqual(effects["chats.enterToSend"].status, "LIVE")
        self.assertEqual(effects["ai.enabled"].status, "PLANNED")

    def test_live_key_with_consumer_and_key_arg_passes(self):
        screens = 'ToggleRow("Enter to send", s.toggle("chats.enterToSend", true), { vm.setToggle("chats.enterToSend", it) }, key = "chats.enterToSend")'
        self.assertEqual(guard.validate(self.make_root(screens)), [])

    def test_unregistered_key_fails(self):
        screens = 'ToggleRow("Mystery", s.toggle("mystery.key", false), { vm.setToggle("mystery.key", it) }, key = "mystery.key")'
        problems = guard.validate(self.make_root(screens))
        self.assertTrue(any("unregistered setting key" in p for p in problems))

    def test_planned_key_without_key_arg_fails(self):
        screens = 'ToggleRow("AI", s.toggle("ai.enabled", false), { vm.setToggle("ai.enabled", it) })'
        problems = guard.validate(self.make_root(screens))
        self.assertTrue(any("without key" in p for p in problems))

    def test_live_key_with_missing_consumer_fails(self):
        registry = REGISTRY.replace("ChatViewModel.enterToSend", "GhostConsumer.neverWritten")
        screens = 'ToggleRow("Enter", s.toggle("chats.enterToSend", true), { vm.setToggle("chats.enterToSend", it) }, key = "chats.enterToSend")'
        problems = guard.validate(self.make_root(screens, registry))
        self.assertTrue(any("was not found" in p for p in problems))

    def test_literal_write_action_does_not_need_key_arg(self):
        screens = 'ActionRow("Stop sharing", "x") { vm.setToggle("chats.enterToSend", false) }'
        self.assertEqual(guard.validate(self.make_root(screens)), [])

    def test_literal_write_action_still_needs_registration(self):
        screens = 'ActionRow("Stop sharing", "x") { vm.setToggle("ghost.action", false) }'
        problems = guard.validate(self.make_root(screens))
        self.assertTrue(any("unregistered setting key" in p for p in problems))

    def test_fake_clear_value_action_fails(self):
        screens = 'ActionRow("Back up", "x") { vm.clearValue("backup.lastManual") }'
        problems = guard.validate(self.make_root(screens))
        self.assertTrue(any("fakes work" in p for p in problems))


if __name__ == "__main__":
    unittest.main()
