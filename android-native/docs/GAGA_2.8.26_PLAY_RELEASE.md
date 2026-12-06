# GaGa 2.8.26 (versionCode 81) — Google Play release runbook

**Status: NOT uploadable in its current form.** The 2.8.26 APK is a valid,
installable, correctly-signed Android package — and it is still a guaranteed
Play Console rejection, because it is signed with a certificate that is not the
registered Play upload key. This document records what was measured, why it
fails, and the exact sequence that produces an uploadable bundle.

All fingerprints below were read from the actual artifacts with
`apksigner verify --print-certs` (APK) and `keytool -printcert -jarfile` (AAB).
None are copied from documentation.

---

## 1. Artifact inventory (as supplied)

| Artifact | Package | versionCode | versionName | Signing certificate (SHA-256) | Verdict |
| --- | --- | --- | --- | --- | --- |
| `75_(1).apk` | `gagachat.app` | 75 | 2.8.20 | `21b8d9bf…b59255` (Google Play App Signing) | Play-delivered build, re-signed by Google |
| `75-archived.apk` | `gagachat.app` | 75 | 2.8.20 | `21b8d9bf…b59255` (Google Play App Signing) | Play "archive" APK, same identity |
| `75.aab` (zip) | `gagachat.app` | 75 | 2.8.20 | `dd6b6f16…19af13` (alias `GAGA`) | **Direct-download key, not the Play upload key** |
| `GaGa-2.8.26-v81-release.apk` | `gagachat.app` | 81 | 2.8.26 | `709e6b3b…cab694` (CN=GaGa Chat, Dubai AE) | **Unknown/unregistered key** |

Two facts matter more than anything else in this table:

1. **No 2.8.26 bundle exists.** The only `.aab` supplied is versionCode 75 /
   versionName 2.8.20. Google Play accepts bundles only, so the 2.8.26 APK
   cannot be published by itself even if its signature were correct.
2. **The 2.8.26 APK carries a fourth certificate.** It is not the Play upload
   key, not the direct-download key, and not the Play app-signing key.

---

## 2. The four certificates in play

| Role | SHA-256 | SHA-1 | Key | Where it comes from |
| --- | --- | --- | --- | --- |
| Play **app signing** (what users install) | `21b8d9bfe9e6d7d2e3ba3f743c5acfd41ee54ea490cf120734311f5b04b59255` | `2e906c720c5d0f4bfb6812d711624d0624a59829` | RSA 4096 | Held by Google; visible on the 75 APKs (`CN=Android, O=Google Inc.`) |
| Play **upload key** (what we sign with) | `a51b9841779b2bcfd655a46904ca7735355414f2b0842d690981bf68d62020e9` | `e93004d034109e59958789bf246257ea4e4e8394` | RSA 3072 | Pinned in `ci/release-signing-public.json`; also the fingerprint in `GAGA_PLAY_OWNERSHIP_VERIFICATION.md` |
| **Direct-download** key (website APK) | `dd6b6f166100e0db29a3f58af7439f5065c0148632d78ca5cd1d1a585a19af13` | `cd2f9de5f1932c836d79573726e1033de44bedf9` | RSA 3072 | Pinned in `ci/direct-apk-signing-public.json`; signed the supplied `75.aab` |
| **2.8.26 build** key (unregistered) | `709e6b3b054e6c27aca46217ee4dfa17919be6a55e7e05001c92dfc614cab694` | `e324792b65bc9a215a8934aec7f60b1e5cfeaee4` | RSA 4096 | `CN=GaGa Chat, OU=Mobile, O=GaGa, L=Dubai, ST=Dubai, C=AE`; no SourceStamp |

The 2.8.26 certificate is also *structurally* different from the approved key:
4096-bit instead of 3072-bit, a Dubai locality instead of Dhaka, and no Play
SourceStamp. That is the signature of a freshly generated keystore, not of the
approved `gaga` key.

### What happens if this file is uploaded

* **Play Console:** rejects the upload with "the APK or Android App Bundle is
  signed with the wrong key" — the upload certificate must match the one
  registered for `gagachat.app`.
* **Sideloaded over an existing install:** `INSTALL_FAILED_UPDATE_INCOMPATIBLE`.
  Android refuses an in-place upgrade across signing identities, so every
  current user would have to uninstall (losing local-only data) before
  installing 2.8.26.
* **Firebase / Google Sign-In:** the new SHA-1 (`e324792b…`) is not registered
  in project `oumagachat`, so Google sign-in returns `DEVELOPER_ERROR` (code 10)
  until the fingerprint is added.

---

## 3. Path to an uploadable 2.8.26

### Option A — rebuild and sign with the approved upload key (preferred)

Requires the private keystore for `a51b9841…` (alias `gaga`, RSA 3072). It is
**not** in this repository and must not be committed.

```bash
cd android-native
export GAGA_RELEASE_STORE_FILE=/secure/gaga-upload.jks
export GAGA_RELEASE_STORE_PASSWORD=…      # from the secret manager
export GAGA_RELEASE_KEY_ALIAS=gaga
export GAGA_RELEASE_KEY_PASSWORD=…

python3 ci/prepare.py                     # writes app/google-services.json
./gradlew :app:bundleRelease :app:assembleRelease

BUNDLETOOL_JAR=/opt/bundletool-all.jar python3 ci/verify_play_upload.py \
  --version 2.8.26 \
  --aab app/build/outputs/bundle/release/app-release.aab \
  --apk app/build/outputs/apk/release/app-release.apk
```

The gate must print `RESULT: UPLOADABLE`. It fails on a wrong certificate, a
reused versionCode, a versionName mismatch, targetSdk below 35, `debuggable`,
or `testOnly`.

### Option B — Play upload-key reset

Only if the `a51b9841…` private key is genuinely lost. In Play Console →
**Setup → App signing**, request an upload-key reset and supply the new
certificate. The app-signing key (and therefore the installed identity) is
unchanged, so users keep updating normally. The reset is a one-time,
account-level decision: do not rotate the pin in
`ci/release-signing-public.json` to match an ad-hoc key instead.

### Option C — ship 2.8.26 as a direct download only

Legitimate, but it is a *different product surface*: sign with the
direct-download key (`dd6b6f16…`) so the website APK keeps upgrading in place,
publish through the hosting pipeline, and do not describe it as a Play release.

**Do not** upload the current 2.8.26 APK to Play under any option.

---

## 4. Play Console checklist for this release

- [ ] `versionCode 81` / `versionName 2.8.26` confirmed in the uploaded bundle
      (`bundletool dump manifest`).
- [ ] Bundle signed with `a51b9841…`; `verify_play_upload.py` prints UPLOADABLE.
- [ ] `targetSdkVersion 36`, `minSdkVersion 26` (unchanged from 2.8.20).
- [ ] Firebase `google-services.json` present and built from the public config
      (`ci/prepare.py`), never an Admin SDK service account.
- [ ] New signing SHA-1/SHA-256 registered in Firebase only if the key changed.
- [ ] Data safety form matches live behaviour: messages, photos/videos, files,
      location, contacts, device identifiers; media buckets are private.
- [ ] Content rating questionnaire re-confirmed (Communication, no ads).
- [ ] Store listing: icon 512×512, feature graphic 1024×500, 2–8 real phone
      screenshots from this build.
- [ ] Release notes ≤ 500 characters (draft below).
- [ ] Internal testing track first, then closed testing, then staged rollout
      (5% → 20% → 50% → 100%) with crash-free-rate monitoring.
- [ ] Two physical devices: fresh install, upgrade from 2.8.20, sign-in,
      messaging, media upload, voice/video call, background and terminated
      push notifications.

---

## 5. Release notes draft (≤ 500 characters)

> GaGa 2.8.26 brings a faster, steadier chat experience.
> • Faster chat opening and smoother scrolling in long conversations.
> • More reliable photo, video and voice-note uploads, with clearer error messages.
> • Improved call setup and audio routing on flaky connections.
> • Better notification delivery when the app is in the background.
> • Bug fixes and performance improvements.

Owner review required: these lines describe the intended 2.8.20 → 2.8.26 delta
and must be checked against the actual changelog before publishing. Play rejects
release notes that promise features the build does not contain.

---

## 6. Why this gate is a script and not a checklist

`verify_production_release.py` answers "did CI sign with the approved key?".
That question was already answered *yes* for a file Play would refuse, because
the approved-key pin and the Play upload identity are easy to conflate. The new
`ci/verify_play_upload.py` asks the narrower, decisive question — "will the Play
Console accept this exact file as the next upload for `gagachat.app`?" — and
refuses to pass on a mismatched certificate, a reused versionCode, or a
non-production manifest. Its unit tests pin the direct-download key as a
failure, so the distinction cannot silently regress.
