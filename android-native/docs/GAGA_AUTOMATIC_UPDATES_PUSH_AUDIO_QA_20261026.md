# GaGa 2.8.19 — automatic updates, push and sounds verification

**Branch:** fix/gaga-update-push-call-alerts-20261026  
**Scope:** Android native; review into 2.8.19 release candidate #173. No production Play upload or silent installation.

## What is implemented
- Device automatic-update preference now actively schedules/cancels WorkManager (12-hour network-constrained job and initial check). The setting is on by default; when off no periodic/background update check remains queued. Manual checks from App update still work.
- Incoming `app_update` FCM messages use the same authoritative registry lookup, dismissal and last-notified deduplication as periodic checks. Push URLs/version strings are never trusted to select an APK.
- Android 14+ Notifications Settings shows whether full-screen incoming-call permission is allowed and links to the OS-managed permission screen. If not allowed, Android may show a heads-up notification instead.
- Settings exposes 2.5-second **GaGa bundled incoming ringtone** and **outgoing ringback** previews. The real call sound player owns the preview, uses the configured call-audio preferences, doesn't start while another call tone is active, and stops after the preview. Existing Android channel controls manage direct/group messages, incoming call and missed-call sounds.
- The master notification switch now correctly describes that it affects message and call notifications.
- No signing keystore, Firebase Admin credentials, Supabase policies or Play app signing were changed.

## Android constraints that cannot be bypassed
- Android notification permission (13+) and channel importance/sounds must be allowed by the user; previously created notification channels preserve OS-selected settings after an app upgrade.
- Full-screen incoming-call access is an Android 14+ special access for calling apps; **only users/OS can grant or revoke it**. Source: https://source.android.com/docs/core/permissions/fsi-limits
- FCM data-only pushes require the proper Firebase service account, reachable FCM tokens, a valid signed-in Supabase user, internet and vendor push delivery. Android and OEM power managers may defer network work. Force-stopped apps cannot guarantee push delivery.
- WorkManager periodic jobs are *best effort*, not real-time, with OS scheduling flex/Doze constraints. Source: https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work
- Direct-install APK updates must be signed with the existing app certificate, and Android will require user action. Play installs should use Play-managed auto updates / in-app update approval; this PR does not silently install APKs.
- Background call notification sound is selected through Android channel settings. The app's own bundled ringtone/ringback runs in the active call UI.

## Physical test matrix — use two separate Android devices
1. **Settings:** Auto check ON and OFF, relaunch, inspect WorkManager. Manual check always possible. If no published release exists, no update notification should appear.
2. **FCM:** Register token as account A, send from B, test direct/group notifications in foreground, background, terminated (not force-stopped); test account switch A→B and reject stale A alerts.
3. **Message sounds:** DM and group notification channels have independent Android-selected tones. Mute in-app and check that the notification is silent; test message sound preview under Normal/Silent/DND.
4. **Calling:** A calls B while B is unlocked, locked, on mobile data and with app process not running. Confirm caller identity, ringtone, vibration, heads-up/full-screen, accept, cancel, missed-call history, and incoming-call notification cleared after answer/end.
5. **Calling permissions:** Android 14+ FSI allow/deny flows; denied must still show permitted heads-up behavior. POST_NOTIFICATIONS deny and per-channel silent behavior.
6. **Call audio:** Preview incoming/outgoing tone, verify each stops automatically; real outgoing ringback ends after connect; real incoming ring stops on accept/reject/hang-up/timeout.
7. **Auto updates:** Publish a future test-version in registry only if appropriately signed and deliberately staged; ensure one notification per version, not one per FCM push and periodic check.
8. **Battery/privacy:** DND, vibration-only, quiet modes, logout/remote session revoke, low battery, OEM restricted background, no sensitive lock-screen message text.

## Release gate
CI Android build and unit tests plus two-device acceptance tests are mandatory. A GitHub compilation success is not proof of terminated-app FCM delivery or actual ringing on the phone. `PR #173` remains draft until these scenarios pass.
