# Store screenshots — how to capture them

Google Play requires **2 to 8 phone screenshots** per listing. Accepted sizes:
320–3840 px on each side, aspect ratio between 16:9 and 9:16, PNG or JPEG, max
8 MB each. No device frames, no added text overlays, no status-bar clutter if
you can avoid it.

This folder is empty because the sandbox that built the release has **no
emulator and no physical device** — the Android SDK here contains only build
tools, no system images, so `adb` has nothing to talk to. The screenshots must
be captured from the real 2.14.0 build on a real device or an emulator you run
locally.

## Option 0 — unattended, on CI (recommended)

Apply `docs/patches/0004-capture-play-screenshots.patch`, add
`GAGA_TEST_EMAIL` / `GAGA_TEST_PASSWORD` as repository secrets, and run
**Actions → Capture Play store screenshots**. It builds the signed release APK,
boots an emulator, signs in and captures the screens automatically, then uploads
them as the `GaGa-play-screenshots` artifact. No local device is needed.

## Option A — real device (fastest when you have one)

1. Install the release APK:

   ```bash
   adb install -r GaGa-2.14.0-release.apk
   ```

2. Sign in with a test account that has a populated chat list, so the screens
   do not look empty.
3. Run the helper script from this folder:

   ```bash
   ./capture_store_screenshots.sh
   ```

   It walks you through each screen, waits for you to press Enter, and pulls the
   PNG into `screenshots/` with the right filenames.

4. Or capture manually:

   ```bash
   adb exec-out screencap -p > screenshots/01-chats.png
   ```

## Option B — emulator

```bash
sdkmanager "system-images;android-35;google_apis;arm64-v8a"
avdmanager create avd -n gaga -k "system-images;android-35;google_apis;arm64-v8a"
emulator -avd gaga -no-snapshot -gpu swiftshader_indirect &
adb wait-for-device
adb install -r GaGa-2.14.0-release.apk
```

Use a Pixel-class AVD at 1080×2400 so the shots are 9:20, inside the allowed
range. Then run the same capture script.

## The eight shots to take

| # | Screen | What must be visible |
|---|---|---|
| 1 | Chats list | Three-tab bottom bar (Chat / Call / Me), several conversations, unread badges |
| 2 | Chat thread | A sent and a received message, a voice note, a shared location bubble |
| 3 | Incoming / active call | Caller avatar, name, accept/decline or mute/end controls |
| 4 | Me tab | Profile header, avatar, the settings entry points |
| 5 | Your QR code | The GaGa logo centred inside the QR, the share sheet button |
| 6 | Wallet | Balance card and the activity list from the redesign |
| 7 | Settings | The grouped settings list |
| 8 | Dark mode chat | Any chat screen with the dark theme applied |

Play shows the first 2–3 on the listing card, so put the strongest ones first.

## Rules that get listings rejected

- Do not show another person's real phone number, email, or face without consent.
  Use a test account with obviously fake contacts (“Amira”, “Test User 2”).
- Do not add marketing text, arrows, or device frames — Play rejects composited
  screenshots.
- Do not show a notification shade or a debug banner.
- Do not use the same image twice with different crops.

## After capture

```bash
cd /workspace/outputs/play-console
identify screenshots/*.png    # or: file screenshots/*.png
```

Confirm every file is between 320 and 3840 px on both axes, then upload them at
**Play Console → Store presence → Main store listing → Phone screenshots**.
