#!/usr/bin/env bash
# ---------------------------------------------------------------------------
# GaGa production release signing
#
# Reproduces exactly the signing scheme used by the previously published AAB
# (alias GAGA, SHA256withRSA, 3072-bit RSA, JAR/v1 signature for the bundle).
#
# Required environment variables (never commit these):
#   GAGA_RELEASE_STORE_FILE      absolute path to upload-keystore.jks
#   GAGA_RELEASE_STORE_PASSWORD  keystore password
#   GAGA_RELEASE_KEY_ALIAS       key alias (published bundle used: GAGA)
#   GAGA_RELEASE_KEY_PASSWORD    key password
#
# Optional:
#   ANDROID_HOME / ANDROID_SDK_ROOT   used to locate build-tools
#   JAVA_HOME                         used to locate keytool/jarsigner
#   GAGA_ALLOW_UNPINNED_KEY=1         bypass the upload-key pin (see below)
#
# Usage:
#   ./sign-release.sh aab  artifacts/gaga-2.8.26-v81-release-unsigned.aab
#   ./sign-release.sh apk  artifacts/gaga-2.8.26-v81-release-unsigned.apk
#
# Exit codes:
#   0  artifact signed and its certificate matches the pinned upload key
#   1  refused to sign (keystore or artifact identity does not match the pin)
#   2  bad usage
# ---------------------------------------------------------------------------
set -euo pipefail

KIND="${1:-aab}"
IN="${2:-}"

: "${GAGA_RELEASE_STORE_FILE:?set GAGA_RELEASE_STORE_FILE}"
: "${GAGA_RELEASE_STORE_PASSWORD:?set GAGA_RELEASE_STORE_PASSWORD}"
: "${GAGA_RELEASE_KEY_ALIAS:?set GAGA_RELEASE_KEY_ALIAS}"
: "${GAGA_RELEASE_KEY_PASSWORD:?set GAGA_RELEASE_KEY_PASSWORD}"

[[ -f "$GAGA_RELEASE_STORE_FILE" ]] || { echo "keystore not found: $GAGA_RELEASE_STORE_FILE" >&2; exit 1; }
[[ -f "$IN" ]] || { echo "input not found: $IN" >&2; exit 1; }

# --- toolchain discovery (no hard-coded sandbox paths) ---------------------
if [[ -n "${JAVA_HOME:-}" && -x "$JAVA_HOME/bin/keytool" ]]; then
  JDK_BIN="$JAVA_HOME/bin"
else
  JDK_BIN="$(dirname "$(command -v keytool)")"
fi
[[ -x "$JDK_BIN/keytool" ]] || { echo "keytool not found; set JAVA_HOME" >&2; exit 1; }

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
[[ -n "$SDK" && -d "$SDK/build-tools" ]] || {
  echo "build-tools not found; set ANDROID_HOME or ANDROID_SDK_ROOT" >&2; exit 1
}
# Highest installed build-tools revision. Do not pin a revision here: the
# release workflow installs 35.0.0 while developer machines often have newer.
BT="$SDK/build-tools/$(ls -1 "$SDK/build-tools" | sort -V | tail -1)"
[[ -x "$BT/apksigner" ]] || { echo "apksigner not found in $BT" >&2; exit 1; }

OUT_DIR="$(dirname "$IN")"
BASE="$(basename "$IN")"
BASE="${BASE%.aab}"; BASE="${BASE%.apk}"
BASE="${BASE%-unsigned}"

# Canonical Google Play upload-key fingerprint of the published build.
EXPECTED_SHA256="DD:6B:6F:16:61:00:E0:DB:29:A3:F5:8A:F7:43:9F:50:65:C0:14:86:32:D7:8C:A5:CD:1D:1A:58:5A:19:AF:13"

echo "== keystore identity =="
"$JDK_BIN/keytool" -list -v \
  -keystore "$GAGA_RELEASE_STORE_FILE" \
  -storepass "$GAGA_RELEASE_STORE_PASSWORD" \
  -alias "$GAGA_RELEASE_KEY_ALIAS" 2>/dev/null \
  | grep -E "Alias name|Owner|SHA256|Signature algorithm|Subject Public Key"

ACTUAL_SHA256="$("$JDK_BIN/keytool" -list -v \
  -keystore "$GAGA_RELEASE_STORE_FILE" \
  -storepass "$GAGA_RELEASE_STORE_PASSWORD" \
  -alias "$GAGA_RELEASE_KEY_ALIAS" 2>/dev/null \
  | awk -F': ' '/SHA256:/{print $2; exit}')"

if [[ -z "$ACTUAL_SHA256" ]]; then
  echo "ERROR: could not read a SHA-256 fingerprint from the keystore." >&2
  echo "  alias: $GAGA_RELEASE_KEY_ALIAS" >&2
  echo "Refusing to sign without a verifiable identity." >&2
  exit 1
fi

UNPINNED=0
if [[ "$ACTUAL_SHA256" != "$EXPECTED_SHA256" ]]; then
  echo
  echo "ERROR: keystore SHA-256 does not match the published upload key."
  echo "  expected: $EXPECTED_SHA256"
  echo "  actual  : $ACTUAL_SHA256"
  echo
  echo "This is the check that stops a throwaway key from producing a file"
  echo "named 'signed'. Earlier 2.8.22/2.8.24 candidates and one 2.8.26"
  echo "artifact were signed with impostor certificates that copied the"
  echo "production DN but not the key."
  echo
  if [[ "${GAGA_ALLOW_UNPINNED_KEY:-}" != "1" ]]; then
    echo "Refusing to sign. If the upload key was genuinely rotated, set" >&2
    echo "GAGA_ALLOW_UNPINNED_KEY=1 and update ci/release-signing-public.json." >&2
    exit 1
  fi
  UNPINNED=1
  echo "GAGA_ALLOW_UNPINNED_KEY=1 is set: continuing with an UNVERIFIED key."
  echo "The resulting artifact must not be shipped until the pin is updated."
  echo
fi

# --- post-signing verification --------------------------------------------
# Checking the keystore is not enough: the artifact itself must carry the pin.
verify_signed_apk() {
  local out="$1" got
  "$BT/apksigner" verify --print-certs "$out" >/dev/null
  got="$("$BT/apksigner" verify --print-certs "$out" 2>/dev/null \
    | awk -F': ' '/SHA-256 digest/{print $2; exit}')"
  if [[ -z "$got" ]]; then
    echo "ERROR: signed APK has no readable signing certificate." >&2
    exit 1
  fi
  if [[ "$UNPINNED" == "1" ]]; then
    echo "WARNING: signed APK certificate is NOT the pinned upload key." >&2
    echo "  actual: $got" >&2
    return 0
  fi
  if [[ "$got" != "$EXPECTED_SHA256" ]]; then
    echo "ERROR: signed APK certificate does not match the pin." >&2
    echo "  expected: $EXPECTED_SHA256" >&2
    echo "  actual  : $got" >&2
    exit 1
  fi
}

verify_signed_aab() {
  local out="$1" got
  # Android signing certificates are self-signed by design, so -strict always
  # reports "signer errors". Plain -verify is the correct check here.
  "$JDK_BIN/jarsigner" -verify "$out" >/dev/null || {
    echo "AAB verification failed" >&2; exit 1; }
  got="$("$JDK_BIN/keytool" -printcert -jarfile "$out" 2>/dev/null \
    | awk -F': ' '/SHA256:/{print $2; exit}')"
  if [[ -z "$got" ]]; then
    echo "ERROR: signed AAB has no readable signing certificate." >&2
    exit 1
  fi
  if [[ "$UNPINNED" == "1" ]]; then
    echo "WARNING: signed AAB certificate is NOT the pinned upload key." >&2
    echo "  actual: $got" >&2
    return 0
  fi
  if [[ "$got" != "$EXPECTED_SHA256" ]]; then
    echo "ERROR: signed AAB certificate does not match the pin." >&2
    echo "  expected: $EXPECTED_SHA256" >&2
    echo "  actual  : $got" >&2
    exit 1
  fi
}

case "$KIND" in
  aab)
    OUT="$OUT_DIR/${BASE}-release.aab"
    cp "$IN" "$OUT"
    # AABs are JAR-signed (v1). jarsigner produces META-INF/*.SF + *.RSA.
    "$JDK_BIN/jarsigner" -sigalg SHA256withRSA -digestalg SHA-256 \
      -keystore "$GAGA_RELEASE_STORE_FILE" \
      -storepass "$GAGA_RELEASE_STORE_PASSWORD" \
      -keypass "$GAGA_RELEASE_KEY_PASSWORD" \
      "$OUT" "$GAGA_RELEASE_KEY_ALIAS"
    verify_signed_aab "$OUT"
    echo "SIGNED AAB -> $OUT"
    ;;
  apk)
    OUT="$OUT_DIR/${BASE}-release.apk"
    ALIGNED="$OUT_DIR/${BASE}-aligned.apk"
    "$BT/zipalign" -p -f 4 "$IN" "$ALIGNED"
    "$BT/apksigner" sign \
      --ks "$GAGA_RELEASE_STORE_FILE" \
      --ks-pass "pass:$GAGA_RELEASE_STORE_PASSWORD" \
      --ks-key-alias "$GAGA_RELEASE_KEY_ALIAS" \
      --key-pass "pass:$GAGA_RELEASE_KEY_PASSWORD" \
      --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
      --out "$OUT" "$ALIGNED"
    rm -f "$ALIGNED"
    "$BT/apksigner" verify --print-certs "$OUT"
    verify_signed_apk "$OUT"
    echo "SIGNED APK -> $OUT"
    ;;
  *)
    echo "usage: $0 {aab|apk} <input-file>" >&2; exit 2 ;;
esac
