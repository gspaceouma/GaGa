# GaGa Google Account Login — staged native Android integration

**This feature is deliberately disabled** in `GoogleCredentialSignIn.enabled`.
The current email/password and email OTP login remain unchanged.

## Implemented in this branch
- AndroidX Credential Manager + Google's `googleid` library, stable pinned versions.
- Native user-triggered Google account selection via `GetSignInWithGoogleOption`, using the Google **Web OAuth client ID** emitted by the `google-services` Gradle plugin.
- 256-bit random nonce, SHA-256 hash sent to Google and original nonce sent to Supabase Auth; Google ID token exchanged by Supabase's `/auth/v1/token?grant_type=id_token` with `provider=google`.
- The only durable login is the resulting **Supabase Auth session**. The existing optional Firebase bridge can then mint a Firebase custom token with the same Supabase user ID; the app does not create independent Firebase Google Auth users.
- OAuth login uses `runAuth(newAccount=null)`, allowing existing profile/onboarding checks instead of falsely treating Google users as new.
- Empty/cancelled Google credential requests do not remove an existing email-login session.
- Unit test verifies SHA-256 behavior and the default-off gate.

## Required console and acceptance checks BEFORE enabling
1. Supabase Auth → Providers → **Google**: enable native Google ID-token sign-in. Configure the authorized Web OAuth client ID and secret in the Supabase admin console, never the APK. Confirm the project uses the correct Google OAuth identity and provider secrets.
2. In Google Cloud / Firebase: register the exact Android package `gagachat.app` and correct release, debug, and **Google Play App Signing** certificate fingerprints. Confirm the associated Web OAuth client ID matches generated `default_web_client_id`; refresh public Android config only after registrations are correct.
3. Confirm Google consent screen publishing/verification status and required privacy-policy URL. Comply with Google identity policies. Do not put the OAuth client secret in the native application.
4. Test verified-email automatic account linking against an existing GaGa account: after Google login the Supabase user ID MUST remain unchanged and all chats, wallet history, contacts and notifications must remain accessible. Reject mismatches rather than silently merging identities.
5. Test new-user onboarding, revoked Google credentials, user cancellation, no Google Play Services, offline use, account-switching, token refresh, repeated login and signing out on multiple physical Android devices.
6. Rotate the previously exposed Firebase Admin SDK service-account key before asserting Firebase-related security readiness. This is unrelated to Google OAuth but part of the production release.
7. Only after checks 1–6, intentionally enable `GoogleCredentialSignIn.enabled` in a reviewed PR, run release CI, sign the existing app identity, run a real-device smoke test, then release gradually.

**Do not disable Supabase nonce verification to make login appear to work.** If provider settings or certificate ownership are unverified, leave the Google login button hidden.

Reference: https://developer.android.com/identity/sign-in/credential-manager-siwg-implementation
Supabase: https://supabase.com/docs/guides/auth/social-login/auth-google
