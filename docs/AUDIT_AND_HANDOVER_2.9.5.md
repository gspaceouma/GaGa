# GaGa 2.9.5 — Audit, Production Fixes & Handover

**Repository:** `gspaceouma/GaGa` (`main`) · **Branch:** `fix/release-and-production-hardening` · **PR:** https://github.com/gspaceouma/GaGa/pull/1
**Firebase project:** `oumaga-chat-app` (`685284450078`) · **Supabase project:** `fcjgbbmfqdkucfpqjxae`
**App:** `gagachat.app`, versionName 2.9.5, versionCode 88, minSdk 26 / targetSdk 36
**Audit date:** 2026-12-06

---

## 1. Executive summary

The app itself was in better shape than its delivery pipeline. The Android code passed every
in-repo truth guard (110 CI tests, settings-truth registry, Firebase public-config validation), but
the public release surface was broken in three independent ways at once:

1. **Every download and update URL pointed at a repository that no longer exists.** The repo was
   renamed from `omarouma/GaGa` to `gspaceouma/GaGa`, and the old name does not redirect for
   release assets. On top of that, **no GitHub release had ever been published**, so even the
   correct URL had nothing behind it. The website download button, the `/downloads/gaga-latest.apk`
   redirect, the in-app update manifest and the app's own update allow-list were all dead.
2. **The release backend still authenticated against the retired `oumagachat` Firebase project**
   (`101344750542392340895`) and an old API key, while the app and Hosting had already moved to
   `oumaga-chat-app` (`685284450078`). Any signed release upload or preflight would have failed
   authorisation against the wrong project.
3. **`gagachat.app` has no DNS A record.** An illegal apex CNAME to `oumagachat.web.app` plus
   malformed `Host` fields at Namecheap mean the custom domain does not resolve at all. That breaks
   App Links verification and Supabase auth email callbacks on the branded domain. This one is
   owner-side only; no code change can fix it.

All code-side issues are fixed and verified. The APK is published, the redirects resolve, the
publisher identity matches the live project, and the app has a working `.web.app` App Links
fallback so it keeps functioning while the branded domain is down.

---

## 2. What was actually broken (root cause, not symptom)

### 2.1 Downloads 404'd because of a rename **and** a missing release

`firebase.json`, `hosting/firebase.json`, `hosting/public/app-updates/android.json`,
`AppUpdateRepository.kt`, `hosting/release_policy.py`, `hosting/release_upload.ts` and
`android-native/ci/configure_signing_secrets.py` all referenced `omarouma/GaGa`. The repository is
now `gspaceouma/GaGa`; a second repository `gspaceouma/GaGa-` also exists and is *not* the release
target. `gh release list` returned nothing, so `/downloads/gaga-latest.apk` had no artifact to
redirect to even after the owner was corrected.

**Fix:** published release `android-2.9.5` with the verified APK and `SHA256SUMS.txt`, then
repointed every URL, allow-list and mirror at `gspaceouma/GaGa`. The legacy `omarouma` host is kept
in the app's allow-list only so already-installed old builds do not hard-fail; new manifests never
use it.

### 2.2 The release publisher used the wrong Firebase project

`hosting/release_backend_preflight.ts` and `hosting/release_upload.ts` called
`verifyPublisher(..., 'firebase-adminsdk-fbsvc@oumagachat.iam.gserviceaccount.com',
'101344750542392340895')` and minted/checked identity tokens with the old web API key
`AIzaSyDae1gz_…`. The live project is `oumaga-chat-app`, admin identity
`firebase-adminsdk-fbsvc@oumaga-chat-app.iam.gserviceaccount.com`, project number `685284450078`,
client key `AIzaSyAUiTgnC9jP4hNUwOzvWB5iGa6SyAlSoVI`.

**Fix:** both files now use the current project identity and key. The Supabase Edge Functions'
CORS allow-lists gained `oumaga-chat-app.web.app` and `oumaga-chat-app.firebaseapp.com`, with the
legacy `oumagachat` origins retained as fallbacks so old clients are not locked out.
`firebase-token` now defaults to `oumaga-chat-app` when `FIREBASE_PROJECT_ID` is unset.

### 2.3 App Links and auth callbacks depended on a dead domain

The manifest declared `autoVerify` only for `gagachat.app`, and `DeepLinkRouter` only accepted that
host. With the domain unresolvable, Android cannot fetch `assetlinks.json` and Supabase email links
land on a dead host.

**Fix:** added `oumaga-chat-app.web.app` as a second verified host in the manifest and in
`DeepLinkRouter`. The `.web.app` origin serves the same `/.well-known/assetlinks.json`, and it was
confirmed to contain the production signing certificate `C8:C0:2D:08:…`. Auth callbacks now work on
the Firebase Hosting origin while DNS is being repaired.

### 2.4 "Retry synchronization" was a dead Coming Soon row

`SettingsCenterScreens.kt` rendered `ComingSoonRow("Retry synchronization", …)` with no consumer.
The app already had a complete `OutboxScheduler` (WorkManager) with
`enqueueConversationSync()`, `enqueueMediaUpload()` and a 15-minute periodic sync.

**Fix:** injected `OutboxScheduler` into `SettingsCenterViewModel`, added
`retrySynchronization()` that enqueues both work types, and replaced the Coming Soon row with a
real `ActionRow` that confirms "Synchronization queued". This is a genuine feature, not a relabel.

---

## 3. Verification evidence (fresh, not carried over)

| Gate | Result |
|---|---|
| `android-native/ci` unit tests | **110 passed** |
| `hosting/tests` | **32 passed** |
| `check_settings_truth.py` | **passed** (LIVE/PLANNED registry consistent) |
| `verify_firebase_release_config.py` | **PUBLIC_CLIENT_CONFIG_VALIDATED**, project `oumaga-chat-app`, package `gagachat.app`, plan `spark`, capabilities `crashlytics,fcm` |
| APK identity gate (re-downloaded published asset) | **passed**: versionName 2.9.5, versionCode 88, signer SHA-256 `c8c02d08fb92a228eabd06c7a08651a0119e696ed50d97a4f914a709f84a1d91` |
| `check_public_surface.py` | `update-manifest` **PASS**, `download` **PASS** (52,020,944 bytes, sha256 `c24ef4d6…`); `app-link-host` and `auth-callback` **FAIL** — DNS only |
| Live release | `android-2.9.5`, published 2026-12-06T15:07:43Z, assets `uploaded`, digest `sha256:c24ef4d6…` |
| Live redirect | `https://oumaga-chat-app.web.app/downloads/gaga-latest.apk` → **302** → GitHub asset, `accept-ranges: bytes` |
| Live manifest | `https://oumaga-chat-app.web.app/app-updates/android.json` serves 2.9.5 / 88 with matching sha256, size and signing cert |

The APK's registered Firebase OAuth SHA-1 (`306feb31…`) and SHA-256 (`c8c02d08…`) match the
production signing key, and the Play App Signing certificate (`b5fd2c33…`) is also registered, so
both direct-install and Play-installed builds are covered.

---

## 4. Firebase production state

Verified live through the Admin SDK, not inferred from repo files:

- Project `oumaga-chat-app` is **ACTIVE**, display name "Oumaga-org".
- Android app `1:685284450078:android:5c09355b760faa9fa5730f` (`gagachat.app`) is **ACTIVE** with
  the production and Play signing hashes registered.
- A web app exists; Hosting site `oumaga-chat-app` serves `https://oumaga-chat-app.web.app`.
- Auth: email provider enabled; **Google provider is not enabled**. `authorizedDomains` now covers
  `localhost`, `oumaga-chat-app.firebaseapp.com`, `oumaga-chat-app.web.app`, `gagachat.app`,
  `www.gagachat.app` and `oumaga.org`.
- Hosting domains: `gagachat.app` shows `CERT_ACTIVE` but `DNS_MISSING` and
  `DOMAIN_VERIFICATION_LOST`; `oumaga.org` shows `CERT_PENDING` / `DNS_MISSING`. Both are DNS
  problems, not Firebase problems.
- Build config is generated from `android-native/ci/backend-public.json`, which is the single source
  of truth and carries only public client values. No Admin SDK key material is in the repository,
  the APK, or any published artifact.

**Google Sign-In is deliberately still disabled.** `GoogleCredentialSignIn.enabled = false` and
`google_sign_in: false` in the capability manifest are honest: the Firebase Google provider is off
and Supabase's Google provider is not configured. Turning it on without completing both sides would
produce a button that fails at runtime, which is exactly the class of bug this audit was meant to
remove.

---

## 5. Owner-side actions that remain (cannot be done from code)

### 5.1 Fix DNS for `gagachat.app` — highest priority

At Namecheap, in the `gagachat.app` zone:

1. **Delete** the CNAME at the apex pointing to `oumagachat.web.app`. An apex CNAME is illegal and
   is why the name has no A record.
2. **Delete** the malformed records whose Host field contains the full domain instead of `@`.
3. Add the Firebase Hosting records exactly as the console specifies for site `oumaga-chat-app`
   (typically `A` records to `151.101.1.195` and `151.101.65.195`, plus `CNAME www →
   oumaga-chat-app.web.app`).
4. Re-run Firebase domain verification for `gagachat.app` and wait for `CERT_ACTIVE` /
   `DNS_MATCH`.
5. Confirm with `dig +short gagachat.app A` and re-run
   `python3 android-native/ci/check_public_surface.py`; `app-link-host` and `auth-callback` should
   flip to PASS.

Full step-by-step context is in `docs/DNS_OUTAGE_GAGACHAT_APP_2026-12-06.md`.

### 5.2 Device-level checks that need real hardware

- Send a real FCM push to a release-signed install (the repo only proves configuration).
- Trigger a Crashlytics test crash and confirm it appears in the console.
- Verify App Links by opening `https://gagachat.app/...` and `https://oumaga-chat-app.web.app/...`
  on a device with the release build installed.
- Exercise "Retry synchronization" with the device offline, then online, and confirm the outbox
  drains.

### 5.3 Credential hygiene

- The Admin SDK service-account key supplied for this audit should be **rotated** now that setup is
  complete, and the new key stored only in the Supabase function secrets and CI secret store.
- Confirm no copy of the key exists in shell history, CI logs or chat transcripts.

### 5.4 Optional, when product wants it

- Enable the Firebase Google provider, configure Supabase's Google provider with the same client,
  verify account linking, then flip `GoogleCredentialSignIn.enabled` and `google_sign_in: true`
  together.
- Publish an AAB to Play if the Play channel is meant to be live; the manifest currently advertises
  `versionCode 0` for Play, which is accurate (nothing published).

---

## 6. How to cut the next release

1. Bump `versionName` / `versionCode` and update `hosting/public/app-updates/android.json`.
2. Build with the production signing properties (`GAGA_RELEASE_*`), then run
   `python3 android-native/ci/verify_apk_identity.py --apk <apk> --expect-version <v> --expect-code <c>`.
3. Create the GitHub release under tag `android-<version>` in `gspaceouma/GaGa` with the APK and
   `SHA256SUMS.txt`.
4. Update the `/downloads/*` redirects in both `firebase.json` files to the new tag.
5. Run `python3 hosting/check_download_targets.py --expect-version <v>` and
   `python3 android-native/ci/check_public_surface.py`.
6. `firebase deploy --only hosting --project oumaga-chat-app`.

---

## 7. Files changed in this pass

Android: `AndroidManifest.xml`, `DeepLinkRouter.kt`, `AppUpdateRepository.kt`,
`SettingsCenterViewModel.kt`, `SettingsCenterScreens.kt`, `configure_signing_secrets.py`.

Hosting/release: `firebase.json`, `hosting/firebase.json`, `hosting/public/app-updates/android.json`,
`hosting/release_policy.py`, `hosting/tests/test_release_urls.py`, `hosting/release_upload.ts`,
`hosting/release_backend_preflight.ts`.

Supabase functions: `firebase-token/index.ts`, `livekit-token/index.ts`, `translate-message/index.ts`.

Docs: `README.md`, `hosting/SEO_SEARCH_CONSOLE.md`, `firebase/FIREBASE_SUPABASE_RULES_REPAIR.md`,
`firebase/FIREBASE_PLAY_RELEASE_STATUS.md`, `supabase/BACKEND_SETUP.md`,
`docs/FIREBASE_STAGED_MIGRATION_PLAN.md`.

---

## 8. Bottom line

The app was not "unfinished" so much as **unshipped**: the code was passing its own gates while the
release path pointed at a dead repository, the publisher trusted a retired project, and the branded
domain had no DNS. Those are now fixed and proven end to end, with one real feature ("Retry
synchronization") implemented rather than faked. The only remaining blocker to a fully green public
surface is the Namecheap DNS repair, which requires the domain owner.
