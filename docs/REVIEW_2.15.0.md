# GaGa 2.15.0 — notification truth, privacy and call routing

**Version:** 2.15.0 (versionCode 95)
**Package:** `gagachat.app`
**Review date:** 2026-12-09
**Branch:** `release/2.15.0-notifications`
**Artifacts:** built by CI (`android-repair.yml` / `publish-signed-android.yml`), not in this commit
**Signing identity:** `CN=GaGa Chat, OU=Mobile, O=GaGa, L=Khartoum, C=SD`
**Certificate SHA-256:** `c8c02d08fb92a228eabd06c7a08651a0119e696ed50d97a4f914a709f84a1d91`

This document is written the same way as `REVIEW_2.14.0_GA.md`: every statement
below is either a command that was run against the working tree, or it is
explicitly labelled as *unverified*. Nothing here is inferred from an intention.

## 1. Scope of this release

2.15.0 is the "settings stop lying" slice. The previous build shipped a
notification settings screen with per-chat sound, vibration and mute switches,
but `PushHandler` read a single global channel and never looked at the
conversation. The switches existed, persisted, and changed nothing. That is a
worse failure than a missing feature, because it teaches users to distrust the
entire settings screen.

The release therefore has one organising principle: **a setting may only be
marked `LIVE` if a named symbol outside the settings module reads it.**
`ci/check_settings_truth.py` enforces that mechanically — it parses the
`SettingsEffects` registry, extracts the last token of each `consumer` string,
and fails the build if that symbol does not appear anywhere in
`android-native/**` or `supabase/**` (excluding `feature/settings` and the
registry itself). A `PLANNED` key is allowed to have no consumer, but it must
say so in its consumer string.

There is no database migration in this release, no column dropped or renamed,
and no signing change, so every 2.14.0 install upgrades in place.

### What actually changed

| Area | Before 2.15.0 | In 2.15.0 |
| --- | --- | --- |
| Per-chat sound | stored, never read | `PushHandler` → `NotificationChannels.messageChannelFor` |
| Per-chat vibration | stored, never read | channel-per-vibration-mode, same consumer |
| Preview content | one global toggle | per-chat override resolved by `NotificationDeliveryPolicy.resolvePreview` |
| Mute | permanent only | timed mute (`mutedUntilEpochMs`), mentions-only |
| Quiet hours | did not exist | `QuietHours` + `QuietHoursPolicy`, weekday-aware, midnight-crossing |
| System DND | ignored | `SystemDnd.isActive` consulted before posting |
| Notification grouping | one row per message | `.setGroup(groupKey(conversationId))` + per-conversation summary |
| Screenshots | per-screen only | account-wide `privacy.screenshotProtection` → `FLAG_SECURE` |
| Bluetooth routing | setting declared `PLANNED` | `LiveKitCallManager.bluetoothPolicy`, three real behaviours |

## 2. Design decisions worth recording

### Mute expiry is evaluated, not scheduled

A timed mute stores `mutedUntilEpochMs` and the push handler compares it to
`System.currentTimeMillis()` at post time. The alternative — scheduling a
`WorkManager` job or an `AlarmManager` alarm to un-mute — loses the expiry
entirely if the device is off or the job is deferred by Doze, which is exactly
when a user is most likely to notice a chat that should have come back. Because
expiry is a pure comparison, `ChatNotificationSettings.withoutExpiredMute(now)`
also lets the settings screen show the truth without a background job.

### Midnight-crossing quiet hours are a first-class case

The naive `start <= now <= end` test is wrong for the most common
configuration, 22:00–07:00, where it inverts and suppresses nothing. `QuietHours`
therefore models `crossesMidnight` explicitly and `QuietHoursPolicy.isWithinWindow`
branches on it. `QuietHoursPolicy.nextEnd` computes the next boundary so the UI
can say "quiet until 07:00" rather than "quiet hours on". Both are covered by
`QuietHoursPolicyTest`.

### Two bypasses, because they are different questions

`allowFavorites` answers "should a favourite person's message break through?"
and `callsStillRing` answers "should a phone call break through?". They default
to `true` and `true` respectively, and they are independent: a user who wants
their partner's texts to arrive but does not want to be rung at 3 a.m. can have
exactly that. `QuietHoursPolicy.suppressesMessage` and
`QuietHoursPolicy.suppressesCall` are separate functions for this reason.

### The screenshot flag has exactly one owner

`SensitiveScreenEffect` already applied `FLAG_SECURE` on entry and cleared it on
dispose. Adding an account-wide setting naively would have produced a bug where
leaving any sensitive screen cleared the flag for the rest of the session. The
fix is an explicit ownership object: `ScreenshotProtection.enabled` is set by
`applyScreenshotProtection(enabled)`, and `SensitiveScreenEffect`'s `onDispose`
only clears the flag when `!ScreenshotProtection.enabled`. There is now one
writer of the account-level decision and the screen-level effect defers to it.

### "Phone only" has to win against a hot-plug

`LiveKitCallManager.registerAudioDeviceListener` fires when a Bluetooth headset
connects mid-call. AudioSwitch's own default is to prefer the headset, so a
policy of "Phone only" that is applied once at connect time is silently undone
by the next headset. `routeAwayFromBluetooth()` is therefore re-applied inside
the device-change listener. "Ask each call" raises a one-shot prompt
(`bluetoothPrompt`) resolved by `CallViewModel.resolveBluetoothPrompt`, so the
question is asked once per call rather than once per device event.

## 3. Automated gates

All of the following were run against the working tree at version 2.15.0.

| Gate | Result |
| --- | --- |
| `ci/check_settings_truth.py` | `Settings Truth check passed.` |
| `ci/verify_release_privacy.py` | `Source scan: passed (tracked working tree only)` |
| `python3 -m unittest discover -s android-native/ci` | `Ran 215 tests … OK (skipped=2)` |
| `python3 -m unittest discover -s hosting/tests` | `Ran 42 tests … OK` |
| `ci/check_schema_coverage.py` | pass |
| `ci/check_integrity_pins.py` | pass |
| `ci/verify_assetlinks.py` | pass |
| `ci/check_certificate_pins.py` | pass |
| `ci/check_wallet_flag_parity.py` | `wallet flag parity: OK` |
| `ci/test_release_version_consistency.py` | 3 tests, OK |

`ci/check_public_surface.py` is a **live** check, not a repo check: it fetches
the served `app-updates/android.json` and the published APK and compares them to
the committed manifest. It is deliberately not part of this commit's gate run,
because this commit does not publish anything. It will pass only after
`hosting/prepare_android_release.py` has rewritten the manifest from the bytes
of a real signed APK, which is what `publish-signed-android.yml` does. Bumping
`hosting/public/app-updates/android.json` by hand here would have made the
download page advertise a checksum for a file that does not exist, which is the
exact failure `test_download_page.py` was written to catch.

### New unit tests

- `QuietHoursPolicyTest` — midnight-crossing windows, non-crossing windows,
  weekday selection, disabled state, the favourites bypass, the
  calls-still-ring bypass, `nextEnd` at both boundary types, and
  `QuietHours.sanitized()` clamping.
- `NotificationDeliveryPolicyTest` — every combination of mute, mentions-only,
  preview override and account default, plus the call path and the preview
  resolution ladder (`INHERIT` → account policy).

Both live in `core:model`, which has no Android dependencies, so they run as
plain JVM tests.

`CallConnectionTimeoutTest` gained `bluetoothPromptSurfacesAndClearsWhenAnswered`,
which pins the new "Ask each call" path: the manager raises the prompt, the
ViewModel mirrors it into `CallUiState.bluetoothPrompt`, and answering it clears
the prompt and forwards the choice to the manager exactly once.

### Continuous integration

The sandbox that produced this branch has no JDK and no Android SDK, so the
Kotlin compile and the unit tests can only be proven on GitHub Actions. The
`GaGa Android repair validation` workflow is that proof, and it is green on the
final commit of this branch: every step passed, including
`Compile release and test messaging and call contracts`, `Sign only with the
matching release key`, `Checksums`, and
`Production release gate (never upload an unsigned build as Play-ready)`.

Getting there took five rounds of real defects, all of which were invisible to
the Python gates because they are type and behaviour errors rather than policy
errors. They are listed here because each one is a trap the next change to these
files can fall into:

1. `NotificationPreferences` passed a `String` where a
   `Preferences.Key<String>` was expected, and called `encodeToString` without
   the `kotlinx.serialization` extension import. Fixed by returning
   `stringPreferencesKey(...)` from both `storeKey()` helpers and importing
   `encodeToString`/`decodeFromString`.
2. `QuietHours.sanitized()` coerced an empty day set to all seven days, which
   made `isInactive()`'s `days.isEmpty()` branch unreachable and contradicted
   the UI text "No days selected — quiet hours never apply". Fixed by
   preserving a deliberately empty set and only resetting when the set was
   non-empty but entirely out of range.
3. `ChatNotificationSettingsScreen` declared `MUTE_OPTIONS` as
   `List<Pair<String, Long?>>` while `ChoiceDialog` expects the value first,
   which produced ambiguous `component1()`/`component2()` errors. Fixed by
   flipping the pairs to `List<Pair<Long?, String>>`.
4. `NotificationChannels.messageChannelFor` relied on a smart cast of
   `settings.soundUri`, which the compiler rejects because it is a public
   property declared in another module. Fixed by reading it into a local.
5. `CallConnectionTimeoutTest` collected the new `bluetoothPrompt` `StateFlow`
   from a relaxed mock. `SharedFlow.collect` is declared as returning `Nothing`,
   so MockK's relaxed answer throws `KotlinNothingValueException` rather than
   completing quietly. Fixed by stubbing the flow, which is what the test
   already did for every other manager flow.

The `GaGa native redesign visual checks` job failed once on this branch with
`Error reading Zip content from a SeekableByteChannel` while `sdkmanager` was
installing the emulator package. That is a corrupt download on the runner, not a
defect in this tree; the same job is green on the 2.14.0 branch.

## 4. Settings registry state

The registry holds **112 keys: 19 `LIVE`, 93 `PLANNED`.** The 19 live keys are:

```
calls.bluetooth                    CallViewModel.observeCallPreferences -> LiveKitCallManager.bluetoothPolicy
calls.callWaiting                  CallViewModel.prepareIncomingCall -> busy-rejects a second call when off
calls.lowDataMode                  CallViewModel.observeCallPreferences -> LiveKitCallManager.lowDataMode
calls.mirrorSelfView               CallViewModel.observeCallPreferences -> ActiveCallScreen self-view mirror
calls.qualityWarnings              CallViewModel.observeCallPreferences -> ActiveCallScreen quality pill
calls.speakerDefault               CallViewModel.observeCallPreferences -> LiveKitCallManager.defaultSpeakerOn
chats.disappearingDefault          SettingsCenterPreferences.setDisappearingDefault -> rpc/gaga_save_chat_defaults
chats.enterToSend                  ChatViewModel.enterToSend
chats.linkPreviews                 ChatViewModel.linkPreviewsEnabled
chats.typingIndicator              MessageRepository.sendTyping -> AccountPrivacy.typingIndicator
network.dataSaver                  MediaRepository.shouldDeferMediaUpload
network.wifiOnlyUploads            MediaRepository.shouldDeferMediaUpload
notifications.perChatSounds        PushHandler -> NotificationChannels.messageChannelFor
notifications.quietHours           PushHandler -> QuietHoursPolicy.suppressesMessage
privacy.screenshotProtection       MainActivity -> applyScreenshotProtection
people.confirmRemoveFriend         PeopleScreen.confirmRemoveFriend -> immediate remove when off
people.searchable.email            AccountPrivacyController.savePrivacy -> gaga_save_privacy
people.searchable.phone            AccountPrivacyController.savePrivacy -> gaga_save_privacy
people.searchable.username         AccountPrivacyController.savePrivacy -> gaga_save_privacy
```

The 93 `PLANNED` keys are grouped as follows, and each one is honest about it:
`ai.*` (10), `routines.*` (13), `widgets.*` (12), `safe.*` (9), `trust.*` (7),
`search.*` (7), `dashboard.*` (7), `people.*` (7), `network.*` (5),
`devices.*` (5), `comingSoon.*` (3), `calls.*` (3: `missedFollowUp`,
`noiseCancellation`, `unknownCallers`), `chats.*` (2: `autoTranslate`,
`saveToGallery`), `backup.schedule` (1).

These are **not** silent no-op switches. A `PLANNED` key that is passed to the
shared `ToggleRow` or `ChoiceRow` composables renders as a `ComingSoonRow`
("Soon") instead of an active control, and `SettingsCenterViewModel.setToggle` /
`setChoice` refuse to persist a value for a planned key with an explicit
error. Unknown keys are treated as planned, so a new row cannot accidentally
ship as live. The remaining risk is a screen that renders its own switch instead
of going through those helpers — which is why the status is declared centrally
and checked by `ci/check_settings_truth.py` rather than trusted per screen.

The next release should either wire a group or delete it; a 93-key backlog is a
reasonable intermediate state but not a good end state.

## 5. What is verified, and what is not

### Verified by execution

- All ten automated gates above, on this tree.
- The settings-truth invariant: every `LIVE` consumer symbol resolves to a real
  declaration.
- The version trio (Gradle, README, CHANGELOG) is consistent at 2.15.0/95.
- Pure notification and quiet-hours logic, by unit test.

### Not verified — requires a physical device

These are unchanged in behaviour from 2.14.0 and remain the release's real risk.
They are listed here so that "the build is green" is not mistaken for "calling
works".

1. **Group-call invitation from a third participant.** The invite path is
   implemented but has never been exercised by a participant who is not the
   original caller.
2. **Server-side authorisation for adding participants.** The Edge Function
   checks the caller is in the room; it has not been tested against a crafted
   request from a user who is not.
3. **Participant removal and rejoin.** Removing a participant and having them
   rejoin the same room is untested end to end.
4. **Calls when the app is terminated.** The foreground service and the FCM
   high-priority path are implemented; the terminated-process case is the one
   OEMs break most often and has not been observed on hardware.
5. **Doze and battery optimisation.** Behaviour after 30+ minutes of Doze is
   unknown. `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` is not requested.
6. **Bluetooth device switching mid-call.** The new "Phone only" re-application
   is unit-reasoned but has not been tested with a real headset connecting
   during a call.
7. **Permission revocation during a call.** Revoking microphone or camera from
   system settings while a call is active is untested.
8. **Network switching** (Wi-Fi → cellular → Wi-Fi) mid-call, and the
   reconnection UX that follows.
9. **Call history after a process crash.** Whether an in-progress call leaves a
   correct record when the process is killed is unverified.
10. **Notification and ringtone reliability across manufacturers.** Samsung,
    Xiaomi, Oppo, Vivo and Pixel each apply different background restrictions.
    The new per-chat channels and quiet-hours logic have not been observed on
    any of them.

**Group calling remains a P0 release-validation item.** It is implemented and
gated, not proven.

### Not verified — security posture

The account-security audit, per-table RLS testing, storage authorisation, OTP
abuse protection, device/session management and wallet transaction
authorisation from the owner's backlog are **not** addressed by this release.
2.15.0 adds screenshot protection and makes notification preferences real; it
does not claim to have audited authorisation.

This release does **not** claim end-to-end encrypted messaging. GaGa's messages
are protected by transport encryption and Supabase RLS, not by an E2E protocol
whose key exchange, key storage, multi-device key management and server-side
ciphertext handling have been reviewed. That claim should not be made until
those five things are verified.

## 6. Owner checklist before publishing

1. Let `android-repair.yml` compile and test this branch. **The sandbox that
   produced this commit cannot compile Kotlin** (no JDK, no Android SDK), so CI
   is the first real compile.
2. Run `publish-signed-android.yml` to produce the signed APK/AAB.
3. Run `hosting/prepare_android_release.py` so the manifest, download page,
   checksums and `SHA256SUMS.txt` are rewritten from the real bytes.
4. Run `ci/check_public_surface.py` against the deployed site.
5. Walk the ten device items in §5 on at least a Pixel and one aggressive-battery
   OEM (Xiaomi or Samsung).
6. Decide the fate of the 93 `PLANNED` keys: wire them, or hide them.
