# GaGa staged Firebase migration — phase plan and safety boundaries

**Status:** Android client on `oumagaorg` (second migration, 2026-12-09); Hosting unchanged  
**Target Android Firebase project:** `oumagaorg`  
**Target project number:** `1091499731107`  
**Target Android app ID:** `1:1091499731107:android:15783ac4008c977af9f716`  
**Android package:** `gagachat.app`  
**Previous Android project (still provisioned):** `oumaga-chat-app` (`685284450078`)  
**Legacy Firebase project:** `oumagachat`  
**Hosting project:** `oumaga-chat-app` (unchanged; the `gagachat.app` site and DNS live there)  
**Supabase project:** `fcjgbbmfqdkucfpqjxae` (remains authoritative)

> **2026-12-09 update.** The Android client moved a second time, from
> `oumaga-chat-app` to `oumagaorg` (the OumaGa.org Analytics/FCM project). Only
> the client identity block in `android-native/ci/backend-public.json` changed.
> Hosting deliberately did **not** move; it is tracked by the separate
> `firebase_hosting_project` field so the two can differ without drifting. See
> "Phase 1b" below.

## Objectives

Move the Android app's Firebase client services to the new Firebase project in reversible stages, without replacing the Android application, changing Supabase user identities, migrating Supabase-owned data, or interrupting the existing website.

This is not a full backend rewrite. Supabase remains the system of record for users, profiles, chats, wallet data, device registration and media. LiveKit remains the calling provider.

## Current repository facts

- `android-native/ci/backend-public.json` already identifies the new Android Firebase project and declares the Spark capability set.
- `android-native/ci/prepare.py` generates the public Android `google-services.json` from that file. The generated file is not an Admin SDK credential.
- `android-native/ci/verify_firebase_release_config.py` checks the generated client identity and deliberately validates Hosting against the separate `firebase_hosting_project` field.
- Root `.firebaserc`, root `firebase.json` and `hosting/firebase.json` now all target `oumaga-chat-app`. The Hosting migration has been completed in the repository; see `docs/DNS_OUTAGE_GAGACHAT_APP_2026-12-06.md` for the outstanding DNS work that must accompany it.
- Supabase Edge Functions currently read Firebase Admin credentials from server-side secrets. The token-mint function has a legacy `oumagachat` fallback and legacy Firebase Hosting origins; the FCM sender reads one project credential set and selects device tokens from `user_devices`.
- The app's Firebase transport / mirror path is optional and disabled by default. Do not enable Firestore or Realtime Database as part of this migration.
- A configured `storage_bucket` value in the Android client config is not proof that Cloud Storage is enabled or available on Spark. GaGa media remains on Supabase Storage.

## Non-negotiable safety rules

1. Do not delete, disable or rename the old Firebase project or its service accounts during migration.
2. Do not replace production Supabase secrets until new-project credentials pass isolated tests.
3. Do not change Supabase Auth, PostgreSQL schema, RLS, Storage buckets, Realtime, wallet ledgers or LiveKit configuration as part of Firebase client cutover.
4. Do not copy Firebase Admin private keys into Git, Android assets, `google-services.json`, APK/AAB artifacts, issue comments or chat.
5. Do not migrate Firebase Auth users unless an explicitly enabled Firebase Auth feature is proven to contain production identities that GaGa depends on. Supabase Auth remains the account identity source.
6. Do not enable Firestore, RTDB, Firebase Storage, Firebase Google Sign-In or other capabilities just because they appear in the Firebase console.
7. ~~Do not change Firebase Hosting.~~ **Superseded 2026-12-06.** Hosting has been migrated: `gagachat.app` is attached to the `oumaga-chat-app` site, and `firebase_hosting_project`, `.firebaserc` and both Hosting config files now agree on `oumaga-chat-app`. The remaining work is DNS, not configuration — the apex currently has no address record at all.
8. Do not merge or publish a candidate until CI, backend integration tests and physical-device acceptance checks pass.

## Phase 1 — Repository guardrails (this PR)

- Record the target/legacy project split and migration boundaries.
- Add regression tests that require the Android Firebase project ID, project number and app ID to match the supplied target.
- Assert that root Hosting config, nested Hosting config and `.firebaserc` all agree with `firebase_hosting_project` (now `oumaga-chat-app`).
- Assert that the Supabase project URL and public client configuration remain unchanged.
- Make no production secret, Firebase console, Supabase database or Hosting changes.

## Phase 1b — Second Android client migration: `oumaga-chat-app` → `oumagaorg` (2026-12-09)

The owner supplied a new Firebase/Google Analytics project, `oumagaorg`
(project number `1091499731107`), with an Android app registered for
`gagachat.app`. The client identity block was moved to it and the change is
already in the repository. What changed and what did not:

- **Changed — Android client only.** `android-native/ci/backend-public.json`
  now carries `project_id: oumagaorg`, `gcm_defaultSenderId: 1091499731107`,
  `google_app_id: 1:1091499731107:android:15783ac4008c977af9f716`, the new Web
  API key, and `google_storage_bucket: oumagaorg.firebasestorage.app`.
  `ci/prepare.py` regenerates `google.gradle`/`google-services.json` from that
  file, so the generated client is reproducible rather than hand-edited.
- **Cleared OAuth.** The new project has no Android OAuth client and Google
  sign-in is not provisioned (`firebase_auth` and `google_sign_in` are both
  `false`). `oauth_client_id`, `android_oauth_clients`,
  `pending_android_oauth_clients`, `provisioned_oauth_client_id` and
  `provisioned_android_oauth_clients` are therefore empty. The two tests that
  previously assumed a populated OAuth set are now capability-aware: full
  certificate coverage is mandatory again the moment a client exists or
  `google_sign_in` is switched on.
- **Unchanged — Hosting.** `firebase_hosting_project` stays `oumaga-chat-app`.
  The `gagachat.app` Hosting site, its custom domain and its DNS are attached to
  that project; moving the Android client does not move the website. The
  regression test now asserts that the Android target and the Hosting target may
  differ, but that `.firebaserc`, the root `firebase.json` and
  `hosting/firebase.json` must still agree with each other and with
  `firebase_hosting_project`.
- **Unchanged — backend and data.** Supabase remains the system of record;
  no schema, RLS, Storage, Realtime, wallet or LiveKit change accompanies this
  migration. Firebase Auth, Firestore and RTDB stay disabled.
- **Unchanged — old projects.** `oumaga-chat-app` and `oumagachat` remain
  provisioned. No project, service account or key was deleted.

**Verification performed for this phase.** The supplied client configuration was
checked against the Firebase install-identity endpoint: the FID token carries
project number `1091499731107`, and the API key is accepted by Google's key
validation endpoint (a deliberately bogus key is rejected). Firebase Auth on
`oumagaorg` returns `CONFIGURATION_NOT_FOUND`, which is consistent with the
empty `oauth_client` list and confirms sign-in is not silently half-enabled.
`ci/verify_firebase_release_config.py` passes with `project=oumagaorg`,
`plan=spark`.

**Exit gate:** `python3 -m unittest discover -s android-native/ci` is green, the
generated `google-services.json` matches the supplied console download, and the
release build initializes FCM/Crashlytics against `oumagaorg`. Device acceptance
(FCM token + Crashlytics test event) remains an owner step, as in Phase 2.

## Phase 2 — New Firebase project readiness (console work; no production cutover)

Verify in the new project:

- Android app registration matches package `gagachat.app` and the supplied Firebase app ID.
- FCM is enabled and the project can issue Android registration tokens.
- Crashlytics is enabled and the Android app can upload a test event.
- Current debug, release and Play App Signing certificate fingerprints are registered wherever required by enabled Google/Firebase features.
- API key restrictions are appropriate for the Android app and required APIs.
- The project remains on Spark.
- Service-account key policy is understood. Prefer keyless Workload Identity Federation for GitHub Actions where supported. If Supabase Edge Functions need a service-account credential, choose an approved server-side identity mechanism; do not weaken an organization-wide policy merely to obtain a JSON key.

**Exit gate:** a test-only app installation can obtain a token from the new FCM project, and a test Crashlytics event is visible. No production sender secrets have changed.

## Phase 3 — Backend dual-project capability

Implement backward-compatible server-side support before switching clients:

- Add an explicit Firebase project identity to device-token registration (for example, `firebase_project_id`) with a safe default for existing rows.
- Preserve existing `user_devices` rows and old tokens. Do not mass-delete or relabel tokens.
- Extend the push dispatcher to select credentials by the stored token project identity. Old-project tokens continue to use old-project credentials; new-project tokens use new-project credentials.
- Keep the old FCM sender available during the overlap period.
- Make the Firebase custom-token bridge's target project explicit and remove implicit legacy defaults only after call sites and deployment secrets are updated.
- Review CORS/allowed origins independently. The website remains on old Hosting, so its existing origin must continue working; add new origins only if an actual new client origin is introduced.
- Keep all private credentials in Supabase secrets or an approved identity provider. Never expose them to the Android app.

**Exit gate:** automated tests prove correct routing for old-project tokens, new-project tokens, revoked tokens, missing project metadata and unavailable credentials. A dry-run must not send messages.

## Phase 4 — Android client cutover candidate

- Generate `google-services.json` from `ci/backend-public.json`; do not hand-edit generated files.
- Verify package, Firebase app ID, sender/project number and API key match the Firebase console download.
- Confirm Firebase Messaging token refresh registers the token and project identity with Supabase.
- Confirm Firebase Auth bridge remains disabled unless explicitly required and tested.
- Confirm no Admin SDK JSON/private key is bundled in the APK/AAB.
- Preserve app signing identity, versioning policy, Supabase configuration and LiveKit behavior.

**Exit gate:** candidate build passes unit tests and installs as an in-place update over the current signed GaGa build. Existing Supabase session and chat history remain intact.

## Phase 5 — Controlled rollout and observation

- Release first to internal testers and a small opt-in cohort.
- Verify new-project FCM delivery in foreground, background and terminated states, including incoming call notifications and deep links.
- Verify legacy installations continue receiving notifications through the old sender.
- Monitor FCM failures, token refresh, notification latency, Crashlytics and backend error rates.
- Expand gradually only after the agreed observation window and acceptance thresholds.
- Keep the old Firebase project and sender credentials during the rollback window.

## Phase 6 — Retirement (separate approval)

Only after the old-project device population has drained and production owners approve:

- Confirm no active devices still require old-project FCM delivery.
- Confirm no Firebase Auth bridge, admin cleanup, website or other service still depends on the old project.
- Revoke only obsolete exposed keys after replacement credentials are verified.
- Retire old FCM sender credentials in a separately reviewed change.
- Keep Hosting on `oumaga-chat-app` (its current, migrated home) unless a distinct Hosting migration is planned and tested.

## Rollback

If new-project FCM or app initialization fails:

1. Stop rollout; do not delete new or old resources.
2. Keep the Supabase database and user sessions untouched.
3. Use the previous signed production build for rollback where signing/version policy permits.
4. Keep both FCM senders available and route tokens by their recorded project identity.
5. Restore the previous client configuration only through a reviewed build; never hot-edit production secrets to point mismatched tokens at the wrong FCM project.
6. Preserve logs and token metadata for diagnosis.

## Acceptance checklist

- [ ] New Firebase console project/app identity verified.
- [ ] Spark plan confirmed; no unapproved billing upgrade.
- [ ] New FCM token obtained and test push received.
- [ ] Crashlytics test event received.
- [ ] Dual-project token schema and routing tests pass.
- [ ] Old-project devices continue receiving pushes.
- [ ] New-project devices receive pushes.
- [ ] Supabase Auth/session/chat/wallet/storage remain unchanged.
- [ ] LiveKit audio/video calling remains unchanged and passes device tests.
- [ ] Website and all Hosting mappings remain on `oumaga-chat-app` (the `gagachat.app` site).
- [ ] Signed in-place update and rollback tested.
- [ ] Production cutover explicitly approved.

## Explicitly out of scope for this PR

This PR does not modify Firebase console settings, create service-account keys, change Supabase secrets, apply database migrations, enable Firebase Auth/Firestore/RTDB/Storage, move Hosting, rebuild or publish the Android app, or cut over production traffic.
