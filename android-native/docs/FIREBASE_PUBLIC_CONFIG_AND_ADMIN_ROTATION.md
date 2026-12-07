# GaGa Firebase Android public configuration and Admin key rotation

## Verified identity (public)
- Firebase project ID: `oumaga-chat-app`
- Android package: `gagachat.app`
- Firebase Android App ID: `1:685284450078:android:5c09355b760faa9fa5730f`
- The uploaded Firebase Console export is preserved as `ci/google-services-reference.json` for reference only. It has the production package and OAuth registrations, but not the debug package.
- Builds must continue to generate `app/google-services.json` with `python3 ci/prepare.py` from `ci/backend-public.json`; that generated file includes both production and debug package entries. The reference export is not the build input.
- Google Sign-In remains deliberately disabled in the app until the Supabase provider and account-linking flow are verified. The presence of OAuth clients in the reference export does not enable sign-in.
- The Firebase console now holds three Android OAuth clients and one web client. They are recorded in `ci/backend-public.json` under `firebase.provisioned_oauth_client_id` and `firebase.provisioned_android_oauth_clients`, **not** under `oauth_client_id` / `android_oauth_clients`. Supabase Auth reports `google: false` on `/auth/v1/settings`, so a sign-in button would fail; the split keeps the build config free of OAuth clients while preserving the registrations so enabling sign-in is a two-field move rather than a console round-trip.
- The three registered certificates are the debug keystore (`10de8396…`), the active production upload key (`306feb31…`) and the Play App Signing deployment key (`b5fd2c33…`). `ci/test_firebase_public_client_config.py::ProvisionedOAuthRegistrationTest` fails if any verified or pending signing channel lacks a client, so a future key rotation cannot silently strand a channel with `DEVELOPER_ERROR (10)`.
- To enable sign-in: turn on the Google provider in Supabase Auth, copy `provisioned_oauth_client_id` to `oauth_client_id` and `provisioned_android_oauth_clients` to `android_oauth_clients`, set `firebase_capabilities.google_sign_in` to `true`, run `python3 ci/prepare.py`, and flip `GoogleCredentialSignIn.enabled` to `true`.
- All entries in the reference file are public Android client configuration. No Firebase Admin SDK credential belongs in the repository or Android app.

## Action needed: exposed Admin SDK key

A Firebase Admin service-account key was shared as an attachment. Treat it as exposed. **Do not copy it or any replacement key into GitHub, a built APK/AAB, a CI artifact, a log, or another chat.**

> **Status: still outstanding.** A second Admin SDK key (`oumaga-chat-app-firebase-adminsdk-fbsvc-12ed5078c5.json`, project `oumaga-chat-app`, service account `firebase-adminsdk-fbsvc@oumaga-chat-app.iam.gserviceaccount.com`) was shared again. It has deliberately **not** been added to the repository, and `ci/test_firebase_public_client_config.py` asserts that no `private_key` / `BEGIN PRIVATE KEY` material appears in any committed Firebase config. The rotation steps below still apply to this key.

1. In Google Cloud Console for `oumaga-chat-app`, go to **IAM & Admin → Service Accounts → the Firebase Admin service account → Keys**.
2. Arrange a secure rotation: create a new key in the authorized console; store it only in an approved secret store. Minimize the overlap between new and old keys.
3. Update the existing GaGa Supabase Edge Function secrets **`FIREBASE_PRIVATE_KEY`** (used by `firebase-token`) and **`FCM_PRIVATE_KEY`** (used by `send-fcm-push`). Their corresponding client-email and project-id settings must identify the active service account. If the new key belongs to the same account, email and project do not change.
4. Test an authorized Firebase custom-token mint/login and the authenticated FCM sender's **dry-run configuration check**, then test a real push on a consenting test device. Avoid logging tokens or credentials. Redeploy the functions if necessary to pick up revised secrets.
5. **Disable/delete the exposed private-key ID immediately after cutover**, or immediately if a safe cutover is not available. Inspect IAM key usage and Cloud Audit Logs for unexpected activity. Revoke any other unauthorized keys.
6. Lock down who can create new service-account keys; prefer workload identity or short-lived credentials rather than long-lived JSON keys for server use when supported.

GaGa's Supabase production project remains `fcjgbbmfqdkucfpqjxae`; this public Android configuration update does not change that database or touch existing users.

## Release gates
- Run `python3 android-native/ci/prepare.py` and both Firebase public-config tests.
- Run Android build/visual CI and confirm FCM registration after install.
- A configuration change does not publish an APK; every production build still requires signing, verification and device QA.
- Firebase Hosting is a separate web deployment; configuring `google-services.json` does not deploy the native APK.
