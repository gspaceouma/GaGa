# GaGa 2.8.19 — first Google Play app submission gate

> **HISTORICAL — SUPERSEDED.** This is the dated record of the *first* submission
> gate (2026-10-26, 2.8.19 / versionCode 74). It is kept for audit trail only and
> is **not** the current checklist. For the current release (2.14.0 /
> versionCode 94) use [`console-kit/UPLOAD-CHECKLIST.md`](console-kit/UPLOAD-CHECKLIST.md).

**Evidence date:** 26 October 2026 (Bangladesh time).  
**Repo:** `omarouma/GaGa`, release candidate `release/gaga-2.8.19-integration-audit`.  
**Package ID:** `gagachat.app`.  
**Android version:** 2.8.19, `versionCode = 74`, target API 36.

## Play Console evidence
- The owner's **personal developer account** dashboard shows "Create your first app". There is no GaGa app record in that account on the screenshots supplied.
- The contact email and phone have verification checkmarks. This does **not** prove account identity/device verification or production access has been completed.
- **First owner action:** Play Console → Home → **Create app** → English → name *GaGa Chat: Messages & Calls* → App → Free (subject to product choice) → verified support contact → declarations and app-signing terms. Select **Create app**.
- Next set up App content (Data safety, content rating, target audience, privacy policy, account deletion, advertising and permission declarations) and store listing. Record the *actual* Play Console prompts and unresolved policies instead of guessing.
- New personal developer accounts created after 13 Nov 2023 must ordinarily run closed testing with **12 opted-in testers for 14 continuous days**, then apply for production access. The account's Dashboard will show specific eligibility.
- First upload: **signed .aab** to Internal testing and then Closed testing; do **not** publish Production before access and approvals.

## Signing decision — BLOCKING
- Repository's public production signing pin: SHA-256 `a51b9841779b2bcfd655a46904ca7735355414f2b0842d690981bf68d62020e9`.
- Earlier directly installable phone-test APKs were signed with **different** certificate SHA-256 `749d2475e3f7999566910df947f43ab91461caad48149d359831465fcfaf03b2`.
- The new Play Console has no app yet, so the **upload key / Google Play app-signing certificate** relationship is not established there. A Play upload-key certificate is distinct from Google's app-signing certificate; do not infer either from Firebase's SHA registration.
- Existing GitHub Actions `android-repair.yml` requires `GAGA_RELEASE_KEYSTORE_BASE64`, `GAGA_RELEASE_STORE_PASSWORD`, `GAGA_RELEASE_KEY_ALIAS`, and `GAGA_RELEASE_KEY_PASSWORD` secrets and validates the keystore against the **A51B** pin. On normal PR builds, it deliberately produces **unsigned** APK/AAB when those secrets are absent.
- Do not rotate existing app-signing identities, change the pinned fingerprint, or upload bundles signed with a mismatched test key without a deliberate compatibility and package-ownership decision. Existing sideload installs require compatible signatures to update without uninstall.
- All private signing credentials must be supplied only via protected GitHub Actions secrets or a local secure signer; **never commit or paste them into chat**.

## Android/backend check
- `#175` automatic-update scheduling, notification dedup, Android 14+ call permission and ringtone previews merged into 2.8.19 integration after successful CI on its branch.
- `#173` combined release candidate remains **DRAFT** until integrated-commit CI, actual signed package validation, privacy/security review and device QA.
- Supabase live: `send-fcm-push`, `create-call`, `firebase-token`, `livekit-token` and `delete-account-secure` deployed. Their presence does not prove reliable end-to-end delivery or call audio.
- Supabase `messages`, `notifications`, `profiles`, `user_devices` checked with RLS enabled; `chat-media` private and `avatars` public.
- Outstanding Supabase security advisor items include SECURITY DEFINER RPC review and leaked-password protection. Do not blanket-change production permissions.
- Firebase server credential previously shared in conversation should be rotated and dependent push secrets updated/validated securely.
- Test on **two real Android phones** (including locked/background/terminated-not-force-stopped) with independent accounts: sign-in, DM/group, photos/videos/voice notes, call ringback/ringtone, call accept/reject, notification channels, account switching, FCM direct links, privacy, account deletion.

## Store listing and policy blockers
- Updated copy: `android-native/play/store-listing.md` (2.8.19). Previous text contained 2.8.14 release notes and unverified marketing claims.
- Pre-existing assets: `icon-512.png`, `feature-graphic-1024x500.png`.
- Pending **2–8 real release screenshots**; do not use mockups or real users' private data.
- Privacy policy and account deletion details must be publicly accessible and consistent with in-app behavior. Verify `https://gagachat.app/privacy.html` through a normal device browser before submission.
- Data safety must declare actual contacts, user content/media, locations, identifiers, crash logs, Firebase/Supabase/LiveKit processing, retention and deletion. No unsupported E2EE/privacy claims.
- Test account credentials must be available **privately to Play reviewers** if authentication is required. Never publish them in the repository.

## Official sources
- https://support.google.com/googleplay/android-developer/answer/9859152
- https://support.google.com/googleplay/android-developer/answer/14151465
- https://support.google.com/googleplay/android-developer/answer/9842756
- https://support.google.com/googleplay/android-developer/answer/9859348

**Status:** Android code candidate staged, Play developer account exists, **Play app not yet created**, signed Play-compatible bundle and production access **not yet verified**, not published.
