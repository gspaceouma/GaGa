"""Unit tests for the adb UI driver's pure surface.

The device half cannot be exercised without an emulator, so the value of this
suite is to pin the *matching rules*: which node a label resolves to when
several could match. Getting that wrong taps the wrong control and silently
produces a screenshot of the wrong screen.
"""

from __future__ import annotations

import pathlib
import sys
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))

import ui_driver  # noqa: E402

LOGIN_XML = """<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>
<hierarchy rotation="0">
  <node index="0" text="" class="android.widget.FrameLayout" bounds="[0,0][1080,1920]" clickable="false">
    <node index="0" text="Welcome back" class="android.widget.TextView" bounds="[48,400][600,460]" clickable="false"/>
    <node index="0" text="Email address" class="android.widget.EditText" bounds="[48,500][1032,620]" clickable="true"/>
    <node index="0" text="Password" class="android.widget.EditText" bounds="[48,660][1032,780]" clickable="true"/>
    <node index="0" text="Sign in" class="android.widget.Button" bounds="[48,820][1032,920]" clickable="true"/>
    <node index="0" text="" content-desc="Chats" class="android.view.View" bounds="[0,1750][360,1920]" clickable="true"/>
    <node index="0" text="" content-desc="Calls" class="android.view.View" bounds="[360,1750][720,1920]" clickable="true"/>
    <node index="0" text="" content-desc="Me" class="android.view.View" bounds="[720,1750][1080,1920]" clickable="true"/>
    <node index="0" text="Hidden" class="android.widget.TextView" bounds="[0,0][0,0]" visible-to-user="false"/>
    <node index="0" text="" content-desc="" class="android.widget.Space" bounds="[0,0][10,10]"/>
  </node>
</hierarchy>
"""


class ParseNodesTests(unittest.TestCase):
    def test_only_labelled_visible_nodes_are_returned(self):
        nodes = ui_driver.parse_nodes(LOGIN_XML)
        labels = [node["text"] or node["content_desc"] for node in nodes]
        self.assertIn("Email address", labels)
        self.assertIn("Chats", labels)
        self.assertNotIn("Hidden", labels)  # visible-to-user=false
        # The bare Space node has neither text nor content-desc.
        self.assertEqual(len(nodes), 7)

    def test_clickable_and_class_are_preserved(self):
        nodes = ui_driver.parse_nodes(LOGIN_XML)
        sign_in = next(node for node in nodes if node["text"] == "Sign in")
        self.assertTrue(sign_in["clickable"])
        self.assertEqual(sign_in["class"], "android.widget.Button")

    def test_visible_to_user_defaults_to_visible(self):
        nodes = ui_driver.parse_nodes(LOGIN_XML)
        chats = next(node for node in nodes if node["content_desc"] == "Chats")
        self.assertTrue(chats["enabled"])

    def test_malformed_xml_raises(self):
        import xml.etree.ElementTree as ET

        with self.assertRaises(ET.ParseError):
            ui_driver.parse_nodes("<hierarchy><node")


class CentreTests(unittest.TestCase):
    def test_centre_of_a_rect(self):
        self.assertEqual(ui_driver.centre("[48,820][1032,920]"), (540, 870))

    def test_centre_handles_negative_offsets(self):
        self.assertEqual(ui_driver.centre("[-100,-50][100,50]"), (0, 0))

    def test_bad_bounds_are_rejected(self):
        for bounds in ("", "48,820", "[48,820]", "[a,b][c,d]"):
            with self.subTest(bounds=bounds), self.assertRaises(ui_driver.UiDriverError):
                ui_driver.centre(bounds)


class FindNodeTests(unittest.TestCase):
    def setUp(self) -> None:
        self.nodes = ui_driver.parse_nodes(LOGIN_XML)

    def test_exact_text_wins(self):
        node = ui_driver.find_node(self.nodes, "Sign in")
        self.assertEqual(node["text"], "Sign in")

    def test_matching_is_case_insensitive_on_the_second_pass(self):
        node = ui_driver.find_node(self.nodes, "sign in")
        self.assertEqual(node["text"], "Sign in")

    def test_content_description_is_matched(self):
        node = ui_driver.find_node(self.nodes, "Calls")
        self.assertEqual(node["content_desc"], "Calls")

    def test_substring_is_the_last_resort(self):
        node = ui_driver.find_node(self.nodes, "Email")
        self.assertEqual(node["text"], "Email address")

    def test_exact_text_beats_a_substring_elsewhere(self):
        nodes = [
            {"text": "Sign in with email", "content_desc": "", "bounds": "[0,0][1,1]",
             "class": "", "clickable": True, "enabled": True, "resource_id": ""},
            {"text": "Sign in", "content_desc": "", "bounds": "[0,0][2,2]",
             "class": "", "clickable": True, "enabled": True, "resource_id": ""},
        ]
        self.assertEqual(ui_driver.find_node(nodes, "Sign in")["bounds"], "[0,0][2,2]")

    def test_disabled_nodes_are_never_returned(self):
        nodes = [
            {"text": "Sign in", "content_desc": "", "bounds": "[0,0][1,1]",
             "class": "", "clickable": True, "enabled": False, "resource_id": ""},
        ]
        self.assertIsNone(ui_driver.find_node(nodes, "Sign in"))

    def test_missing_label_returns_none(self):
        self.assertIsNone(ui_driver.find_node(self.nodes, "Nonexistent"))
        self.assertIsNone(ui_driver.find_node(self.nodes, ""))


class TypeTextTests(unittest.TestCase):
    def test_spaces_are_escaped_for_adb_input(self):
        captured = {}

        def fake_run(*args, **kwargs):
            captured["args"] = args
            return ""

        original = ui_driver._run
        ui_driver._run = fake_run
        try:
            ui_driver.type_text("hello world@example.com")
        finally:
            ui_driver._run = original
        self.assertEqual(captured["args"][-1], "hello%sworld@example.com")


if __name__ == "__main__":
    unittest.main()
