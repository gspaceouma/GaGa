#!/usr/bin/env bash
# Turn the production keystore into the four GitHub Actions secrets.
#
# The keystore never leaves this machine: this script only reads it, checks that
# it is the identity the repository pins, and writes the base64 blob to a
# short-lived file so you can paste it into `gh secret set` without the value
# ever appearing in your shell history or in this terminal's scrollback.
#
# Usage:
#   android-native/ci/prepare_signing_secrets.sh --keystore ~/gaga-release.jks
#   android-native/ci/prepare_signing_secrets.sh --keystore ~/gaga-release.jks --verify-only
#
# Exit codes:
#   0  keystore matches the pinned release identity
#   1  usage or tooling problem
#   2  keystore is a real key but NOT the pinned identity (see --rotate below)
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
PIN_FILE="$REPO_ROOT/android-native/ci/release-signing-public.json"
KEYSTORE=""
ALIAS=""
VERIFY_ONLY=0

usage() {
  sed -n '2,18p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
  exit 1
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --keystore) KEYSTORE="${2:-}"; shift 2 ;;
    --alias) ALIAS="${2:-}"; shift 2 ;;
    --verify-only) VERIFY_ONLY=1; shift ;;
    -h|--help) usage ;;
    *) echo "Unknown argument: $1" >&2; usage ;;
  esac
done

[[ -n "$KEYSTORE" ]] || { echo "::error::--keystore is required" >&2; exit 1; }
[[ -f "$KEYSTORE" ]] || { echo "::error::No such file: $KEYSTORE" >&2; exit 1; }
command -v keytool >/dev/null || { echo "::error::keytool not found; install a JDK 17+ first" >&2; exit 1; }
command -v python3 >/dev/null || { echo "::error::python3 not found" >&2; exit 1; }

if [[ -z "$ALIAS" ]]; then
  ALIAS="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["alias"])' "$PIN_FILE")"
fi
EXPECTED="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["sha256"])' "$PIN_FILE")"

# Read the store password without echoing it and without putting it in argv,
# which would expose it to every other process on the machine via /proc.
if [[ -z "${GAGA_RELEASE_STORE_PASSWORD:-}" ]]; then
  read -r -s -p "Keystore store password: " GAGA_RELEASE_STORE_PASSWORD
  echo
fi
export GAGA_RELEASE_STORE_PASSWORD

echo "Keystore : $KEYSTORE"
echo "Alias    : $ALIAS"
echo "Expected : $EXPECTED"

if ! ACTUAL="$(keytool -list -v -keystore "$KEYSTORE" -alias "$ALIAS" \
      -storepass:env GAGA_RELEASE_STORE_PASSWORD 2>/dev/null \
      | sed -n 's/.*SHA256: //p' | head -1 | tr -d ':' | tr 'A-F' 'a-f')"; then
  echo "::error::keytool could not open the keystore. Wrong password, or no alias '$ALIAS'." >&2
  exit 1
fi

if [[ -z "$ACTUAL" ]]; then
  echo "::error::Alias '$ALIAS' not found in this keystore. Available aliases:" >&2
  keytool -list -keystore "$KEYSTORE" -storepass:env GAGA_RELEASE_STORE_PASSWORD 2>/dev/null \
    | sed -n 's/^\([^,]*\),.*/  \1/p' >&2 || true
  exit 2
fi

echo "Actual   : $ACTUAL"

if [[ "$ACTUAL" != "$EXPECTED" ]]; then
  cat >&2 <<EOF

::error::This keystore is NOT the pinned GaGa release identity.

  pinned : $EXPECTED
  actual : $ACTUAL

Do not add it as GAGA_RELEASE_KEYSTORE_BASE64 yet. Android refuses an in-place
upgrade whose signing certificate changed, so switching the key silently breaks
every direct-download install.

If this is a deliberate rotation, run:

  python3 android-native/ci/rotate_signing_identity.py --certificate <cert.der>

which updates every pin in the repository at once, then commit that change
before adding the new secrets. If this is a mistake, find the keystore whose
certificate is $EXPECTED.
EOF
  exit 2
fi

echo "OK: matches the pinned release certificate."

if [[ "$VERIFY_ONLY" -eq 1 ]]; then
  exit 0
fi

OUT="$(mktemp "${TMPDIR:-/tmp}/gaga-keystore-b64.XXXXXX")"
trap 'rm -f "$OUT"' EXIT
chmod 600 "$OUT"
base64 < "$KEYSTORE" | tr -d '\n' > "$OUT"

cat <<EOF

The keystore is base64 encoded in:
  $OUT

Add the secrets with these commands. \`gh secret set\` reads the value from the
file, so the blob is never echoed:

  gh secret set GAGA_RELEASE_KEYSTORE_BASE64 --repo gspaceouma/GaGa < "$OUT"
  gh secret set GAGA_RELEASE_KEY_ALIAS      --repo gspaceouma/GaGa --body "$ALIAS"
  gh secret set GAGA_RELEASE_STORE_PASSWORD --repo gspaceouma/GaGa
  gh secret set GAGA_RELEASE_KEY_PASSWORD   --repo gspaceouma/GaGa

The last two prompt for the value. The key password is often the same as the
store password; if \`keytool\` accepted the store password for alias "$ALIAS"
above, that is the only password this keystore uses.

The file is deleted when this script exits. Keep a copy of the keystore itself
somewhere durable: it cannot be regenerated, and losing it retires the identity.
EOF
