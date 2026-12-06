# GaGa 2.8.19 integrated Android release — verified scope and release gates

This branch combines existing GaGa 2.8.18 base, 2.8.19 colors, chat location/wallpapers, home inbox, media reliability, and the sound/notification/Firebase privacy fixes. **Source changes and CI success do not certify a production deployment.**

## Source integrations
- Base chain: PR #164 (2.8.18) → PR #165 (visibility) → PR #167 (location & backgrounds) → PR #168 (home inbox).
- Integrated six reviewed files from PR #166 (media uploads / retry / storage migration) into this branch. Do not overwrite these in a naive merge of #166 later.
- Chat message sound preview is an actual invocation of the Android foreground message audio player; Android Silent / DND is still authoritative.
- Notifications Settings links directly to the existing Android message, group, incoming and missed-call channels. Their sound/vibration behavior is managed by the OS after channel creation.
- ActiveCallService uses GaGa-branded status-bar glyph rather than an old Android stock icon.
- Visible user presence is gated by last-seen privacy at app startup and in the optional Firebase RTDB bridge. No live data or Firebase console settings were modified here.

## Firebase and Google identity
- Public client configuration: Firebase project `oumagachat`, Android applicationId `gagachat.app`. See `ci/backend-public.json` and `ci/verify_firebase_release_config.py`. This is public Android config, **not** an Admin SDK private key.
- App has FCM, Crashlytics, Firebase Auth (Supabase custom-token bridge) and optional Firestore/RTDB mirroring. `FIREBASE_TRANSPORT_ENABLED` defaults to **false**. Do not flip on merely for perceived speed: permissions, membership rules, lifecycle/offline presence and Firestore quotas need independent verification. Supabase remains the system of record.
- **Google account sign-in is NOT active in GaGa Android login yet.** To enable safely: configure the same Google Web OAuth client and an authorized Google provider in Supabase Auth; register debug/release/Play App Signing SHA-1/SHA-256 in Google/Firebase and fetch updated Android config; implement Android Credential Manager Google ID-token login and exchange it with Supabase Auth (not independent Firebase user IDs); test account linking with verified existing emails, account switching and cancellation. The Firebase custom-token bridge should only run *after* Supabase has issued the user session. Do not publish an untested Google sign-in button.
- Previous Firebase Admin SDK private key appeared in a chat. Rotate/revoke compromised Google service-account key in a secure admin console; update `FIREBASE_PRIVATE_KEY` / `FCM_PRIVATE_KEY` in Supabase function secrets after a coordinated cutover; verify push/token-mint after rotation. Never paste private keys or signing passwords into GitHub source, a chat, or APK.
- No Firebase admin console connection was available during this review. Required console checks: enabled Google provider, SHA client registration, FCM API/service-account access, FCM send/receive in foreground/background/terminated, Crashlytics test event, Firebase/Firestore security rules and usage/billing alerts.

## Required end-to-end device tests
1. Fresh install, existing-user update, session restore, sign-out, offline startup, account switch, Android 13–16 notification permission, system Silent/DND/vibrate.
2. FCM on two test accounts: DM/group, friend request, security, incoming voice/video call, missed/cancelled call, tapping correct deep link, no duplicates, channel silencing, notification badges.
3. LiveKit: caller ringback, callee ringtone and vibration, reject/timeout, Bluetooth and wired audio, speaker/mic toggle, video join, screen lock, foreground service and end-call cleanup.
4. Media: one image, album with one failed file, voice note, short/long video, Wi-Fi and metered data, Data Saver, resumed queue, playback with refreshed signed URLs.
5. Location: fixed map pin and manually selected pin, stale cache rejected, foreground live sharing stops on leaving chat; background tracking is **not** implemented.
6. Chat UI: per-chat/global wallpaper, light/dark/theme overrides, avatars, message actions, archived/unarchive, mark all read, hide/Undo and cross-device sync.
7. Accessibility/global: compact 320dp screens, large text, Bengali/Chinese/English layouts, RTL, TalkBack, dynamic type, poor networks, no-account empty states.

## Release gates
- CI must pass both Android repair validation and emulator visual workflow at this branch's latest SHA. Inspect job logs, tests and artifacts; verify actual versionCode and versionName, permissions and icon.
- The CI pipeline can package **unsigned** APK/AAB even when the workflow is green. Do not advertise these as installable production-signed artifacts or submit unsigned AAB to Play.
- Approved keystore **matching the existing app signing identity** must be securely injected via GitHub Actions repository secrets; the pipeline must output a signed APK + compatible AAB and verify SHA-256 / apksigner signature and Play certificate lineage. Never silently change the signing identity.
- Do not blindly rerun historical Supabase migration files that are already applied in production; inspect production migration history first. Supabase must pass security/performance advisor review before deployment.
- Merge in dependency order after testing and resolve any branch divergence. Production rollout is a separate explicit action, ideally via Play Internal Testing → Closed Testing → staged Production rollout.
- Google Play listing, data-safety answers, permissions declarations, company support email, privacy policy and exact purchase/financial claims must match deployed features.

No claim is made that Google login, full background live location, global phone OTP, worldwide calling, or an approved Play Store release is complete.
