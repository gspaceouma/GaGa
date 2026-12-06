# Release signing secrets and Firebase configuration

This document answers two questions:

1. Which GitHub Actions secrets must be set to produce a signed GaGa build?
2. Are any Firebase secrets required?

The short answer to the second question is **no**. The reasoning is in the
[Firebase](#firebase-why-no-secret-is-required) section below.

## The pinned release identity

`android-native/ci/release-signing-public.json` is the single source of truth
for the release key. Every signing step reads it, and every guard compares
against it.

| Field | Value |
| --- | --- |
| Package | `gagachat.app` |
| Alias | `gaga-release` |
| SHA-256 | `c8c02d08fb92a228eabd06c7a08651a0119e696ed50d97a4f914a709f84a1d91` |
| SHA-1 | `306feb31ad3da8f8dcb10ed148441a87c1ac7c7b` |
| Subject | `CN=GaGa Chat, L=Khartoum, C=SD` |
| Key | RSA-4096 |
| Validity | 2026-12-04 → 2054-04-21 |

The public half of this certificate is checked in at
`android-native/ci/certificates/release-upload.der`. It is byte-identical to the
certificate inside `GaGa-2.9.5-release.apk`, which is recorded in
`docs/SIGNING_IDENTITY_EVIDENCE_2026-12-06.md`.

**The keystore that produces this fingerprint already exists.** Do not generate
a new one unless you intend to rotate the identity, because a new key cannot
upgrade an installed app and cannot be uploaded to Play under the existing app
record.

## Required secrets

Exactly four secrets are needed for a signed candidate. All four are consumed by
`.github/workflows/build-signed-candidate.yml`.

| Secret | What it is |
| --- | --- |
| `GAGA_RELEASE_KEYSTORE_BASE64` | The `.jks` file, base64-encoded as one line |
| `GAGA_RELEASE_STORE_PASSWORD` | The keystore password |
| `GAGA_RELEASE_KEY_ALIAS` | `gaga-release` |
| `GAGA_RELEASE_KEY_PASSWORD` | The key password (often the same as the store password) |

`GAGA_RELEASE_KEY_ALIAS` is read from the pin file at build time, so the value
you set here is only a cross-check; if it disagrees with the pin the build
fails rather than silently signing with the wrong alias.

### Preparing the four values

`android-native/ci/prepare_signing_secrets.sh` does this for you. It reads the
pinned alias and fingerprint, prompts for the password without echoing it,
passes the password to `keytool` through the environment rather than the
argument list, and only writes the base64 blob to a `0600` temporary file that
is deleted on exit.

Verify the keystore first, before setting anything:

```bash
android-native/ci/prepare_signing_secrets.sh \
  --keystore ~/gaga-release.jks \
  --verify-only
```

Exit codes are meaningful:

| Exit | Meaning | What to do |
| --- | --- | --- |
| `0` | Keystore matches the pin | Proceed |
| `1` | Usage or tooling problem | Fix the invocation |
| `2` | Real key, but **not** the pinned identity | Stop; see [Rotation](#rotating-the-identity) |

Then produce the values and the `gh secret set` commands:

```bash
android-native/ci/prepare_signing_secrets.sh --keystore ~/gaga-release.jks
```

The script prints the commands but does not run them, so you can review the
target repository first. If you prefer to set them by hand, base64 the keystore
yourself:

```bash
base64 -w0 ~/gaga-release.jks > /tmp/ks.b64
gh secret set GAGA_RELEASE_KEYSTORE_BASE64 --repo gspaceouma/GaGa < /tmp/ks.b64
rm -f /tmp/ks.b64
```

Never paste the base64 into a shell argument or a chat window; it is the private
key.

## Optional secrets

These are referenced by other workflows and are only needed for the
corresponding path.

| Secret | Needed for |
| --- | --- |
| `GAGA_PLAY_UPLOAD_KEYSTORE_BASE64` | Building an `.aab` for Play upload |
| `GAGA_PLAY_UPLOAD_STORE_PASSWORD` | Same |
| `GAGA_PLAY_UPLOAD_KEY_PASSWORD` | Same |
| `GAGA_ADI_REGISTRATION_SNIPPET` | Android Device Integrity registration |

The Play upload key is a *different* identity from the release key. Because Play
App Signing is enabled, Play re-signs with its own managed deployment
certificate, so Play installs upgrade normally even when the upload key changes.

## Firebase: why no secret is required

The Firebase Android configuration is **public by design** and is already
committed to this repository in `android-native/ci/backend-public.json`:

| Key | Value |
| --- | --- |
| `project_id` | `oumaga-chat-app` |
| `google_app_id` | `1:685284450078:android:5c09355b760faa9fa5730f` |
| `gcm_defaultSenderId` | `685284450078` |
| `google_api_key` | (committed; restricted by app package + SHA-1) |
| `google_storage_bucket` | `oumaga-chat-app.firebasestorage.app` |

`android-native/ci/prepare.py` reads that file and generates
`app/google-services.json` and `local.properties` during the build. Nothing is
downloaded from Firebase at build time, and no credential is presented to
Firebase.

Verified by inspection of every workflow file:

- no workflow references `secrets.FIREBASE_TOKEN`
- no workflow references `GOOGLE_APPLICATION_CREDENTIALS`
- no workflow runs `firebase deploy`
- the only `secrets.*` names in use are the eight listed above

So **do not** add a Firebase service-account JSON as a secret. Doing so would
put a long-lived admin credential in CI for no benefit. The service account is
only needed on a trusted machine that administers the project (for example to
deploy Firestore rules or App Check settings), not to compile the app.

Two consequences worth knowing:

- `firebase/oauth_client_id` is empty and `firebase_capabilities.google_sign_in`
  is `false`. Google Sign-In is therefore not wired for direct-download builds.
  Enabling it needs a real OAuth client ID (from the Firebase console, with the
  release SHA-1 registered), not a secret.
- `firebase_capabilities.plan` is `spark`, and `firestore_mirror`,
  `realtime_database` and `firebase_auth` are all `false`. The app's data plane
  is Supabase; Firebase is used for FCM and Crashlytics only.

## Rotating the identity

Only do this if you have genuinely lost the key, or if you are deliberately
retiring it. Rotation cannot upgrade an installed direct-download app.

```bash
# 1. Generate a conforming key (RSA-4096, leaf, CN=GaGa Chat).
keytool -genkeypair -v \
  -keystore ~/gaga-release-new.jks \
  -alias gaga-release \
  -keyalg RSA -keysize 4096 -validity 10000 \
  -dname "CN=GaGa Chat, L=Khartoum, C=SD"

# 2. Export the public certificate.
keytool -exportcert -rfc -keystore ~/gaga-release-new.jks \
  -alias gaga-release -file /tmp/new.pem

# 3. Dry-run, then apply.
python3 android-native/ci/rotate_signing_identity.py --certificate /tmp/new.pem --dry-run
python3 android-native/ci/rotate_signing_identity.py --certificate /tmp/new.pem
```

The rotation script refuses a CA certificate or a key shorter than 4096 bits
*before* writing anything, updates all seven machine-readable locations
atomically, and demotes the old identity to `superseded` rather than deleting
it, so builds already in users' hands stay attributable. Afterwards:

```bash
python3 android-native/ci/check_certificate_pins.py
python3 android-native/ci/verify_assetlinks.py
python3 android-native/ci/verify_release_privacy.py
```

## Producing the signed build

Once the four required secrets are set:

```bash
gh workflow run build-signed-candidate.yml --repo gspaceouma/GaGa --ref main
gh run list --repo gspaceouma/GaGa --workflow build-signed-candidate.yml --limit 1
gh run download --repo gspaceouma/GaGa --name GaGa-verified-signed-candidate --dir signed-2.9.6
```

The workflow is `workflow_dispatch` only and never publishes a release. It fails
fast with an explicit error if the keystore secrets are absent, rather than
producing an unsigned artifact that looks signed.

Confirm the result before distributing:

```bash
apksigner verify --print-certs signed-2.9.6/*.apk
# SHA-256 digest must equal c8c02d08fb92a228eabd06c7a08651a0119e696ed50d97a4f914a709f84a1d91
```
