# GaGa 2.8.26 — Security & Release-Readiness Audit

**Branch:** `design/gaga-premium-final-ui-2026-12-01` (PR #190, draft)
**Package:** `gagachat.app` · versionCode `81` · versionName `2.8.26`
**Scope:** static gates, merged release manifest, credential handling, logging,
network policy, backup policy, R8 keep rules. No penetration testing was
performed and no live backend was attacked.

## Static gates — all pass

| Gate | Result |
| --- | --- |
| `test_release_privacy` | OK, 5 tests |
| `test_signing_identity` | OK, 10 tests |
| `test_play_update_policy` | OK, 2 tests |
| `test_release_version_consistency` | OK, 3 tests |
| `test_firebase_public_client_config` | OK, 7 tests |
| `test_contact_card_migration` | OK |
| `test_verify_production_release` | OK, 7 tests |
| `verify_release_privacy.py` | Credential scan passed |
| `hosting/tests/*` (5 suites) | OK |
| `firebase/tests/test_firestore_index_config.py` | OK |
| `firebase/tests/test_firestore_security_rules.py` | OK |

Invocation note: the gates are standalone modules under `ci/`, not a `ci.tests`
package. Run them as `PYTHONPATH=ci:. python3 -m unittest ci.<name>`.

## Merged release manifest

- `android:debuggable` and `android:testOnly` are **absent** — correct for release.
- `android:allowBackup="false"`, with `dataExtractionRules` and
  `fullBackupContent` both excluding `gaga_secure_session.xml`, `gaga.db`
  (plus `-shm`/`-wal`) and `media_cache`. Tokens and message history cannot
  leave the device through Google backup or device-to-device transfer.
- `android:networkSecurityConfig` sets `cleartextTrafficPermitted="false"` with
  system trust anchors only. No user-added CA is trusted, so traffic cannot be
  intercepted by a user-installed certificate.
- Every app-owned component is `exported="false"`: `ScreenCaptureService`,
  `GagaFirebaseMessagingService`, `NotificationReplyReceiver`,
  `ActiveCallService`, `InitializationProvider`, `FileProvider`.
- `MainActivity` is `exported="true"`, which is required for `MAIN`/`LAUNCHER`.
  It also carries the `gagachat://` custom-scheme filter and an `autoVerify`
  https App Link for `gagachat.app`. Deep-link arguments must therefore be
  treated as untrusted input; the existing code resolves ids through the
  repository rather than trusting the URI.
- Third-party exported components are all framework/library defaults
  (`FirebaseInstanceIdReceiver`, `ProfileInstallReceiver`, `SystemJobService`,
  `RevocationBoundService`, `DiagnosticsReceiver`, Firebase Auth
  `GenericIdpActivity`/`RecaptchaActivity`). None is app-authored.
- `FileProvider` exposes only four app-private paths (`profile_qr/`,
  `chat_camera/`, `documents/`, `updates/`) — never the filesystem root.

## Credential handling

- Session tokens live in `EncryptedSharedPreferences` with a hardware-backed
  `MasterKey` (AES256-GCM), key names encrypted with AES256-SIV and values with
  AES256-GCM. A corrupted or invalidated store is deleted and rebuilt rather
  than crashing (`SessionStore.resetStore()`).
- No `service_role` key, private key, or signing material exists anywhere in the
  tracked tree. `verify_release_privacy.py` confirms this.
- The Supabase **anon** JWT and the Firebase client API key in
  `ci/backend-public.json` / `local.properties` are public-by-design identifiers;
  access control is enforced by Postgres RLS and Firestore rules, whose suites
  pass above. They are not secrets.
- No hardcoded test credentials, auth bypass, or `allowAll` path was found. The
  only matches were an `androidTest` fixture contact and a hex character set.

## Logging

- `AndroidAppLogger` gates `d`/`i`/`w` behind `BuildConfig.DEBUG`, so they are
  no-ops in release. `e` is always emitted but callers pass non-sensitive
  metadata, and `redact()` masks identifiers to their first four characters.
- `proguard-rules.pro` additionally strips `Log.v` and `Log.d` via
  `-assumenosideeffects`, so even accidental direct calls are removed from the
  release bytecode.
- `CrashReporter` writes only build/device metadata plus the stack trace. It does
  not serialise session state, message bodies, or tokens.

## R8 / resource shrinking

Verified against the built release APK:

- `drawable/ic_call_status`, `string/default_web_client_id` and
  `raw/gaga_message` all survive with flags `0x0` (not stripped). These are the
  three `getIdentifier` lookups that the resource shrinker cannot see.
- `mapping.txt` retains 98 `$$serializer` classes unobfuscated, plus 9,475
  LiveKit and 8,129 kotlinx.serialization entries.
- `proguard-rules.pro` keeps LiveKit/WebRTC (`io.livekit.**`,
  `livekit.org.webrtc.**`, `org.webrtc.**`), Firebase, Ktor, Room database
  subclasses, and Kotlin serialization metadata.

## Residual risks and follow-ups

1. ~~**`/workspace/sign-release.sh` only warns on a certificate fingerprint
   mismatch.**~~ **CLOSED.** The script now aborts with `exit 1` on a
   fingerprint mismatch *and* on an unreadable/empty fingerprint, and it
   re-verifies the finished artifact with `apksigner verify --print-certs`
   after signing so a mismatched file cannot be written even if the keystore
   check is bypassed. The only way past the guard is the explicit
   `GAGA_ALLOW_UNPINNED_KEY=1` override, which prints a loud warning that the
   artifact must not ship. Proven empirically against a throwaway
   `/tmp/testguard.jks`: exit code 1 with no artifact written, then exit code 0
   with the override set. See "Signing guard — verified" below.
2. **A third throwaway certificate was found** on pre-existing artifacts:
   SHA-256 `1b7c2dc7…`, not the pinned `dd6b6f16…`, despite copying the
   production DN. Recorded in `/workspace/QUARANTINE_IMPOSTOR_ARTIFACTS.txt`.
   The hardened `sign-release.sh` is the control that prevents a recurrence.
3. **`READ_CONTACTS`, `ACCESS_FINE_LOCATION`, `CAMERA`, `RECORD_AUDIO`** are
   broad permissions. Each must have a Play Console declaration and an in-app
   rationale; this cannot be verified from the repo alone.
4. **No instrumented/device security testing** was possible — no emulator, AVD
   or adb device in this sandbox. Root-detection, tamper-resistance and
   screenshot-protection behaviour are unverified.
5. ~~**No dependency-vulnerability scan** was run.~~ **CLOSED.** A CVE sweep of
   the resolved release runtime classpath found exactly one advisory, which has
   been fixed. See "Dependency CVE sweep" below.

## Signing guard — verified

`sign-release.sh` was tested against a throwaway keystore whose certificate
copied nothing but the shape of the production DN:

| Run | Condition | Result |
| --- | --- | --- |
| 1 | throwaway key, no override | **exit 1**, no artifact written, expected `DD:6B:6F:16:…` vs actual `4B:11:9D:22:…` printed |
| 2 | throwaway key, `GAGA_ALLOW_UNPINNED_KEY=1` | **exit 0**, prints "continuing with an UNVERIFIED key" |

The pinned fingerprint is
`DD:6B:6F:16:61:00:E0:DB:29:A3:F5:8A:F7:43:9F:50:65:C0:14:86:32:D7:8C:A5:CD:1D:1A:58:5A:19:AF:13`.

## Dependency CVE sweep

Method: `:app:dependencies --configuration releaseRuntimeClasspath` was resolved
to **313 unique Maven coordinates**, then queried against the OSV.dev
`querybatch` endpoint (100 coordinates per request) with a full advisory fetch
per hit. Reproducible script: `/workspace/cve_sweep.py`.

Result: **one** advisory in the whole graph.

| Package | Version found | Advisory | CVSS v3.1 | Fixed in |
| --- | --- | --- | --- | --- |
| `com.google.guava:guava` | 33.3.1-android | CVE-2026-102554 / GHSA-xxph-c9ww-hj94 | 7.5 — AV:N/AC:H/PR:N/UI:N/S:U/C:N/I:N/A:H | 33.7.2 |

The vector is `CompactHashMap`/`CompactHashSet`/`MapMakerInternalMap`
deserialization causing uncontrolled memory allocation (availability impact
only; no confidentiality or integrity impact). Guava arrives transitively
through `io.grpc:grpc-android` (Firestore) and directly in `feature/qr` for
CameraX's `ListenableFuture`.

Remediation: `gradle/libs.versions.toml` pins `guava = "33.7.2-android"`.
After the bump the graph re-resolves to **312 coordinates with 0 advisory
matches**, and every dependency path that previously requested
32.1.3/33.3.1 now resolves upward to 33.7.2 — no downgrade, no conflict:

```
com.google.guava:guava:33.3.1-android -> 33.7.2-android
com.google.guava:guava:32.1.3-android -> 33.7.2-android
```

The bump was proven safe across the whole release path, not just tests:

| Check | Result |
| --- | --- |
| `testReleaseUnitTest` | BUILD SUCCESSFUL, 267 tests, 0 failures |
| `:app:assembleRelease` | BUILD SUCCESSFUL in 6m24s — R8 + resource shrinking |
| `:app:bundleRelease` | BUILD SUCCESSFUL in 6m16s |
| APK `aapt dump badging` | `gagachat.app` versionCode 81, 2.8.26, minSdk 26, targetSdk 36 |
| APK zip integrity | OK, 52,038,810 bytes |
| AAB zip integrity | OK, 40,096,416 bytes |
| `getIdentifier` targets | `drawable/ic_call_status`, `string/default_web_client_id`, `raw/gaga_message` all present, `flags=0x0` |
| `$$serializer` classes | 98 unobfuscated in `mapping.txt` |

Artifact digests for the Guava-33.7.2 build:

```
37e9b3575224212741509c99b71e1099d865256457732006077d065294fb2e6f  app-release-unsigned.apk
9dbe68ebdfe2a3294ef32c19825e2e062838feacf96bed3a99e951348b619a92  app-release.aab
c9f06cbb4f6a4390c28cf2453fc9c04023c506b11e3f0424fc4150b0ca59ce25  mapping.txt
```

These are **unsigned** artifacts. They carry no release identity and must go
through `sign-release.sh` (or the `publish-signed-android` workflow) to be
signed with the pinned upload key.
