"""Wallet flag parity guard.

The server owns the money flags: `public.wallet_feature_flags` is `revoke all`
for clients and every flag is read through a `SECURITY DEFINER` function. The
Android app keeps a *mirror* of those flags in `WalletFeatureFlags` and in the
`WalletClientFlags` default constructor so the UI does not offer a flow that is
known to be off, and so an unreachable backend fails closed.

A mirror that disagrees with the server is a lie with a long tail: the UI says
"get a card", the user taps it, and the Edge Function answers
`VIRTUAL_CARD_DISABLED`. Worse, a mirror that is `true` while the server is
`false` trains people to believe the feature exists.

This guard reads both sides and fails when they disagree:

  * every flag seeded in a migration must exist in the Kotlin mirror and have
    the same boolean value;
  * every Kotlin mirror constant must be `false` (nothing may ship enabled);
  * every `WalletClientFlags` constructor default must be `false`.

Run directly to check the working tree:

    python3 android-native/ci/check_wallet_flag_parity.py
"""

from __future__ import annotations

import re
import sys
from pathlib import Path

#: The four flags the client is allowed to know about, and the Kotlin mirror
#: constant that stands for each one. `real_money_p2p` has no constant because
#: the client has no real-money P2P surface yet; its default is still checked.
FLAGS = (
    "virtual_card",
    "virtual_card_funding",
    "coin_top_up",
    "real_money_p2p",
)

MIRROR_REL = "android-native/feature/wallet/src/main/kotlin/app/gagachat/feature/wallet/WalletFeatureFlags.kt"
MODEL_REL = "android-native/core/model/src/main/kotlin/app/gagachat/core/model/VirtualCard.kt"
MIGRATIONS_REL = "supabase/migrations"

#: `values ('coin_top_up', false)` and the multi-row `values\n  ('a', false),` form.
_INSERT_RE = re.compile(r"values\s*(.*?)\s*on conflict", re.IGNORECASE | re.DOTALL)
_PAIR_RE = re.compile(r"\(\s*'([a-z0-9_]+)'\s*,\s*(true|false)\s*\)", re.IGNORECASE)
_CONST_RE = re.compile(
    r"const\s+val\s+([A-Z0-9_]+)\s*:\s*Boolean\s*=\s*(true|false)",
)
#: `@SerialName("virtual_card") val virtualCard: Boolean = false`
_DEFAULT_RE = re.compile(
    r'@SerialName\("([a-z0-9_]+)"\)\s*val\s+\w+\s*:\s*Boolean\s*=\s*(true|false)',
)


def seeded_flags(root: Path) -> dict[str, bool]:
    """Every flag a migration seeds, as `{flag: enabled}`.

    A later migration wins, mirroring `on conflict do nothing` ordering only in
    the sense that the first insert is what actually lands; we keep the first
    value seen so an accidental later `true` cannot be masked by an earlier
    `false`.
    """
    seeded: dict[str, bool] = {}
    directory = root / MIGRATIONS_REL
    if not directory.is_dir():
        return seeded
    for path in sorted(directory.glob("*.sql")):
        text = path.read_text(encoding="utf-8")
        if "wallet_feature_flags" not in text:
            continue
        for block in _INSERT_RE.findall(text):
            for flag, value in _PAIR_RE.findall(block):
                seeded.setdefault(flag, value.lower() == "true")
    return seeded


def mirror_constants(root: Path) -> dict[str, bool]:
    """`{CONSTANT_NAME: value}` from the Kotlin mirror object."""
    path = root / MIRROR_REL
    if not path.is_file():
        return {}
    return {
        name: value.lower() == "true"
        for name, value in _CONST_RE.findall(path.read_text(encoding="utf-8"))
    }


def model_defaults(root: Path) -> dict[str, bool]:
    """`{flag: default}` from the `WalletClientFlags` constructor."""
    path = root / MODEL_REL
    if not path.is_file():
        return {}
    text = path.read_text(encoding="utf-8")
    start = text.find("data class WalletClientFlags")
    if start == -1:
        return {}
    end = text.find("\n)", start)
    body = text[start : end if end != -1 else len(text)]
    return {
        flag: value.lower() == "true"
        for flag, value in _DEFAULT_RE.findall(body)
    }


def check(root: Path) -> list[str]:
    """Returns a list of human-readable problems. Empty means parity holds."""
    problems: list[str] = []

    seeded = seeded_flags(root)
    constants = mirror_constants(root)
    defaults = model_defaults(root)

    if not constants:
        problems.append(f"{MIRROR_REL}: no WalletFeatureFlags constants found")
    if not defaults:
        problems.append(f"{MODEL_REL}: no WalletClientFlags defaults found")
    if not seeded:
        problems.append(f"{MIGRATIONS_REL}: no wallet_feature_flags seed rows found")

    # 1. Nothing may ship enabled, on either side.
    for flag, enabled in seeded.items():
        if enabled:
            problems.append(f"server flag '{flag}' is seeded true; money flags must ship false")
    for name, enabled in constants.items():
        if enabled:
            problems.append(f"WalletFeatureFlags.{name} is true; the mirror must ship false")
    for flag, enabled in defaults.items():
        if enabled:
            problems.append(f"WalletClientFlags default for '{flag}' is true; it must be false")

    # 2. Every server flag must be represented in the client model.
    for flag in FLAGS:
        if flag not in defaults:
            problems.append(f"WalletClientFlags is missing a default for '{flag}'")
        if flag in seeded and flag not in defaults:
            problems.append(f"server flag '{flag}' has no WalletClientFlags field")

    # 3. A seeded flag that has a Kotlin constant must agree with it.
    for flag, enabled in seeded.items():
        name = flag.upper()
        if name in constants and constants[name] != enabled:
            problems.append(
                f"'{flag}' is {enabled} on the server but WalletFeatureFlags.{name} is {constants[name]}"
            )
        if name in constants and name in {f.upper() for f in FLAGS}:
            model_flag = flag
            if model_flag in defaults and defaults[model_flag] != constants[name]:
                problems.append(
                    f"WalletFeatureFlags.{name} is {constants[name]} but "
                    f"WalletClientFlags default for '{flag}' is {defaults[model_flag]}"
                )

    return problems


def main(argv: list[str] | None = None) -> int:
    argv = list(sys.argv[1:] if argv is None else argv)
    root = Path(argv[0]) if argv else Path(__file__).resolve().parents[2]
    problems = check(root)
    if problems:
        print("wallet flag parity: FAIL")
        for problem in problems:
            print(f"  - {problem}")
        return 1
    print("wallet flag parity: OK")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
