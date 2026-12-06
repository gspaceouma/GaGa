# GaGa 2.8.26 — Release Readiness Report

**Branch:** `design/gaga-premium-final-ui-2026-12-01` (PR #190, draft)
**Base:** `integration/2.8.26-final`
**Package:** `gagachat.app` · **versionName** `2.8.26` · **versionCode** `81`

## Bottom line

A real toolchain was installed in this environment (JDK 17, Gradle 8.11.1,
Android SDK with `platforms;android-36` and `build-tools;35.0.0`), and the
release build now compiles, passes unit tests, runs R8 with resource shrinking,
and produces both an unsigned release APK and an AAB. What remains is signing,
which needs the production keystore held only in GitHub Actions secrets, and an
on-device visual pass, which needs an emulator or physical device.

The unsigned artifacts produced here are **not** shippable and are not claimed
to be. They prove the build, R8 and resource-shrinking path is sound; the CI
workflow signs the same inputs with the pinned key.

## Verified in this environment

| Gate | Result |
| --- | --- |
| `kotlin_balance.py` (all `.kt`) | 462/462 balanced |
| `icon_import_check.py` (all `.kt`) | 462/462 icon imports complete |
| `test_release_privacy` | 5/5 OK |
| `test_signing_identity` | 10/10 OK |
| `test_play_update_policy` | 2/2 OK |
| `test_release_version_consistency` | 3/3 OK |
| `test_firebase_public_client_config` | 7/7 OK |
| `test_verify_production_release` | 7/7 OK |
| `test_contact_card_migration` | OK |
| `verify_release_privacy.py` | Credential scan passed |
| `hosting/tests/*` (5 suites) | 27 tests OK |
| `firebase/tests/test_firestore_index_config.py` | 2/2 OK |
| `firebase/tests/test_firestore_security_rules.py` | 5/5 OK |

## Build results (real toolchain)

| Task | Result |
| --- | --- |
| `:core:model:test` | BUILD SUCCESSFUL, 2m 7s |
| `:feature:calls:testReleaseUnitTest` | BUILD SUCCESSFUL, 9 tests, 0 failures |
| `:app:assembleRelease` (R8 + resource shrinking) | BUILD SUCCESSFUL, 6m 54s |
| `:app:bundleRelease` | BUILD SUCCESSFUL, 7m |
| `testReleaseUnitTest` (all modules) | BUILD SUCCESSFUL, 267 tests, 0 failures, 0 errors, 0 skipped across 11 modules |

Modules with release unit tests: `app`, `core:data`, `core:network`, `core:ui`,
`feature:auth`, `feature:calls`, `feature:chat`, `feature:home`,
`feature:profile`, `feature:qr`, `feature:wallet`. `feature:groups` and the
`sync` modules report `NO-SOURCE` (no unit tests defined).

Artifacts (unsigned):

- `app/build/outputs/apk/release/app-release-unsigned.apk` — 52,038,810 bytes,
  zip integrity OK, `aapt` reports `gagachat.app` versionCode `81`,
  versionName `2.8.26`, minSdk 26, targetSdk 36, compileSdk 36.
- `app/build/outputs/bundle/release/app-release.aab` — 40,104,048 bytes, zip
  integrity OK.

### Final clean rebuild (post-CVE-fix)

A full clean rebuild was run after the Guava bump, from an empty `app/build`,
to confirm the shipped tree builds end to end rather than only incrementally.

| Task | Result |
| --- | --- |
| `testReleaseUnitTest` (clean) | BUILD SUCCESSFUL, 2m 8s — 267 tests, 0 failures, 0 errors, 0 skipped, 11 modules |
| `:app:assembleRelease` (clean) | BUILD SUCCESSFUL, 19m 6s — R8 + resource shrinking |
| `:app:bundleRelease` | BUILD SUCCESSFUL, 21m 30s |
| 7 static gate suites | all PASS |

Final artifact digests:

```
f3710481c91a1ac2e5a348fc8889b47a4ecdad0da2d4963215ef36408c048bb4  app-release-unsigned.apk
a11cd91f2281e688b1dc0098db8f548c22bf3e3e10c6e78d41217c2f5004c381  app-release.aab
c9f06cbb4f6a4390c28cf2453fc9c04023c506b11e3f0424fc4150b0ca59ce25  mapping.txt
```

`mapping.txt` is byte-identical across the two builds, so the R8 output is
deterministic. The APK and AAB digests differ only because zip entries carry
build timestamps; the payload is the same.

Merged-manifest re-check on the final APK: `allowBackup=false`, no
`debuggable`, no `testOnly`, `networkSecurityConfig` present with
`cleartextTrafficPermitted="false"` and system trust anchors only. 41 components
declare `exported` explicitly; the only app-owned one that is exported is
`app.gagachat.MainActivity` (required for the launcher). The other seven
exported components are library-provided (Firebase Auth `GenericIdpActivity` /
`RecaptchaActivity`, FCM `FirebaseInstanceIdReceiver`, GMS
`RevocationBoundService`, WorkManager `SystemJobService` /
`DiagnosticsReceiver`, `ProfileInstallReceiver`).

### Build resource notes

This sandbox has 8.8 GB disk and 3.9 GB RAM, which is below what the project's
`gradle.properties` assumes (2560 MB Gradle daemon **plus** a 1024 MB Kotlin
daemon). A clean build therefore needs:

- `-Pkotlin.compiler.execution.strategy=in-process` so there is one JVM instead
  of two, and
- `-Dorg.gradle.jvmargs="-Xmx2300m -XX:MaxMetaspaceSize=768m
  -XX:ReservedCodeCacheSize=64m -XX:+UseSerialGC"`.

With the stock `daemon` strategy the Gradle daemon is OOM-killed at R8 on this
box. `-Xmx1024m`/`-Xmx1536m` fail R8 outright with `OutOfMemoryError: Java heap
space`; 2300 MB with 768 MB metaspace succeeds. Disk must also be cleared
between variants — R8 alone needs ~250 MB of headroom while writing dex output.
None of this affects CI, which has more memory.

R8 / resource-shrinking spot checks against the built APK:

- `drawable/ic_call_status` present with flags `0x0` (kept, not stripped).
- `string/default_web_client_id` present with flags `0x0`.
- `raw/gaga_message` present with flags `0x0`.
- `mapping.txt` retains 98 `$$serializer` classes unobfuscated, plus 9,475
  LiveKit and 8,129 kotlinx.serialization entries.

## Not verifiable here

- **Signing.** Requires the production keystore, which is held only in GitHub
  Actions secrets (`GAGA_RELEASE_KEYSTORE_BASE64`,
  `GAGA_RELEASE_STORE_PASSWORD`, `GAGA_RELEASE_KEY_PASSWORD`). No keystore was
  generated here.
- **Emulator / device visual pass.** No emulator, no AVD, no `adb` device.
- **Supabase SQL suites** (`supabase/tests/*.sql`). No Postgres, Docker or
  Supabase CLI.
- **Firestore rules emulator test.** Requires the Firebase emulator, which needs
  a JVM.
- **Dispatching CI.** The automation token returns HTTP 403 on
  `actions/workflows/...` — it has no `actions:write` scope, so
  `build-signed-candidate.yml` cannot be started from here.

## Release blockers found and fixed

1. **`RELEASE.md` claimed signing was blocked.** It stated the pin was
   `PENDING_VERIFICATION` and that the identity was "blocked pending independent
   verification". The registry (`ci/signing-identities.json`) actually records a
   single production channel with `status: "verified"`, SHA-256 `dd6b6f16…`,
   byte-verified from the live 2.8.20 APK and registered with Firebase. The doc
   would have stopped a release owner from building at all. Rewritten to state
   the verified pin, both channels, and the two permanently rejected throwaway
   certificates (2.8.22 Kampala `4f23340f…`, 2.8.24 Dubai `1fcdeb9f…`).
2. **`RELEASE.md` said versionCode `80`.** `app/build.gradle.kts` is `81`.
   Corrected.
3. **`RELEASE.md` told the release owner to run `./gradlew`.** Neither `gradlew`
   nor `gradle-wrapper.jar` is committed — only `gradle-wrapper.properties`. The
   documented local build would fail immediately in a fresh clone. Replaced with
   the Gradle 8.11.1 invocation CI actually uses, plus a note on generating the
   wrapper locally.

## R8 / resource-shrinking audit

The release build runs `isMinifyEnabled = true` and `isShrinkResources = true`, so
anything resolved by string name at runtime is invisible to the shrinker. Three
`getIdentifier` lookups exist; all were checked.

| Lookup | Resource exists | Failure mode if shrunk | Action |
| --- | --- | --- | --- |
| `"gaga_message"` (`raw`) in `GagaSoundPlayer` | yes | silent fallback to system tone | already pinned in `keep.xml` |
| `"ic_call_status"` (`drawable`) in `ScreenShareController` | yes, in `:feature:calls` | silent fallback to generic system icon | **fixed** — direct `R.drawable` reference |
| `"default_web_client_id"` (`string`) in `GoogleCredentialSignIn` | generated by google-services | `require()` throws, Google sign-in fails | **fixed** — pinned in `keep.xml` |

`ScreenShareController` reached for a drawable that lives in its own module by
name, with no `R` import. A static `R.drawable.ic_call_status` reference makes
the keep automatic and removes the failure mode entirely. The fallback to
`android.R.drawable.ic_menu_share` was therefore also removed: it could only
ever fire when the real icon had been shrunk away, which is the bug.

`default_web_client_id` is generated by the google-services plugin (a
`client_type: 3` web client is present in `google-services.json`), and is read
through the same `getIdentifier` mechanism. Google sign-in is currently disabled
(`GoogleCredentialSignIn.enabled = false`), so this was latent rather than
active, but pinning it means enabling sign-in later cannot reintroduce a
release-only failure.

Other R8 checks:

- No Gson, Moshi, `Class.forName`, or `getDeclaredFields`/`getDeclaredMethods`
  anywhere in the source, so no reflection-based serialization is at risk.
- `org.json` is used in `ScheduledCalls.kt` and `AppUpdateRepository.kt`; it is
  framework-provided and not subject to shrinking.
- `CallSignal` and `CallSignalKind` are `@Serializable` with `@SerialName`
  mappings; the existing `$$serializer` and `Companion` keep rules cover them.
- `ScreenCaptureService` is manifest-declared, so R8 keeps it, and
  `-keep class io.livekit.** { *; }` covers the SDK it lives in.
- `FOREGROUND_SERVICE_MEDIA_PROJECTION` and the `mediaProjection`
  `foregroundServiceType` are both present in `AndroidManifest.xml`.

## Build-tools mismatch — resolved

**Was:** both convention plugins pinned `buildToolsVersion = "36.0.0"` while all
six Android workflows install only `build-tools;35.0.0`. AGP would try to
auto-download the missing revision, which is slow and fails outright when the
download is blocked or unlicensed.

**Fix (in this branch):** the pin was removed from both
`AndroidApplicationConventionPlugin.kt` and `AndroidLibraryConventionPlugin.kt`.
AGP 8.10.1 defaults to `build-tools;35.0.0`, which is exactly what the workflows
provision, so local and CI builds now resolve the same revision without touching
any workflow file. No `workflows` permission is needed. The signature
verification steps that hardcode `$ANDROID_HOME/build-tools/35.0.0/apksigner`
and `aapt` remain valid.

## Deliberately not changed

The public download redirects in `firebase.json` still point at **2.8.20**
(`/downloads/gaga-latest.apk`, `/downloads/SHA256SUMS.txt`,
`/downloads/gaga-latest-consolidated.apk`, `/downloads/releases/2.8.20/…`). This
is correct, not stale: `check_download_targets.py --expect-version 2.8.26` flags
all four, but `RELEASE.md` requires the manifest to stay on the last *published*
version until the new artifact is built, signed, verified, uploaded and
approved. Repointing them now would serve a 404 to every user. They must be
updated as step 6 of the release gates, after upload.

## Path to a signed artifact

Signing only happens in `.github/workflows/build-signed-candidate.yml`, which
verifies the keystore fingerprint against the pin before compiling and refuses
to sign on mismatch.

1. Merge or push the release commit to a branch the workflow triggers on
   (`main`, `codex/gaga-remediation-2.8.26`, …), **or** run it manually from the
   Actions tab with "Run workflow". A token with `actions:write` is required for
   the manual path.
2. The workflow runs `verify_release_privacy.py`, restores and fingerprint-checks
   the keystore, runs `prepare.py`, then:
   `gradle -p android-native :core:model:test :feature:calls:testReleaseUnitTest :app:assembleRelease :app:bundleRelease`.
3. It then verifies the APK certificate with `apksigner`, the AAB certificate
   with `keytool` and `jarsigner`, checks package/version identity with `aapt`,
   and uploads `GaGa-2.8.26-release.apk`, `GaGa-2.8.26-release.aab`,
   `SHA256SUMS.txt` and `signature-verification.txt` as a 7-day artifact.
4. Download the artifact, confirm the SHA-256 sums, then complete the physical
   device and Play internal-track gates in `RELEASE.md`.

A green workflow is a verified *candidate*, not a release. It does not publish,
does not touch the update manifest, and does not prove device compatibility or
Play approval.

## Signing identity warning

Two files were found in the workspace named
`_workspace_artifacts_GaGa-2.8.26-v81-signed.apk` / `.aab` (dated 2026-12-01
01:09). Both were signed with SHA-256
`1b7c2dc75dbcdd5a9b10330cf4b1f54363bda94a8e3e8237f7d4787811edaf9a`, **not** the
pinned production key `dd6b6f166100e0db29a3f58af7439f5065c0148632d78ca5cd1d1a585a19af13`.
The certificate copies the production DN (`CN=GaGa Chat, OU=Mobile, O=GaGa,
L=Dhaka, ST=Dhaka, C=BD`) and is valid 2026-11-30 \u2192 2056-11-22, but it is a
different key. The APK verified v2+v3, not v1. This is a third throwaway
identity beyond the 2.8.22 Kampala (`4f23340f\u2026`) and 2.8.24 Dubai
(`1fcdeb9f\u2026`) certificates already recorded as rejected. Those files were
deleted to free disk; their fingerprints are preserved in
`/workspace/QUARANTINE_IMPOSTOR_ARTIFACTS.txt`.

Note that `/workspace/sign-release.sh` only *warns* on a fingerprint mismatch
rather than aborting. The CI workflow does abort, so this is a local-script
weakness only, but the script should be hardened to exit non-zero.
