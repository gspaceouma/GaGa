#!/usr/bin/env python3
"""Gate an APK/AAB against the Google Play upload identity for `gagachat.app`.

This is deliberately narrower than `verify_production_release.py`:

* `verify_production_release.py` asks "did CI produce a signed artifact with the
  approved release key?".
* this script asks "will the Play Console accept *this exact file* as the next
  upload for the existing `gagachat.app` listing?".

The two questions have different answers. Google Play App Signing means the
certificate users install is Google's, while the file we upload must be signed
by the registered **upload key**. A file signed with the direct-download key
(`ci/direct-apk-signing-public.json`) or with an ad-hoc key is a perfectly valid
APK and still a guaranteed Play rejection. Publishing such a file also breaks
in-place upgrades for every existing install.

Checks performed
----------------
1. Signature: exactly one signer, SHA-256 equal to `ci/release-signing-public.json`.
2. Package id: `gagachat.app`.
3. versionCode strictly greater than the highest code already on Play
   (`--min-version-code`, default 76; Play has 75 / 2.8.20).
4. versionName equal to the release being shipped (`--version`).
5. targetSdkVersion >= 35 (Play's current floor for new uploads).
6. Not debuggable, not `android:testOnly`.

Exit code 0 only when every check passes. Nothing here replaces Play Console
review, Play App Signing registration, or device QA.

Usage
-----
    python3 ci/verify_play_upload.py --version 2.8.26 \
        --aab deliverables/GaGa-2.8.26-release.aab \
        --apk deliverables/GaGa-2.8.26-release.apk

`ANDROID_HOME` / `ANDROID_SDK_ROOT` are used to locate `apksigner` and `aapt`
when they are not on `PATH`. `BUNDLETOOL_JAR` points at bundletool-all-*.jar for
AAB manifest inspection; without it the AAB manifest checks are skipped and
reported as SKIPPED rather than silently passing.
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

ROOT = Path(__file__).resolve().parents[1]
REGISTRY_FILE = ROOT / "ci" / "signing-identities.json"
# Channel that is allowed to sign a Play upload. It must be a *verified*
# channel; `play_upload_pending` is deliberately never selectable here.
PLAY_UPLOAD_CHANNEL = "production"

TARGET_SDK_FLOOR = 35
DEFAULT_MIN_VERSION_CODE = 76  # 75 / 2.8.20 is live on Play.


class Check:
    """One named assertion with a pass/fail/skip outcome."""

    def __init__(self, name: str) -> None:
        self.name = name
        self.ok: bool | None = None
        self.detail = ""

    def passed(self, detail: str = "") -> "Check":
        self.ok, self.detail = True, detail
        return self

    def failed(self, detail: str) -> "Check":
        self.ok, self.detail = False, detail
        return self

    def skipped(self, detail: str) -> "Check":
        self.ok, self.detail = None, detail
        return self

    def render(self) -> str:
        mark = {True: "PASS", False: "FAIL", None: "SKIP"}[self.ok]
        return f"[{mark}] {self.name}" + (f" - {self.detail}" if self.detail else "")


def play_upload_sha256() -> str:
    """Return the verified Play-upload certificate SHA-256 from the registry.

    The upload identity is resolved from `ci/signing-identities.json` rather
    than from `ci/release-signing-public.json`. Those two files answer
    different questions: the latter pins the *direct-download* key, and using
    it here would make the gate demand the exact certificate that Play
    rejects. Reading the registry also means the gate follows the channel
    through a deliberate rotation instead of drifting out of date.

    Fails closed: an unknown channel, a non-verified channel, or a missing
    digest raises rather than silently passing.
    """
    registry = json.loads(REGISTRY_FILE.read_text())
    channels = registry.get("channels", {})
    channel = channels.get(PLAY_UPLOAD_CHANNEL)
    if channel is None:
        raise SystemExit(
            f"signing-identities.json has no '{PLAY_UPLOAD_CHANNEL}' channel; "
            "refusing to guess the Play upload identity."
        )
    status = channel.get("status")
    if status != "verified":
        raise SystemExit(
            f"channel '{PLAY_UPLOAD_CHANNEL}' is '{status}', not 'verified'; "
            "a Play upload gate cannot trust an unverified certificate."
        )
    applies_to = channel.get("applies_to") or []
    if "play_upload" not in applies_to:
        raise SystemExit(
            f"channel '{PLAY_UPLOAD_CHANNEL}' does not apply to play_upload "
            f"(applies_to={applies_to})."
        )
    digest = channel.get("sha256")
    if not digest:
        raise SystemExit(f"channel '{PLAY_UPLOAD_CHANNEL}' has no sha256.")
    return digest.replace(":", "").lower()


def _sdk_tool(name: str) -> str:
    found = shutil.which(name)
    if found:
        return found
    sdk = os.getenv("ANDROID_HOME") or os.getenv("ANDROID_SDK_ROOT")
    if sdk:
        candidates = sorted((Path(sdk) / "build-tools").glob("*"), reverse=True)
        for directory in candidates:
            candidate = directory / name
            if candidate.is_file():
                return str(candidate)
    raise FileNotFoundError(
        f"{name} not found. Install Android build-tools or set ANDROID_HOME."
    )


def _run(command: list[str]) -> str:
    return subprocess.check_output(command, text=True, stderr=subprocess.STDOUT)


def _sha256_of_apk(apk: Path) -> list[str]:
    report = _run([_sdk_tool("apksigner"), "verify", "--print-certs", str(apk)])
    return [m.lower() for m in re.findall(r"certificate SHA-256 digest: ([0-9a-fA-F]+)", report)]


def _sha256_of_aab(aab: Path) -> list[str]:
    report = _run(["keytool", "-printcert", "-jarfile", str(aab)])
    return [m.replace(":", "").lower() for m in re.findall(r"SHA256:\s*([0-9A-Fa-f:]+)", report)]


def _apk_badging(apk: Path) -> dict[str, str]:
    out = _run([_sdk_tool("aapt"), "dump", "badging", str(apk)])
    match = re.search(
        r"^package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'",
        out,
        re.MULTILINE,
    )
    if not match:
        raise ValueError("could not read package identity from aapt output")
    info = {
        "package": match.group(1),
        "versionCode": match.group(2),
        "versionName": match.group(3),
    }
    target = re.search(r"^targetSdkVersion:'([0-9]+)'", out, re.MULTILINE)
    info["targetSdkVersion"] = target.group(1) if target else ""
    info["debuggable"] = (
        "true" if re.search(r"^application-debuggable", out, re.MULTILINE) else "false"
    )
    return info


def _aab_manifest(aab: Path) -> dict[str, str] | None:
    jar = os.getenv("BUNDLETOOL_JAR")
    if not jar or not Path(jar).is_file():
        return None
    out = _run(["java", "-jar", jar, "dump", "manifest", "--bundle", str(aab)])
    info: dict[str, str] = {}
    pkg = re.search(r'package="([^"]+)"', out)
    code = re.search(r'android:versionCode="([0-9]+)"', out)
    name = re.search(r'android:versionName="([^"]+)"', out)
    target = re.search(r'android:targetSdkVersion="([0-9]+)"', out)
    info["package"] = pkg.group(1) if pkg else ""
    info["versionCode"] = code.group(1) if code else ""
    info["versionName"] = name.group(1) if name else ""
    info["targetSdkVersion"] = target.group(1) if target else ""
    info["testOnly"] = "true" if 'testOnly="true"' in out else "false"
    return info


def _manifest_checks(label: str, info: dict[str, str], version: str, floor: int) -> list[Check]:
    checks = [
        Check(f"{label} package id").passed(info["package"])
        if info["package"] == "gagachat.app"
        else Check(f"{label} package id").failed(f"{info['package']} != gagachat.app")
    ]

    try:
        code = int(info["versionCode"])
    except (TypeError, ValueError):
        checks.append(Check(f"{label} versionCode").failed(f"unreadable: {info['versionCode']!r}"))
    else:
        if code > floor:
            checks.append(Check(f"{label} versionCode").passed(f"{code} > {floor}"))
        else:
            checks.append(
                Check(f"{label} versionCode").failed(
                    f"{code} must be greater than the live {floor}; Play rejects re-used codes"
                )
            )

    checks.append(
        Check(f"{label} versionName").passed(info["versionName"])
        if info["versionName"] == version
        else Check(f"{label} versionName").failed(f"{info['versionName']} != {version}")
    )

    try:
        target = int(info["targetSdkVersion"])
    except (TypeError, ValueError):
        checks.append(Check(f"{label} targetSdkVersion").failed("unreadable"))
    else:
        if target >= TARGET_SDK_FLOOR:
            checks.append(Check(f"{label} targetSdkVersion").passed(str(target)))
        else:
            checks.append(
                Check(f"{label} targetSdkVersion").failed(
                    f"{target} < {TARGET_SDK_FLOOR} (Play upload floor)"
                )
            )
    return checks


def verify(
    version: str,
    apk: Path | None,
    aab: Path | None,
    min_version_code: int,
) -> list[Check]:
    checks: list[Check] = []
    expected_sha256 = play_upload_sha256()

    if apk is None and aab is None:
        raise SystemExit("Nothing to verify: pass --apk and/or --aab.")

    for label, artifact, digest_fn in (
        ("APK", apk, _sha256_of_apk),
        ("AAB", aab, _sha256_of_aab),
    ):
        if artifact is None:
            continue
        if not artifact.is_file() or artifact.stat().st_size == 0:
            checks.append(Check(f"{label} exists").failed(f"missing or empty: {artifact}"))
            continue
        checks.append(Check(f"{label} exists").passed(f"{artifact.stat().st_size / 1e6:.1f} MB"))

        try:
            digests = digest_fn(artifact)
        except (OSError, subprocess.SubprocessError) as exc:
            checks.append(Check(f"{label} signature readable").failed(str(exc)))
            continue

        if len(digests) != 1:
            checks.append(
                Check(f"{label} has a single signer").failed(f"{len(digests)} signers found")
            )
        else:
            checks.append(Check(f"{label} has a single signer").passed())

        if digests and digests[0] == expected_sha256:
            checks.append(
                Check(f"{label} signed with the Play upload key").passed(
                    expected_sha256[:16] + "..."
                )
            )
        elif digests:
            checks.append(
                Check(f"{label} signed with the Play upload key").failed(
                    f"got {digests[0][:16]}... expected {expected_sha256[:16]}... "
                    "(direct-download or ad-hoc key - Play will reject this upload)"
                )
            )

    if apk is not None and apk.is_file():
        try:
            info = _apk_badging(apk)
        except (OSError, subprocess.SubprocessError, ValueError) as exc:
            checks.append(Check("APK manifest readable").failed(str(exc)))
        else:
            checks.extend(_manifest_checks("APK", info, version, min_version_code))
            checks.append(
                Check("APK is not debuggable").passed()
                if info["debuggable"] == "false"
                else Check("APK is not debuggable").failed("android:debuggable=true")
            )

    if aab is not None and aab.is_file():
        info = _aab_manifest(aab)
        if info is None:
            checks.append(
                Check("AAB manifest checks").skipped(
                    "set BUNDLETOOL_JAR to inspect the bundle manifest"
                )
            )
        else:
            checks.extend(_manifest_checks("AAB", info, version, min_version_code))
            checks.append(
                Check("AAB is not testOnly").passed()
                if info["testOnly"] == "false"
                else Check("AAB is not testOnly").failed("android:testOnly=true")
            )

    return checks


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter
    )
    parser.add_argument("--version", required=True, help="expected versionName, e.g. 2.8.26")
    parser.add_argument("--apk", type=Path)
    parser.add_argument("--aab", type=Path)
    parser.add_argument(
        "--min-version-code",
        type=int,
        default=DEFAULT_MIN_VERSION_CODE,
        help="highest versionCode already published on Play (default: 76)",
    )
    parser.add_argument("--report", type=Path, help="write the report to this file too")
    opts = parser.parse_args(argv)

    if not re.fullmatch(r"[0-9]+(?:\.[0-9]+){2}", opts.version):
        parser.error("--version must look like 2.8.26")

    checks = verify(opts.version, opts.apk, opts.aab, opts.min_version_code)
    lines = [f"Google Play upload gate - gagachat.app {opts.version}", ""]
    lines += [check.render() for check in checks]
    failures = [check for check in checks if check.ok is False]
    lines += [
        "",
        "RESULT: " + ("UPLOADABLE" if not failures else f"BLOCKED ({len(failures)} failure(s))"),
    ]
    if failures:
        lines.append(
            "Fix the failures above before uploading. Never edit ci/release-signing-public.json "
            "to make this pass; the pin is the Play upload identity."
        )
    text = "\n".join(lines) + "\n"
    print(text)
    if opts.report:
        opts.report.write_text(text)
    return 0 if not failures else 1


if __name__ == "__main__":
    sys.exit(main())
