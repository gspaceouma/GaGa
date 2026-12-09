#!/usr/bin/env bash
#
# Unattended Google Play screenshot capture on an emulator.
#
# `capture_store_screenshots.sh` is interactive: a human presses Enter on each
# screen. That is fine on a desk, but it means the listing assets can only be
# produced when someone remembers to do it, which is exactly how a store
# listing ends up shipping 2.11.0 screenshots for a 2.13.0 build.
#
# This script is the non-interactive sibling. It launches the release build,
# signs in with a test account supplied through the environment, walks the
# bottom navigation and captures real framebuffer PNGs. Every step is driven by
# `ui_driver.py`, which finds controls by their visible text or content
# description rather than by hard-coded coordinates, so a layout tweak does not
# silently capture the wrong screen.
#
# Required environment
#   GAGA_TEST_EMAIL      test-account email (a throwaway, never a real user)
#   GAGA_TEST_PASSWORD   its password
#
# Optional environment
#   OUT_DIR              output directory (default: artifacts/store-screenshots)
#   PKG                  application id (default: gagachat.app)
#   CAPTURE_TIMEOUT      seconds to wait for each screen (default: 30)
#
# If the credentials are absent the script still captures the pre-login screens
# and exits 0 with a warning. That keeps the workflow useful on a fork that has
# no secrets, while making it obvious that the listing is incomplete.
set -euo pipefail

OUT_DIR="${OUT_DIR:-artifacts/store-screenshots}"
PKG="${PKG:-gagachat.app}"
CAPTURE_TIMEOUT="${CAPTURE_TIMEOUT:-30}"
DRIVER="python3 $(dirname "$0")/ui_driver.py"

mkdir -p "$OUT_DIR"

log() { printf '\n== %s ==\n' "$*"; }

shot() {
  local name="$1"
  local raw="$OUT_DIR/.raw-$name.png"
  adb exec-out screencap -p > "$raw"
  python3 - "$raw" "$OUT_DIR/$name.png" <<'PY'
import sys
from PIL import Image

src, dst = sys.argv[1], sys.argv[2]
image = Image.open(src).convert("RGB")
# Play accepts 320-3840 px with an aspect ratio between 16:9 and 9:16.
# Normalise to 1080x1920 so the listing grid is consistent, cropping the
# overflow rather than stretching the UI.
target_w, target_h = 1080, 1920
scale = max(target_w / image.width, target_h / image.height)
image = image.resize(
    (round(image.width * scale), round(image.height * scale)), Image.LANCZOS
)
left = (image.width - target_w) // 2
top = (image.height - target_h) // 2
image.crop((left, top, left + target_w, top + target_h)).save(dst, "PNG")
print(f"  saved {dst} ({target_w}x{target_h})")
PY
  rm -f "$raw"
}

log "Waiting for the emulator"
adb wait-for-device
adb shell 'while [ "$(getprop sys.boot_completed)" != "1" ]; do sleep 1; done'
adb shell input keyevent 82 >/dev/null 2>&1 || true
adb shell wm dismiss-keyguard >/dev/null 2>&1 || true

log "Launching $PKG"
adb shell am force-stop "$PKG" || true
adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1 \
  || adb shell am start -n "$PKG/.MainActivity"
sleep 8

shot 00-launch

if [ -z "${GAGA_TEST_EMAIL:-}" ] || [ -z "${GAGA_TEST_PASSWORD:-}" ]; then
  echo "::warning::GAGA_TEST_EMAIL / GAGA_TEST_PASSWORD are not set."
  echo "Captured the pre-login screens only. Add both secrets to capture the"
  echo "signed-in screens Play expects (Chats, Calls, Me, Settings)."
  exit 0
fi

log "Signing in as the test account"
$DRIVER tap "Email address" --timeout "$CAPTURE_TIMEOUT" || true
$DRIVER type "$GAGA_TEST_EMAIL"
$DRIVER tap "Password" --timeout "$CAPTURE_TIMEOUT" || true
$DRIVER type "$GAGA_TEST_PASSWORD"
adb shell input keyevent 111 >/dev/null 2>&1 || true   # ESC closes the IME
$DRIVER tap "Sign in" --timeout "$CAPTURE_TIMEOUT"

log "Waiting for the Chats tab"
if ! $DRIVER wait-for "Chats" --timeout 90; then
  echo "::error::Sign-in did not reach the Chats tab. Check the test account."
  shot 99-signin-failed
  exit 1
fi
sleep 3
shot 01-chats

log "Calls"
$DRIVER tap "Calls" --timeout "$CAPTURE_TIMEOUT" || true
sleep 3
shot 02-calls

log "Me"
$DRIVER tap "Me" --timeout "$CAPTURE_TIMEOUT" || true
sleep 3
shot 03-me

log "Settings"
if $DRIVER tap "Settings" --timeout "$CAPTURE_TIMEOUT"; then
  sleep 3
  shot 04-settings
  adb shell input keyevent 4 >/dev/null 2>&1 || true   # back
else
  echo "::warning::No 'Settings' entry on the Me screen; skipping that shot."
fi

log "Dark mode chat"
adb shell cmd uimode night yes >/dev/null 2>&1 || true
$DRIVER tap "Chats" --timeout "$CAPTURE_TIMEOUT" || true
sleep 3
shot 05-chats-dark
adb shell cmd uimode night no >/dev/null 2>&1 || true

log "Done"
ls -l "$OUT_DIR"
echo
echo "Upload 2-8 of these in Play Console -> Store presence -> Main store listing."
