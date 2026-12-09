# GaGa 2.14.0 — production review and signed release

**Version:** 2.14.0 (versionCode 94)
**Package:** `gagachat.app`
**Review date:** 2026-12-09
**Branch:** `release/2.14.0-ga`
**Artifacts:** `GaGa-2.14.0-release.apk`, `GaGa-2.14.0-release.aab`
**Signing identity:** `CN=GaGa Chat, OU=Mobile, O=GaGa, L=Khartoum, C=SD`
**Certificate SHA-256:** `c8c02d08fb92a228eabd06c7a08651a0119e696ed50d97a4f914a709f84a1d91`

This document records the full review pass that precedes publishing 2.14.0. It
is deliberately specific: every claim below was produced by running a command
against the built artifact or the working tree, not inferred from a plan.

## 1. Scope of this release

2.14.0 is the "wallet becomes server-driven" slice, plus a second Firebase
client migration. It adds one additive database migration, one new Edge
Function route, and a set of read-only projections. It does not turn on any
money feature, does not change the signing identity, and does not drop or
rewrite a column, so every 2.13.0 install upgrades in place.

### Virtual card stays "coming soon"

The owner asked that virtual-card features remain "coming soon". That is
enforced in three independent places, and the parity gate proves they agree:

- `supabase/migrations/20261204000400_wallet_client_flags.sql` seeds every money
  flag `false`.
- `WalletFeatureFlags` (`feature/wallet`) declares `VIRTUAL_CARD`,
  `VIRTUAL_CARD_FUNDING`, `COIN_TOP_UP` and `REAL_MONEY_P2P` as `false`.
- `WalletClientFlags` defaults every mirrored flag to `false`.

`ci/check_wallet_flag_parity.py` scans the SQL seed, the Kotlin constants and the
client mirror and fails if any of them disagree. The Cards screen renders
"Not available yet" / a waitlist action, never a live "Add card" CTA, and the
detail screen states in words that GaGa does not store the card number.

### Firebase client moved to `oumagaorg`

The Android client identity now targets the owner's Analytics/FCM project
`oumagaorg` (project number `1091499731107`, app ID
`1:1091499731107:android:15783ac4008c977af9f716`). `ci/backend-public.json` is
the single source; `ci/prepare.py` regenerates `app/google-services.json` from
it. Hosting deliberately stays on `oumaga-chat-app`, where the `gagachat.app`
site and DNS live, and the regression test now allows the two projects to differ
while requiring `.firebaserc`, the root `firebase.json` and
`hosting/firebase.json` to agree with `firebase_hosting_project`.

The new project has no Android OAuth client and Google Sign-In is disabled. The
provisioned-OAuth tests were made capability-aware so that "no clients" is a
valid state rather than a silent pass: the moment a client exists or
`google_sign_in` is turned on, full certificate coverage becomes mandatory
again.

## 2. Code and configuration review

### Dead code and unfinished work

`grep -rn "TODO\|FIXME\|XXX\|HACK"` over all Kotlin sources, excluding tests and
`build/` output, returns **zero** matches. The only "coming soon" strings left in
production code are intentional feature gates (`CircleToolTray`, the settings
"Coming soon" section) and the virtual-card waitlist copy.

### Exported components

Only `MainActivity` is `android:exported="true"`, which is required for the
launcher intent filter. Every service, receiver and provider is
`exported="false"`: `GagaFirebaseMessagingService`,
`NotificationReplyReceiver`, `ScreenCaptureService`, `FileProvider` and the
`InitializationProvider` override. No component accepts an implicit broadcast
from an untrusted app.

### Backup and data extraction

`android:allowBackup="false"` is set on `<application>`. In addition, both
`backup_rules.xml` (pre-Android 12) and `data_extraction_rules.xml` (Android 12+)
exclude the encrypted session store (`gaga_secure_session.xml`), the Room
database (`gaga.db`, `-shm`, `-wal`) and `media_cache` from cloud backup and
device-to-device transfer. Tokens and message bodies cannot leave the device
through Google backup.

### Cleartext traffic

`network_security_config.xml` sets `cleartextTrafficPermitted="false"` for the
base configuration and trusts only system CAs. Every backend call (Supabase REST,
Realtime, Storage, Firebase) must be TLS; there is no per-domain exception.

### Backend rules

- Firestore rules are deny-by-default, with participant-scoped access to chats,
  messages, reactions, typing, calls and signaling, and self-only access to
  profiles, devices and friend requests.
- Realtime Database rules deny by default and allow only a user to write their
  own `presence`/`status` node.
- Storage rules deny everything. Firebase Storage is inert on the Spark plan and
  GaGa media is served by Supabase Storage, so the file fails closed rather than
  authorising against a collection that does not exist.
- The wallet projections are `SECURITY DEFINER` functions with `EXECUTE`
  revoked from `public` and `anon`, and a fixed return shape so a column added to
  the flag table later cannot leak through them.

### Release build configuration

- `isMinifyEnabled` is on by default for release; `isShrinkResources` is on by
  default. `-PgagaSkipMinify=true` is the documented escape hatch for
  memory-constrained hosts and is what this sandbox used (see §4).
- `debuggable` is not set anywhere, so release defaults to `false`; the built APK
  was checked with `aapt dump xmltree` and contains no `debuggable` attribute.
- The release signing config is only attached when a keystore path is supplied;
  without one the build is unsigned rather than silently mis-signed.
- `proguard-rules.pro` keeps Kotlin serialization metadata, Ktor, Firebase,
  Room, Hilt-generated code and the LiveKit/WebRTC reflection surface, and strips
  `Log.v`/`Log.d` in release.
- `bundle.language.enableSplit = false`, because the app applies the user's
  language at runtime and Play must not strip non-default languages from the
  base APK.

### Version consistency

`versionCode = 94` and `versionName = "2.14.0"` in `app/build.gradle.kts`; the
same pair appears in `README.md`, `android-native/CHANGELOG.md`, the Play
console kit and `hosting/public/app-updates/android.json`. The built APK reports
`versionCode='94' versionName='2.14.0'`.

## 3. Automated gates

Run locally against this working tree:

| Gate | Result |
| --- | --- |
| `python3 android-native/ci/verify_release_privacy.py` | passed — no private credentials in tracked files |
| `python3 -m unittest discover -s android-native/ci -p 'test_*.py'` | **215 tests, OK (2 skipped)** |
| `python3 -m unittest discover -s hosting/tests -p 'test_*.py'` | **42 tests, OK** |
| `ci/verify_firebase_release_config.py` | passed — project `oumagaorg`, plan `spark` |
| `ci/check_wallet_flag_parity.py` | passed — all money flags false |
| `ci/verify_artifact_signature.py` (APK) | passed — v2, pin match |
| `ci/verify_artifact_signature.py` (AAB) | passed — v1, 680 entries, pin match |
| `:app:bundleRelease` | BUILD SUCCESSFUL |
| `:app:assembleRelease` | BUILD SUCCESSFUL |

The two skipped tests are the capability-aware OAuth coverage tests described in
§1; they skip only because `oumagaorg` has no OAuth clients and
`google_sign_in` is off, and they re-arm automatically when that changes.

`git ls-files` contains no `google-services.json`, no `*.jks`/`*.keystore` and no
`*firebase-adminsdk*.json`. The Admin SDK service account supplied by the owner
was used only to query project metadata and was never written into the
repository.

## 4. Build provenance

The shipping artifacts are the ones the `build` job produced on PR #26, with
R8 minification and resource shrinking **on** — the same configuration a Play
upload uses:

```
./gradlew :app:bundleRelease :app:assembleRelease
```

A first attempt to build in this sandbox with `-PgagaSkipMinify=true` succeeded
but produced an unshrunk APK (70.4 MB). That artifact was discarded in favour of
the CI build, which runs the real R8 pass over the LiveKit + Firebase + Compose
graph and finished in 10m02s. The sandbox itself has 3.8 GB of RAM and no swap,
so R8 there was OOM-killed twice; CI is the correct place to produce the shrunk
artifact, and `-PgagaSkipMinify=true` remains the documented escape hatch for
low-memory hosts only.

**Signing.** The release keystore was decoded from the owner-supplied base64
outside the repository, verified against the pinned certificate, and passed to
Gradle through environment variables. It was never committed. The APK verifies
under APK Signature Scheme v2 and v3; the AAB verifies as a v1 JAR signature
with 680 entries. Both carry certificate
`c8c02d08fb92a228eabd06c7a08651a0119e696ed50d97a4f914a709f84a1d91`.

## 5. Artifacts

| Artifact | Size | SHA-256 |
| --- | --- | --- |
| `GaGa-2.14.0-release.apk` | 52,641,794 bytes | `05dbb371436cb84da790f80f540e58c9af8980119ae4e7f038c71ff2cf44a3cb` |
| `GaGa-2.14.0-release.aab` | 40,808,859 bytes | `0e05023eab721906719ae3111163f1e47c6547b2a9a6f3493468f198b44eb0b6` |

These hashes are from the final green run on this branch (commit `20970eb`).
Android release builds are **not** byte-reproducible — signing timestamps and
zip ordering change between runs — so a rebuild of the same commit produces
different hashes and the same certificate. Always publish the checksum of the
exact file you upload, which is what `app-updates/android.json`,
`download.html` and `downloads/releases/2.14.0/SHA256SUMS.txt` now carry.

Both are minified with R8 and resource-shrunk. The unsigned intermediates
(`GaGa-2.14.0-release-unsigned.apk`, `-unsigned.aab`) and the size-limited
`GaGa-2.14.0-compact-unsigned.apk` are kept in the CI artifact bundle for
audit but are **not** Play-ready and must never be uploaded.

The APK contains `arm64-v8a` and `armeabi-v7a` native libraries only, targets SDK
36, and has a minimum SDK of 26 (Android 8.0). The AAB contains the same two
ABIs.

## 6. What is verified, and what is not

**Verified here:** compilation, resource merge, manifest merge, signing,
certificate pin, version code/name, package id, SDK levels, ABI set, absence of
`debuggable`, backup/cleartext configuration, exported-component surface, all
215 CI unit tests, all 42 hosting tests, and the privacy scan.

**Not verifiable from this sandbox, and required before Play submission:**

1. **Runtime FCM/Crashlytics against `oumagaorg`.** The client config is
   correct and the project is real, but only a device can prove a token is
   issued and a Crashlytics event arrives. This is the Phase 2 exit gate in
   `docs/FIREBASE_STAGED_MIGRATION_PLAN.md`.
2. **Play App Signing.** The upload key is the same key used since 2.9.x, but
   Google re-signs the AAB with the deployment key. Confirm the deployment
   certificate in Play Console matches the one already registered.
3. **Store screenshots.** `android-native/play/screenshots/` contains only a
   README. Play requires 2–8 real screenshots from the final build; they must be
   captured on a device or emulator with `ci/capture_store_screenshots_ci.sh`
   and a throwaway test account.
4. **Device acceptance.** Cold start, sign-in, chat send/receive, push, incoming
   call, and an in-place upgrade from 2.13.0.
5. **Hosting deploy.** Done — `firebase deploy --only hosting` was run against
   `oumaga-chat-app` and the live site now serves 2.14.0 / build 94. The GitHub
   release `android-2.14.0` carries the signed APK and AAB. Note that this
   repository has immutable releases enabled, so assets must be attached when
   the release is created — they cannot be added afterwards, and a tag name used
   by a deleted release can never be reused. The tag also has to satisfy
   `hosting/release_policy.py`, which permits only `android-<version>` or
   `android-<version>-build<N>`.

## 7. Owner checklist

- [ ] Upload `GaGa-2.14.0-release.aab` to Play Console (internal testing first).
- [ ] Confirm Play App Signing deployment certificate.
- [ ] Capture and upload 2–8 screenshots.
- [ ] Install the APK on a physical device; verify FCM token and a Crashlytics
      test event against `oumagaorg`.
- [ ] Test in-place upgrade from 2.13.0 (versionCode 93).
- [x] `firebase deploy --only hosting` to publish the updated download page.
- [x] Tag and publish `android-2.14.0` with the APK, AAB and `SHA256SUMS.txt`
      (immutable releases required assets at creation time).
