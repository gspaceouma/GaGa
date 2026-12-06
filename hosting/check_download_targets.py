#!/usr/bin/env python3
"""Preflight the public download redirects in firebase.json.

The website has twice pointed at an older build than the app being shipped
(2.8.20 while 2.8.22/2.8.24 existed). This script makes that visible and, with
--strict, blocks a deploy when a redirect target is missing or stale.

  python3 hosting/check_download_targets.py --expect-version 2.8.24
  python3 hosting/check_download_targets.py --strict --expect-version 2.8.24
"""
from __future__ import annotations

import argparse
import json
import re
import sys
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
FIREBASE = ROOT / "firebase.json"
VERSION_RE = re.compile(r"/(\d+\.\d+\.\d+)/")


def download_redirects(config: dict) -> list[dict]:
    hosting = config.get("hosting")
    if isinstance(hosting, list):
        entries = hosting
    else:
        entries = [hosting or {}]
    redirects: list[dict] = []
    for entry in entries:
        redirects.extend(entry.get("redirects", []))
    return [
        r
        for r in redirects
        if str(r.get("source", "")).startswith("/downloads/")
        and str(r.get("destination", "")).startswith(("http://", "https://"))
    ]


def target_version(destination: str) -> str | None:
    match = VERSION_RE.search(destination)
    return match.group(1) if match else None


def head_status(url: str, timeout: float = 15.0) -> int:
    request = urllib.request.Request(url, method="HEAD")
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            return response.status
    except urllib.error.HTTPError as exc:
        return exc.code
    except urllib.error.URLError as exc:
        raise RuntimeError(f"cannot reach {url}: {exc.reason}") from exc


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--config", default=str(FIREBASE))
    parser.add_argument("--expect-version")
    parser.add_argument("--strict", action="store_true", help="fail on 404/stale targets")
    parser.add_argument("--offline", action="store_true", help="skip network checks")
    opts = parser.parse_args(argv)

    config = json.loads(Path(opts.config).read_text(encoding="utf-8"))
    redirects = download_redirects(config)
    if not redirects:
        print("FAIL: no /downloads/ redirects found in firebase.json", file=sys.stderr)
        return 1

    failures: list[str] = []
    for redirect in redirects:
        destination = redirect["destination"]
        version = target_version(destination)
        line = f"{redirect['source']} -> {destination}"
        if opts.expect_version and version and version != opts.expect_version:
            line += f"  [STALE: {version} != {opts.expect_version}]"
            failures.append(line)
        if not opts.offline:
            try:
                status = head_status(destination)
            except RuntimeError as exc:
                line += f"  [UNREACHABLE: {exc}]"
                failures.append(line)
                print(line)
                continue
            line += f"  [HTTP {status}]"
            if status >= 400:
                failures.append(line)
        print(line)

    if failures:
        print(
            f"\n{len(failures)} download redirect problem(s). Publish the artifact "
            "and update firebase.json before deploying the site.",
            file=sys.stderr,
        )
        return 1 if opts.strict else 0
    print("\nAll download redirects are current and reachable.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
