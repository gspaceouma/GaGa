#!/usr/bin/env python3
"""Settings Truth guard (issue #205).

The Settings Center historically persisted ~100 controls that nothing read, so
switches looked functional while changing nothing. This guard enforces the
``Preference -> Storage -> Functional Consumer -> Backend Enforcement -> Test``
rule from the master spec:

1. Every key used by a Settings Center toggle/choice row must be registered in
   ``core/data/.../preferences/SettingsEffects.kt``.
2. A ``LIVE`` entry must name a consumer symbol that actually exists outside the
   settings UI (a production Kotlin consumer or a backend RPC/migration).
3. A ``PLANNED`` key must not be wired to an active control: the row must pass
   ``key = "<key>"`` so ``ToggleRow``/``ChoiceRow`` render it as a Soon row.
4. No ``ActionRow`` may fake work by only clearing a preference value.

The guard is intentionally a source-level check: it runs without a Kotlin
compiler and fails closed on unknown keys.
"""

from __future__ import annotations

import argparse
import re
import sys
from dataclasses import dataclass
from pathlib import Path

REGISTRY_REL = Path(
    "android-native/core/data/src/main/kotlin/app/gagachat/core/data/preferences/SettingsEffects.kt"
)
SCREENS_GLOB = "android-native/feature/settings/src/main/kotlin/app/gagachat/feature/settings/presentation/SettingsCenterScreens*.kt"
COMPONENTS_REL = Path(
    "android-native/feature/settings/src/main/kotlin/app/gagachat/feature/settings/presentation/SettingsCenterComponents.kt"
)
VIEWMODEL_REL = Path(
    "android-native/feature/settings/src/main/kotlin/app/gagachat/feature/settings/presentation/SettingsCenterViewModel.kt"
)

# Directories searched when proving that a LIVE consumer exists. The settings UI
# itself is excluded: a control cannot justify itself.
CONSUMER_ROOTS = ("android-native", "supabase")

EFFECT_RE = re.compile(
    r"SettingsEffect\(\s*"
    r'key\s*=\s*"(?P<key>[^"]+)"\s*,\s*'
    r"status\s*=\s*SettingsStatus\.(?P<status>LIVE|PLANNED)\s*,\s*"
    r'consumer\s*=\s*"(?P<consumer>[^"]*)"\s*,?\s*\)',
    re.S,
)
ROW_CALL_RE = re.compile(
    r'vm\.(?:setToggle|setChoice)\("(?P<key>[^"]+)"\s*,\s*(?P<value>[^)\n]*)\)'
)
FAKE_ACTION_RE = re.compile(r"ActionRow\([^\n]*\)\s*\{\s*vm\.clearValue\(")


@dataclass(frozen=True)
class Effect:
    key: str
    status: str
    consumer: str


def parse_registry(text: str) -> dict[str, Effect]:
    effects: dict[str, Effect] = {}
    for match in EFFECT_RE.finditer(text):
        key = match.group("key")
        if key in effects:
            raise ValueError(f"duplicate SettingsEffect key: {key}")
        effects[key] = Effect(key, match.group("status"), match.group("consumer"))
    return effects


def scan_rows(text: str) -> list[tuple[str, bool, int, bool]]:
    """Return (key, has_explicit_key_arg, line, is_preference) for every wired row.

    ``key = "<key>"`` is emitted on the same line as the callback by the
    Settings Center screens, so a small forward window is enough to detect it
    without parsing Kotlin.

    ``is_preference`` distinguishes a user-driven toggle/choice (the callback
    forwards the new value, i.e. ``it``) from a one-shot action that writes a
    literal (for example "Stop location sharing now" -> ``false``). Only
    preference controls must be gated behind ``key =``; an action that writes a
    constant is a command, not a stored preference.
    """
    rows: list[tuple[str, bool, int, bool]] = []
    for match in ROW_CALL_RE.finditer(text):
        key = match.group("key")
        window = text[match.start() : match.start() + 260]
        has_key = f'key = "{key}"' in window
        line = text.count("\n", 0, match.start()) + 1
        is_preference = match.group("value").strip() == "it"
        rows.append((key, has_key, line, is_preference))
    return rows


def _consumer_symbols(consumer: str) -> list[str]:
    symbols: list[str] = []
    for part in consumer.split("->"):
        part = part.strip()
        if not part:
            continue
        tail = re.split(r"[.\s(]", part)[-1].strip()
        if tail:
            symbols.append(tail)
    return symbols


def _source_corpus(root: Path) -> str:
    chunks: list[str] = []
    for base in CONSUMER_ROOTS:
        directory = root / base
        if not directory.exists():
            continue
        for path in directory.rglob("*"):
            if not path.is_file() or path.suffix not in {".kt", ".sql", ".kts"}:
                continue
            if "feature/settings" in path.as_posix():
                continue
            # The registry names every consumer, so it must never satisfy its
            # own check: only real production sources count as evidence.
            if path.resolve() == (root / REGISTRY_REL).resolve():
                continue
            if "/build/" in path.as_posix() or "/.gradle/" in path.as_posix():
                continue
            try:
                chunks.append(path.read_text(errors="ignore"))
            except OSError:
                continue
    return "\n".join(chunks)


def validate(root: Path) -> list[str]:
    problems: list[str] = []

    registry_path = root / REGISTRY_REL
    if not registry_path.exists():
        return [f"missing Settings Truth registry: {REGISTRY_REL}"]
    try:
        effects = parse_registry(registry_path.read_text())
    except ValueError as error:
        return [str(error)]
    if not effects:
        return [f"no SettingsEffect entries parsed from {REGISTRY_REL}"]

    corpus = _source_corpus(root)

    for effect in effects.values():
        if effect.status != "LIVE":
            continue
        if not effect.consumer or effect.consumer.lower().startswith("no production"):
            problems.append(f"LIVE key '{effect.key}' has no consumer")
            continue
        symbols = _consumer_symbols(effect.consumer)
        if not any(symbol in corpus for symbol in symbols):
            problems.append(
                f"LIVE key '{effect.key}' consumer '{effect.consumer}' was not found "
                "outside the settings UI"
            )

    screens = sorted(root.glob(SCREENS_GLOB))
    if not screens:
        problems.append(f"no Settings Center screens matched {SCREENS_GLOB}")
    for path in screens:
        text = path.read_text()
        rel = path.relative_to(root)
        for key, has_key, line, is_preference in scan_rows(text):
            effect = effects.get(key)
            if effect is None:
                problems.append(f"{rel}:{line}: unregistered setting key '{key}'")
                continue
            if is_preference and not has_key:
                problems.append(
                    f"{rel}:{line}: '{key}' is wired without key = \"{key}\"; "
                    "planned controls must render as Soon"
                )
        if FAKE_ACTION_RE.search(text):
            problems.append(f"{rel}: ActionRow fakes work by only clearing a preference")

    components = root / COMPONENTS_REL
    viewmodel = root / VIEWMODEL_REL
    if not components.exists() or "SettingsEffects.isLive(key)" not in components.read_text():
        problems.append("ToggleRow/ChoiceRow do not enforce SettingsEffects.isLive")
    if not viewmodel.exists() or "SettingsEffects.isLive(key)" not in viewmodel.read_text():
        problems.append("SettingsCenterViewModel does not block planned-key writes")

    return problems


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--root",
        type=Path,
        default=Path(__file__).resolve().parents[2],
        help="repository root (defaults to the checkout containing this script)",
    )
    args = parser.parse_args(argv)
    problems = validate(args.root)
    if problems:
        print("Settings Truth check failed:", file=sys.stderr)
        for problem in problems:
            print(f"  - {problem}", file=sys.stderr)
        return 1
    print("Settings Truth check passed.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
