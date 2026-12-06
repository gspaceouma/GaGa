#!/usr/bin/env python3
"""Verify an APK's signing certificate against the pinned GaGa identity.

The shipped 2.8.22 APK was signed by a certificate that matches neither
``ci/release-signing-public.json`` nor ``ci/direct-apk-signing-public.json``.
An APK whose signer does not match the published pin cannot be installed as an
upgrade over the previous release and must never be published as the official
build. This gate fails loudly instead of letting that slip through.

Usage:
    python3 ci/verify_apk_signer.py path/to/app.apk
    python3 ci/verify_apk_signer.py app.apk --pin ci/release-signing-public.json
    python3 ci/verify_apk_signer.py app.apk --apksigner "$ANDROID_HOME/build-tools/35.0.0/apksigner"

Exit codes: 0 = signer matches the pin, 1 = mismatch or unreadable APK,
2 = bad invocation / missing tooling.
"""
from __future__ import annotations

import argparse
import json
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path

_SHA256_RE = re.compile(r"certificate SHA-256 digest:\s*([0-9a-fA-F]+)")


def _find_apksigner(explicit: str | None) -> str:
    if explicit:
        return explicit
    env_home = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if env_home:
        build_tools = Path(env_home) / "build-tools"
        if build_tools.is_dir():
            # Highest version first so a newly installed toolchain is preferred.
            for candidate in sorted(build_tools.iterdir(), reverse=True):
                tool = candidate / "apksigner"
                if tool.is_file():
                    return str(tool)
    found = shutil.which("apksigner")
    if found:
        return found
    raise SystemExit("apksigner not found; pass --apksigner or set ANDROID_HOME")


def signer_sha256(apk: Path, apksigner: str) -> str:
    result = subprocess.run(
        [apksigner, "verify", "--print-certs", str(apk)],
        capture_output=True,
        text=True,
    )
    if result.returncode != 0:
        raise SystemExit(f"apksigner failed for {apk}:\n{result.stdout}{result.stderr}")
    matches = _SHA256_RE.findall(result.stdout)
    if not matches:
        raise SystemExit(f"no signing certificate reported for {apk}")
    # apksigner prints one block per signer; the first is the signing identity.
    return matches[0].lower()


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument(
        "--pin",
        type=Path,
        default=Path(__file__).with_name("release-signing-public.json"),
    )
    parser.add_argument("--apksigner", default=None)
    args = parser.parse_args(argv)

    if not args.apk.is_file():
        print(f"FAIL: APK not found: {args.apk}", file=sys.stderr)
        return 2
    if not args.pin.is_file():
        print(f"FAIL: pin file not found: {args.pin}", file=sys.stderr)
        return 2

    pin = json.loads(args.pin.read_text(encoding="utf-8"))
    expected = str(pin.get("sha256", "")).lower()
    if not re.fullmatch(r"[0-9a-f]{64}", expected):
        print(f"FAIL: pin file has no valid sha256: {args.pin}", file=sys.stderr)
        return 2

    actual = signer_sha256(args.apk, _find_apksigner(args.apksigner))
    print(f"APK:      {args.apk}")
    print(f"expected: {expected}")
    print(f"actual:   {actual}")
    if actual != expected:
        print("FAIL: APK signer does not match the pinned release identity.", file=sys.stderr)
        return 1
    print("PASS: APK signer matches the pinned release identity.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
