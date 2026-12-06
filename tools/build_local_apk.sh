#!/usr/bin/env bash
# Build an installable GaGa APK on a local machine or CI runner.
#
# Why this script exists
# ----------------------
# The repository does not commit `gradlew`, `gradle-wrapper.jar` or
# `app/google-services.json`, so a fresh clone cannot run `./gradlew` directly.
# This script installs nothing globally: it locates an existing JDK 17 and
# Android SDK, generates the public Firebase config via `ci/prepare.py`, and
# then builds either a debug APK (installable for testing, no signing secrets
# needed) or a release APK (requires the release keystore).
#
# Requirements
# ------------
#   * JDK 17            (JAVA_HOME or `java` on PATH)
#   * Android SDK       platform 36, build-tools 35.0.0, platform-tools
#                       (ANDROID_HOME or ANDROID_SDK_ROOT)
#   * Gradle 8.11.1     (GRADLE_BIN, or `gradle` on PATH)
#   * ~4 GB free disk and ~4 GB RAM for the dependency graph and Kotlin daemon.
#     This is the figure that matters: a 1-2 GB sandbox cannot build this app.
#
# Usage
# -----
#   tools/build_local_apk.sh debug
#   tools/build_local_apk.sh release        # needs GAGA_RELEASE_* signing vars
#
# Output
# ------
#   android-native/app/build/outputs/apk/<variant>/app-<variant>.apk

set -euo pipefail

VARIANT="${1:-debug}"
case "$VARIANT" in
  debug|release) ;;
  *) echo "usage: $0 [debug|release]" >&2; exit 2 ;;
esac

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ANDROID_DIR="$ROOT/android-native"

die() { echo "error: $*" >&2; exit 1; }

# ---- JDK 17 ---------------------------------------------------------------
if [[ -n "${JAVA_HOME:-}" && -x "$JAVA_HOME/bin/java" ]]; then
  JAVA="$JAVA_HOME/bin/java"
elif command -v java >/dev/null 2>&1; then
  JAVA="$(command -v java)"
else
  die "JDK 17 not found. Set JAVA_HOME or install openjdk-17-jdk-headless."
fi
JAVA_MAJOR="$("$JAVA" -version 2>&1 | sed -nE 's/.*version "([0-9]+).*/\1/p' | head -1)"
[[ "$JAVA_MAJOR" == "17" ]] || die "JDK 17 required, found major version ${JAVA_MAJOR:-unknown}."

# ---- Android SDK ----------------------------------------------------------
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
[[ -n "$SDK" && -d "$SDK" ]] || die "ANDROID_HOME / ANDROID_SDK_ROOT is not a directory."
[[ -d "$SDK/platforms/android-36" ]] || die "Android platform 36 missing from $SDK."
[[ -d "$SDK/build-tools/35.0.0" ]] || die "build-tools 35.0.0 missing from $SDK."

# ---- Gradle ---------------------------------------------------------------
GRADLE="${GRADLE_BIN:-}"
if [[ -z "$GRADLE" ]]; then
  command -v gradle >/dev/null 2>&1 || die "Gradle not found. Set GRADLE_BIN or install Gradle 8.11.1."
  GRADLE="$(command -v gradle)"
fi

# ---- Disk headroom --------------------------------------------------------
# The dependency graph (Compose, Firebase, LiveKit, ML Kit) plus build outputs
# is large. Fail early with a clear number instead of dying mid-download with
# an opaque "No space left on device".
AVAIL_KB="$(df -Pk "$ANDROID_DIR" | awk 'NR==2 {print $4}')"
NEED_KB=$((4 * 1024 * 1024))
if (( AVAIL_KB < NEED_KB )); then
  die "$(( AVAIL_KB / 1024 )) MB free, need ~$(( NEED_KB / 1024 )) MB. Free disk or build in CI."
fi

# ---- Public Firebase config ----------------------------------------------
# `app/google-services.json` is gitignored; ci/prepare.py derives it from the
# committed public backend descriptor. No secrets are involved.
if [[ ! -f "$ANDROID_DIR/app/google-services.json" ]]; then
  echo "==> generating public Firebase config"
  ( cd "$ANDROID_DIR" && python3 ci/prepare.py )
fi

# ---- Build ---------------------------------------------------------------
TASK=":app:assembleDebug"
[[ "$VARIANT" == "release" ]] && TASK=":app:assembleRelease"

if [[ "$VARIANT" == "release" ]]; then
  for v in GAGA_RELEASE_STORE_FILE GAGA_RELEASE_STORE_PASSWORD \
           GAGA_RELEASE_KEY_ALIAS GAGA_RELEASE_KEY_PASSWORD; do
    [[ -n "${!v:-}" ]] || die "$v must be set for a release build (see android-native/docs)."
  done
fi

echo "==> $TASK"
( cd "$ANDROID_DIR" && "$GRADLE" "$TASK" --no-daemon --max-workers=2 )

APK="$(find "$ANDROID_DIR/app/build/outputs/apk/$VARIANT" -name '*.apk' -print -quit 2>/dev/null || true)"
[[ -n "$APK" ]] || die "build reported success but no APK was produced."

echo
echo "APK: $APK"
echo "size: $(du -h "$APK" | cut -f1)"
"$SDK/build-tools/35.0.0/apksigner" verify --print-certs "$APK" 2>/dev/null | head -5 || true
echo
echo "Install with:  adb install -r \"$APK\""
if [[ "$VARIANT" == "debug" ]]; then
  echo "Note: a debug APK is signed with the debug key, so it CANNOT upgrade an"
  echo "      existing 2.8.20 install. Uninstall first, or build a release APK."
fi
