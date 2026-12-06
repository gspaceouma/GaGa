# Firebase and Google Play release status — 28 October 2026

Project: `oumaga-chat-app` (`685284450078`). Android package: `gagachat.app`.
Current direct APK: 2.9.5, version code 88. Website: https://gagachat.app/download.

## Verified live

- Firebase Android registration matches the application's public build configuration.
- Email, phone-number and Google authentication providers are enabled. Enabling a
  provider does not prove its complete Android sign-in flow works.
- The existing website APK and its 2.8.20 replacement use certificate
  `dd6b6f166100e0db29a3f58af7439f5065c0148632d78ca5cd1d1a585a19af13`.
  Its SHA-1 and SHA-256 are registered in Firebase. The supplied internal-sharing
  certificate SHA-1 `10de83966c5e2bcde5d85aec2bec2f8042205cb4` and SHA-256
  `d8c4c3ee2a9da5317b919a88f4e44b1f9bbd8860f721876c8bb63056371bddb8`
  were missing and have now been added for testing. The refreshed public Android
  configuration has five registered OAuth clients, synchronized into source.
- Firebase Cloud Messaging accepted a `validate_only` request with the supplied
  administrative credential. No notification was sent to any user. This does not
  prove device delivery. A separate live `send-fcm-push` configuration check using
  its actual deployed credentials also returned success with `sent: 0`. The
  Firebase bridge project/issuer configuration was present and its private key
  parsed successfully; a real user session/token exchange is still untested.
- Realtime Database rules match the reviewed source, including deny-by-default
  root access and owner-only presence writes.
- Firebase Hosting serves the 2.8.20 home/download pages and update registry.
  The public APK's size and SHA-256 were verified after following the website link.
- Billing is disabled. No Cloud Storage bucket is provisioned. GaGa's existing
  Supabase storage continues to serve media and executable release files.
- The composite indexes returned by the Firestore API were all READY; this is
  not evidence that every application query has a matching index. Comparing the
  source declarations found missing message sender/timestamp and typing indexes,
  plus missing collection-group timestamp indexing. Creation was denied with
  HTTP 403. The owner must grant index administration permissions before these
  can be deployed; no existing indexes were removed. The timestamp declaration
  is corrected to a single-field collection-group override, preserving all
  three existing collection-scoped modes. All 47 previously deployed composite
  indexes are preserved in source alongside the two missing declarations, so
  the repaired catalog does not drop legacy query definitions.

## Rules deployment

The audit found the live Firestore rules dated 7 October. They allowed creation
of profile privilege flags and client-invented chat membership. The hardened
GitHub rules deny both. The exact current rules blob and emulator test file
match successful GitHub emulator run
https://github.com/omarouma/GaGa/actions/runs/39600194379.

The hardened rules were compiled, deployed and read back through the Rules API.
The active ruleset is `fce23500-45b9-49fe-861e-830a94dd26c5`; its deployed source
matched GitHub exactly. The previous ruleset is retained for rollback. The supplied administrative
account can create rulesets and update releases but cannot call `rulesets.test`.
The local emulator could not be rerun because required dependency downloads were
rejected in this workspace; existing successful same-byte emulator evidence was
verified instead. A fresh GitHub Rules Emulator run on PR #181 also passed:
https://github.com/omarouma/GaGa/actions/runs/40605157512 (11 test groups).

## Fixed release tooling

- Hosting source and redirects now match the deployed 2.8.20 APK-only release.
- Direct APK and pending Play signing pins are separate. Website publication
  must not change the Play upload identity or claim a Play rollout exists.
- Deployment validates immutable GitHub/existing Supabase release paths, APK
  size, checksum, signing identity, package name, version name and version code.
- A direct APK deployment no longer requires an unrelated Play AAB. An AAB is
  checked separately if deliberately advertised.
- The signing-secret setup helper targets the renamed `omarouma/GaGa` repository.

## Remaining gates

1. Real SMS OTP requires a billing-enabled Firebase project. Do not enable paid
   billing or broaden SMS regions automatically. Phone authentication is enabled
   in Firebase, but no Android `PhoneAuthProvider` / `verifyPhoneNumber` flow was
   found in the current auth/Firebase modules; phone-first account linking and
   end-to-end tests remain implementation work.
2. Play ownership/upload signing still references `a51b...20e9` in the repository;
   the reviewed private backups contain the DD6B and 749D keys. Verify the actual
   Play Console upload certificate and app-signing certificate before changing
   this pin, resetting a key, or declaring an AAB uploadable. Firebase Admin JSON
   and public certificate files cannot sign APK/AAB artifacts.
3. Install the approved private signing secrets in GitHub Actions. The current
   connector cannot set repository Actions secrets. Never commit them to git.
4. The supplied administrative credential received HTTP 403 from the Google
   Play Developer API, so Play Console publication cannot be performed with it.
   Complete Play Console access/reviewer credentials, Data safety, permissions,
   content rating, store assets, testing-track requirements and account-specific
   review/production access. Firebase deployment does not complete these steps.
5. Test sign-in, account linking/deletion, media, calls, background/terminated
   push and notifications on physical devices using the intended Play build.

References:
- https://firebase.google.com/docs/auth/limits
- https://firebase.google.com/docs/auth/android/phone-auth
- https://firebase.google.com/docs/reference/rules/rest/v1/projects.releases/patch
