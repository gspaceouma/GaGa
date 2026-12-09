#!/usr/bin/env python3
"""Drive the GaGa UI over adb so store screenshots can be captured unattended.

Google Play rejects mock-ups, so the screenshots that ship with the listing must
be framebuffer captures of the real release build. Doing that by hand means
someone has to sit in front of an emulator and press Enter six times. This
module removes the human: it reads the accessibility tree with
``uiautomator dump``, finds a node by its visible text, taps its centre and
captures the screen.

Everything that does not need a device is pure and unit-tested in
``test_ui_driver.py``:

* :func:`parse_nodes` turns the ``uiautomator`` XML into plain dictionaries.
* :func:`find_node` implements the matching rules (exact text, then
  case-insensitive, then ``content-desc``, then substring).
* :func:`centre` converts ``[x1,y1][x2,y2]`` bounds into a tap point.

The adb calls are thin wrappers around those functions, so a failure is always
"the node was not found" rather than a mystery.

Usage
-----
    python3 android-native/ci/ui_driver.py tap "Sign in"
    python3 android-native/ci/ui_driver.py type "test@example.com"
    python3 android-native/ci/ui_driver.py wait-for "Chats" --timeout 30
    python3 android-native/ci/ui_driver.py screenshot artifacts/01-chats.png
"""

from __future__ import annotations

import argparse
import re
import shutil
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

ADB = shutil.which("adb") or "adb"


class UiDriverError(RuntimeError):
    """The UI did not reach the state the caller asked for."""


def parse_nodes(xml_text: str) -> list[dict]:
    """Flatten a ``uiautomator dump`` document into a list of node dicts.

    Only nodes that are actually visible and carry text or a content
    description are returned, because those are the only ones worth tapping.
    """
    root = ET.fromstring(xml_text)
    nodes: list[dict] = []
    for element in root.iter("node"):
        text = (element.get("text") or "").strip()
        desc = (element.get("content-desc") or "").strip()
        if not text and not desc:
            continue
        if element.get("visible-to-user") == "false":
            continue
        nodes.append(
            {
                "text": text,
                "content_desc": desc,
                "bounds": element.get("bounds") or "",
                "class": element.get("class") or "",
                "clickable": element.get("clickable") == "true",
                "enabled": element.get("enabled") != "false",
                "resource_id": element.get("resource-id") or "",
            }
        )
    return nodes


def centre(bounds: str) -> tuple[int, int]:
    """Return the centre of a ``[x1,y1][x2,y2]`` bounds string."""
    match = re.fullmatch(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", bounds or "")
    if not match:
        raise UiDriverError(f"cannot parse bounds {bounds!r}")
    x1, y1, x2, y2 = (int(value) for value in match.groups())
    return (x1 + x2) // 2, (y1 + y2) // 2


def find_node(nodes: list[dict], label: str) -> dict | None:
    """Find the best node for ``label``.

    Matching order is deliberate: an exact visible-text match beats a
    case-insensitive one, which beats a content description, which beats a
    substring. Compose exposes a button's label as ``text`` but an icon-only
    target only as ``content-desc``, so both must be considered.
    """
    if not label:
        return None
    candidates = [node for node in nodes if node["enabled"]]
    passes = (
        lambda node: node["text"] == label,
        lambda node: node["text"].casefold() == label.casefold(),
        lambda node: node["content_desc"] == label,
        lambda node: node["content_desc"].casefold() == label.casefold(),
        lambda node: label.casefold() in node["text"].casefold(),
        lambda node: label.casefold() in node["content_desc"].casefold(),
    )
    for predicate in passes:
        for node in candidates:
            if predicate(node):
                return node
    return None


def _run(*args: str, timeout: int = 60) -> str:
    result = subprocess.run(
        [ADB, *args], capture_output=True, text=True, timeout=timeout, check=False
    )
    if result.returncode != 0:
        raise UiDriverError(f"adb {' '.join(args)} failed: {result.stderr.strip()}")
    return result.stdout


def dump() -> list[dict]:
    """Return the current screen's nodes."""
    remote = "/sdcard/gaga-ui.xml"
    _run("shell", "uiautomator", "dump", remote)
    xml_text = _run("shell", "cat", remote)
    start = xml_text.find("<?xml")
    if start < 0:
        start = xml_text.find("<hierarchy")
    if start < 0:
        raise UiDriverError("uiautomator dump produced no XML")
    return parse_nodes(xml_text[start:])


def wait_for(label: str, timeout: float = 30.0, interval: float = 1.0) -> dict:
    """Poll until ``label`` is on screen, then return its node."""
    deadline = time.monotonic() + timeout
    last_error: Exception | None = None
    while time.monotonic() < deadline:
        try:
            node = find_node(dump(), label)
            if node is not None:
                return node
        except (UiDriverError, ET.ParseError) as error:  # transient during animations
            last_error = error
        time.sleep(interval)
    detail = f" (last error: {last_error})" if last_error else ""
    raise UiDriverError(f"timed out after {timeout:.0f}s waiting for {label!r}{detail}")


def tap(label: str, timeout: float = 30.0) -> tuple[int, int]:
    """Wait for ``label`` and tap its centre."""
    node = wait_for(label, timeout=timeout)
    x, y = centre(node["bounds"])
    _run("shell", "input", "tap", str(x), str(y))
    return x, y


def type_text(value: str) -> None:
    """Type ``value`` into the focused field.

    ``adb shell input text`` treats spaces as argument separators, so they are
    sent as ``%s``, which is the documented escape.
    """
    _run("shell", "input", "text", value.replace(" ", "%s"))


def screenshot(path: str) -> None:
    """Capture the framebuffer to ``path`` as a PNG."""
    with open(path, "wb") as out:
        result = subprocess.run(
            [ADB, "exec-out", "screencap", "-p"], stdout=out, check=False, timeout=120
        )
    if result.returncode != 0:
        raise UiDriverError(f"adb exec-out screencap failed for {path}")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    sub = parser.add_subparsers(dest="command", required=True)

    tap_cmd = sub.add_parser("tap", help="tap the centre of a node by label")
    tap_cmd.add_argument("label")
    tap_cmd.add_argument("--timeout", type=float, default=30.0)

    type_cmd = sub.add_parser("type", help="type into the focused field")
    type_cmd.add_argument("value")

    wait_cmd = sub.add_parser("wait-for", help="block until a label appears")
    wait_cmd.add_argument("label")
    wait_cmd.add_argument("--timeout", type=float, default=30.0)

    shot_cmd = sub.add_parser("screenshot", help="capture the screen to a PNG")
    shot_cmd.add_argument("path")

    dump_cmd = sub.add_parser("dump", help="print the current accessibility tree")
    dump_cmd.add_argument("--json", action="store_true")

    args = parser.parse_args(argv)
    try:
        if args.command == "tap":
            x, y = tap(args.label, timeout=args.timeout)
            print(f"tapped {args.label!r} at ({x}, {y})")
        elif args.command == "type":
            type_text(args.value)
            print(f"typed {len(args.value)} characters")
        elif args.command == "wait-for":
            node = wait_for(args.label, timeout=args.timeout)
            print(f"found {args.label!r} at {node['bounds']}")
        elif args.command == "screenshot":
            screenshot(args.path)
            print(f"wrote {args.path}")
        elif args.command == "dump":
            nodes = dump()
            if args.json:
                import json

                print(json.dumps(nodes, indent=2))
            else:
                for node in nodes:
                    print(f"{node['bounds']:>24}  {node['text'] or node['content_desc']}")
    except (UiDriverError, OSError) as error:
        print(f"::error::{error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
