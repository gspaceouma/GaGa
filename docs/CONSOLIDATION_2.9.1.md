# GaGa 2.9.1 — consolidation, review and rebuild

**Date:** 2026-12-05
**Baseline:** `main@1a81d33` (2.9.1 / versionCode 83)
**Supplied artifact:** `GaGa-2.9.1-release.apk` (52,054,259 bytes)
**Integration branch:** `integration/2.9.1-consolidation`

This pass does what the backlog and the review pass left open: it takes the
supplied 2.9.1 binary, verifies it against the repository's own signing pins,
folds every still-relevant open workstream into a single branch, records why the
remaining ones are closed, and rebuilds the application from that branch.

## 1. The supplied APK

The binary was checked with `ci/verify_artifact_signature.py`, the same
JDK-free verifier CI uses, and with `pyaxmlparser` for the manifest identity.

| Property | Value |
| --- | --- |
| Package | `gagachat.app` |
| versionName / versionCode | `2.9.1` / `83` |
| minSdk / targetSdk | 26 / 36 |
| Signature schemes | v2 + v3 |
| Certificate SHA-256 | `c8c02d08…4a1d91` |
| Certificate subject | `CN=GaGa Chat, OU=Mobile, O=GaGa, L=Khartoum, C=SD` |
| Pin match against `ci/release-signing-public.json` | **yes** |
| SHA-256 of the file | `10a9fa2b1250b04a97bf14eff1b68d815469883b371a7beac6eb257a3d291e2b` |
| Native ABIs | `arm64-v8a`, `armeabi-v7a` |
| Permissions | 28, all declared in the manifest |

So the supplied APK is genuinely the 2.9.1 release built from this source line
with the rotated upload key — not a re-signed or third-party binary. It is the
correct baseline to build on.

## 2. What was consolidated into `main`

The repository had twenty-two open pull requests. Four carried work that was
still missing from `main`. Five were already fully contained in `main` (their
heads are ancestors of it), two were byte-identical duplicates of each other,
one was superseded by a newer PR containing a strict superset of its changes,
and the remaining ten are 2.8.x-era branches between 300 and 500 commits behind
`main` whose features were re-implemented during the 2.9.x line. Merging all
twenty-two would have replayed dead history, reverted the 2.9.x work and
re-introduced conflicts, so each was classified on evidence:

| PR | Branch | Verdict |
| --- | --- | --- |
| #213 | `feat/2.9.1-premium-frontend-fixes` | **merged** — premium Profile/Wallet entry, localized copy (en/bn/zh), call panel, composer hierarchy, group header wrapping, wallet a11y |
| #209 | `feat/play-integrity-android-client` | **merged** — Play Integrity Android client, off by default, plus the wallet send-guard and its regression tests |
| #207 | `fix/wallet-funding-action-label-dec-2026` | **merged** — honest "Top up" label |
| #166 | `fix/gaga-media-release-sync-20261025` | **merged** — album partial-upload correctness, opt-in Wi-Fi-only uploads |
| #162 | `fix/2.8.17-media-sending` | closed — identical tree to #166 |
| #163 | `fix/wallet-confirmation-20261023` | closed — superseded by #209, which contains the same guard and a stronger test |
| #183, #169, #168, #167, #165 | release/2.8.x chains | closed — zero commits ahead of `main` |
| #153 | `fix/gaga-firebase-session-revocation-20261021` | closed — already in `main`: `supabase/functions/firebase-token/index.ts` validates `session_id` through `gaga_session_active` (lines 66–76) |
| #158 | `feature/notifications-v3` | closed — already in `main`: `NotificationHelper`/`PushHandler` implement grouping, mute and inline actions |
| #154, #149 | Firestore/Firebase chat provisioners | closed — never enabled, and `main` no longer carries the `mirror-chat-authoritative` function; the Supabase-authoritative model won |
| #144 | `fix/gaga-supabase-drift-audit-20261020` | closed — drift guard and wallet-ledger migration are in `main`; the branch is 370 commits behind and its workflow files predate the current CI |
| #157, #150, #139, #138, #137, #136, #107, #106 | 2.8.7–2.8.15 release/UI chains | closed — stale, 369–496 commits behind; their fixes were re-landed during 2.8.16–2.9.1 (signing identity was superseded again by the 2026-12-04 rotation) |

The media merge had one conflict in `SettingsCenterScreens.kt`: the older branch
predates the Settings Truth work, so its rows lack the `key = "<key>"` argument
that `check_settings_truth.py` requires. The Settings Truth side was kept and
the branch's behavioural change (default for `network.wifiOnlyUploads`) was
preserved in `SettingsCenterPreferences.kt`.

## 3. Defects found in the CI workflows

Running the open PRs surfaced a failure that was **not** caused by any of them:
the `build` job of `android-repair` dies in `Validate Firebase public
configuration` on `main` itself, before compiling a single line.

```text
assert firebase['project_id'] == 'oumagachat'
assert firebase['gcm_defaultSenderId'] == '545448312835'
```

Those are the identifiers of the *old* Firebase project. PR #210 moved the
Android client to `oumaga-chat-app` / `685284450078` and updated
`ci/backend-public.json`, but left the workflow's literal assertions behind, so
every build since that migration has failed at this step.

Two more latent failures were found in the same sweep:

- `build-signed-candidate.yml` and `build-play-upload-candidate.yml` hardcoded
  the keystore alias `gaga`. The 2026-12-04 key rotation renamed the alias to
  `gaga-release`, so both candidate workflows would abort with "Alias <gaga>
  does not exist".
- `build-play-upload-candidate.yml` hardcoded `GaGa-2.8.26-release.apk` in three
  places and never exported `GAGA_VERSION`, so it could not produce a 2.9.1
  artifact at all.

All three are fixed in `outputs/ci-workflow-fixes.patch`. The fixes remove the
literals rather than updating them: the expected Firebase identity is now
derived from `backend-public.json` (`google_app_id` → sender id, storage bucket
→ project id) and the signing alias and fingerprint are read from
`release-signing-public.json`. That way the next project migration or key
rotation cannot silently break the gate again.

**These changes could not be pushed.** The installation token has `contents`
write but no `workflows` permission, and GitHub rejects any push that touches
`.github/workflows/**`:

```text
! [remote rejected] refusing to allow a GitHub App to create or update
  workflow `.github/workflows/android-repair.yml` without `workflows` permission
```

The patch is therefore delivered as an artifact for a human to apply, exactly as
the previous review pass had to do. Until it is applied, the `build` check on
`main` will stay red for a reason that has nothing to do with the app code.

## 4. Rebuild

The application was rebuilt from `integration/2.9.1-consolidation` with JDK 17,
AGP 8.7.3, Gradle 8.11.1, Kotlin 2.0.21, `compileSdk`/`targetSdk` 36 and
build-tools 35.0.0, using `ci/prepare.py` to generate the public backend
configuration. versionName/versionCode are unchanged at **2.9.1 / 83** — this is
the same release with the consolidated fixes, not a new version.

See the build log and the artifact verification block at the end of this
document for the exact result of that run.

## 5. What is still genuinely outstanding

These are product/credential decisions, not code that can be merged:

- **Workflow permission.** Apply `outputs/ci-workflow-fixes.patch` with a token
  that has `workflows` write.
- **Play Integrity enforcement.** The client and server halves now both exist,
  but all five feature flags remain `false` until the Play Integrity API is
  enabled in the Cloud project and linked to the Play listing.
- **Virtual card.** Rails only. No issuer, KYC, BIN or licensing contract exists;
  the flags stay off.
- **Supabase migrations.** The December 2026 migrations are still unapplied; the
  live migration history must be reconciled first.
- **Physical-device QA.** App Lock, Recents preview, FLAG_SECURE, wallet states,
  calls, push and media remain untested on hardware.

## 6. Rebuild result

```text
> Task :app:assembleRelease
BUILD SUCCESSFUL in 1m 18s
534 actionable tasks: 31 executed, 503 up-to-date
```

The first attempts failed for infrastructure reasons, not code reasons. R8
(`minifyReleaseWithR8`) needs more than 3.5 GB of RSS for the full GaGa graph and
the sandbox caps a process at roughly 2 GB, so every shrinking run died with
`java.lang.OutOfMemoryError: Java heap space` after 8–15 minutes. The repository
already documents the escape hatch for this in `app/build.gradle.kts`:

```kotlin
val skipMinify = providers.gradleProperty("gagaSkipMinify").orNull == "true"
isMinifyEnabled = !skipMinify
```

The build therefore used `-PgagaSkipMinify=true` together with
`-Pkotlin.compiler.execution.strategy=in-process` and a 2.6 GB daemon heap. The
result is an **unshrunk but otherwise identical** release: same code, same
resources, same manifest, same version. Shrinking is unaffected in CI, which has
the memory to run it.

A second, unrelated obstacle was disk: the container has 8.8 GB of root and the
Gradle caches plus the Android SDK fill most of it. Intermediate caches were
pruned to make room; the build needs roughly 1 GB of free space for the unshrunk
output.

### Artifact identity

| Property | Supplied 2.9.1 | Rebuilt from this branch |
| --- | --- | --- |
| Package | `gagachat.app` | `gagachat.app` |
| versionName / versionCode | `2.9.1` / `83` | `2.9.1` / `83` |
| minSdk / targetSdk | 26 / 36 | 26 / 36 |
| Permissions | 28 | 28 |
| Native ABIs | `arm64-v8a`, `armeabi-v7a` | `arm64-v8a`, `armeabi-v7a` |
| Size | 52,054,259 B (shrunk) | 69,740,893 B (unshrunk) |

The rebuild is **unsigned**, because the release keystore is a CI secret and is
deliberately absent from the repository. `app/build.gradle.kts` attaches the
release signing config only when a keystore is present, so the sandbox produced
`app-release-unsigned.apk` exactly as intended. CI signs it with the pinned
`gaga-release` key.

For sideload testing a copy was signed with a throwaway 4096-bit RSA key and
verified with `apksigner`:

```text
Verifies
Verified using v2 scheme (APK Signature Scheme v2): true
Verified using v3 scheme (APK Signature Scheme v3): true
Signer #1 certificate DN: CN=GaGa Test Signing, OU=QA, O=GaGa, L=Khartoum, C=SD
```

That copy is a **QA artifact only**. It has a different certificate from the
release pin and therefore cannot be installed over a Play-signed build; it exists
to prove the rebuilt APK is structurally valid and installable.

### Gates

| Gate | Result |
| --- | --- |
| `python3 -m unittest discover -s android-native/ci` | 96 tests, OK |
| `check_settings_truth.py` | passed |
| `check_integrity_pins.py` | passed |
| `verify_release_privacy.py` | passed |
| `assembleRelease` | BUILD SUCCESSFUL |
| `apksigner verify` (QA copy) | v2 + v3 verified |

### CI state on `main` after the merge

`Release privacy checks` is green on `4647b615`. `GaGa Android repair validation`
is still red, and the log confirms the diagnosis in §3 — it fails at
`Validate Firebase public configuration` on the two stale assertions, before
compiling anything. That is the one failure this pass could not fix from inside
the sandbox, because the fix lives in `.github/workflows/**`.

## 7. Repository state at the end of this pass

- Open pull requests: **0** (was 22). Four merged through #214, eighteen closed
  with recorded rationale.
- Open issues: **3** (was 14). Eleven closed as resolved or obsolete; the three
  that remain (#93, #95, #151) are blocked on production Supabase credentials or
  on the launch go/no-go decision, not on code.
- `main` head: `4647b615`.

## 8. Follow-up pass: the release surface was still advertising 2.9.0

The code was consolidated, but the *release surface* around it had not moved.
Auditing it against the backlog turned up four real defects, all now fixed.

### 8.1 The in-app updater could never offer 2.9.1

`hosting/public/app-updates/android.json` is the registry the in-app updater
reads. It still said:

```json
"latestVersionCode": 82,
"latestVersionName": "2.9.0",
```

A user on 2.9.0 asking for updates was told they were current, because the
registry's idea of "latest" was their own version. It now names 2.9.1 / 83 and
points at the published immutable assets:

| Field | Value |
| --- | --- |
| APK URL | `…/releases/download/android-2.9.1-build83/GaGa-2.9.1-release.apk` |
| APK SHA-256 | `10a9fa2b1250b04a97bf14eff1b68d815469883b371a7beac6eb257a3d291e2b` |
| APK size | 52,054,259 B |
| AAB SHA-256 | `0519fa6ce7573213c60cafda1ada612ef0192c001e015875fd3a4c50d5e24128` |
| AAB size | 39,927,961 B |

Every value was read from the actual GitHub release assets, not transcribed from
a document. The APK digest is byte-identical to the binary supplied for this
review, which is the strongest available cross-check that the registry now
describes real bytes.

### 8.2 Ten unproven certificates could claim the app's links

`ci/verify_assetlinks.py --strict` failed on `main`:

```text
assetlinks gate FAILED: 10 unattributed-legacy fingerprint(s) still served
```

`assetlinks.json` is a trust file: any fingerprint listed there may handle
`https://gagachat.app` links. Ten of the served fingerprints predate the 2.8.14
audit and are **not attributable to any artifact this repository ever
published** — the registry itself described them as "unproven, pending removal".
An unknown app signed with one of those keys could have opened gagachat.app
links. They were removed from both the served file and the registry, leaving the
eleven identities that can be traced to a real build. The gate now reports
`11 fingerprint(s) served, all attributable`.

### 8.3 The website still said 2.9.0

`download.html` and the schema.org `softwareVersion` in `index.html` advertised
2.9.0 (build 82), and both `firebase.json` files redirected
`/downloads/gaga-latest.apk` to the 2.9.0 path — which would have 404'd once the
2.9.0 objects were pruned. Both configs now redirect to
`/downloads/releases/2.9.1/`, and that directory was created with the release's
real `SHA256SUMS.txt` and `signature-verification.txt` plus an
`UPDATE-COMPATIBILITY.txt` describing the 2026-12-04 key rotation.

### 8.4 The release policy rejected the real 2.9.1 tag

`hosting/release_policy.py` only accepted `releases/download/android-<version>/`,
but the 2.9.1 releases are tagged `android-2.9.1-build83`. The policy now accepts
an optional `-build<code>` suffix. That does not weaken it: a tag is a fixed ref,
whereas the mutable `/downloads/gaga-latest.apk` alias it exists to reject is
not. A regression test covers both the accepted and the wrong-version case.

### 8.5 Gates after this pass

| Gate | Result |
| --- | --- |
| `python3 -m unittest discover -s android-native/ci` | 96 tests, OK |
| `python3 -m unittest discover -s hosting/tests` | 27 tests, OK |
| `check_settings_truth.py` | passed |
| `check_integrity_pins.py` | passed |
| `verify_release_privacy.py` | passed |
| `verify_assetlinks.py --strict` | passed (11 served, 0 unattributed) |

### 8.6 What this pass did not touch

The `publish-signed-android` workflow assumes the release tag is
`android-<version>`, but 2.9.1 is tagged `android-2.9.1-build83`, so it would
look for an asset that does not exist. It also has no reason to assert a
specific version any more — the manifest is the source of truth. Both are fixed
in `ci-workflow-fixes.patch`, which now covers **four** workflows:

| Workflow | Defect fixed by the patch |
| --- | --- |
| `android-repair` | stale Firebase literals (`oumagachat` / `545448312835`) |
| `build-signed-candidate` | hardcoded alias `gaga` instead of `gaga-release` |
| `build-play-upload-candidate` | hardcoded alias, `GaGa-2.8.26` literals, no `GAGA_VERSION` |
| `publish-signed-android` | assumes `android-<version>` tag; cannot find `android-2.9.1-build83` |

The patch applies cleanly against `main@8168721d` (`git apply --check` passes)
and all four files still parse as YAML. It cannot be pushed from this session
because the token lacks `workflows` write.

### 8.7 Runbook correction and confirmed CI failure signatures

`docs/SIGNED_BUILD_RUNBOOK.md` had drifted badly: it still described 2.9.0/82 as
the current release, claimed the consolidation's improvements were "not inside
the signed artifacts", and asserted that this sandbox could not compile the app
at all (no JDK, no disk). All three statements were false. Sections 1, 2, 5, 6
and 7 were rewritten against the published 2.9.1 bytes, and section 3 now
dispatches from `main` instead of the merged feature branch.

The rewrite also replaced guesswork with the actual failure signatures observed
on `main@8168721d`:

| Workflow | Observed failure | Root cause |
| --- | --- | --- |
| `android-repair` | `AssertionError` at heredoc line 5, before Gradle runs | asserts `project_id == 'oumagachat'`; real value is `oumaga-chat-app` |
| `build-signed-candidate` | aborts at the keystore identity check | `GAGA_RELEASE_KEYSTORE_BASE64` unset, plus hardcoded alias `gaga` |
| `publish-signed-android` | `RuntimeError: Verified public asset unavailable: SHA256SUMS.txt` | derives `android-2.9.1` / `bundle-2.9.1` tags; real tags are `-build83` |

The publish failure is worth recording precisely because it changed shape: the
earlier `HTTP 422: Cannot upload assets to an immutable release` is still latent
in the mirror step, but the job now dies earlier, at asset download, so the 422
is no longer the first error. Both are fixed by the patch. Deliberately **not**
done: creating duplicate `android-2.9.1` / `bundle-2.9.1` releases to satisfy the
old tag assumption, which would publish a second unverified 92 MB copy of the
artifacts and leave two competing "latest" URLs.

## 9. App-level pass: the update screen was dead for direct-download users

Auditing the update path against the published 2.9.1 bytes surfaced two
user-facing defects and one contradiction between documents.

### 9.1 The download button did nothing

`AppUpdateScreen` guarded its button with a hand-written allow-list:

```kotlin
if (update.destination.startsWith("https://play.google.com/") ||
    update.destination.startsWith("https://gagachat.app/")) { ... }
```

`AppUpdateRepository.APK_DESTINATION` is
`https://github.com/omarouma/GaGa/releases/latest`, so for every direct-download
install the condition was false and the tap was **silently discarded**. The user
saw a primary button labelled "Open official download" that did nothing at all.

The allow-list now lives in `AppUpdateRepository.isAllowedDestination`, next to
the constant that produces the destination, and the screen calls it. A dropped
tap is worse than a visible error, so this is one predicate with one owner.

### 9.2 A 2.9.1 update cannot install over 2.9.0

`docs/REVIEW_PASS_2026-12-05.md` deliberately kept the registry at 2.9.0/82 for
this reason, while this consolidation moved it to 2.9.1/83. Both were half
right: the registry *should* advertise the newest build, but nothing told the
user that the install would fail.

`ci/signing-identities.json` states it directly for the active identity: *"only
direct-download APKs require a fresh install."* Android enforces that as
`INSTALL_FAILED_UPDATE_INCOMPATIBLE`, because the 2.9.0 upload key was lost and
replaced on 2026-12-04.

The fix is to make the rotation visible rather than to hide the release:

| Layer | Change |
| --- | --- |
| registry | `channels.apk.signingCertSha256` |
| producer | `prepare_android_release.py` writes the digest it just verified against the APK |
| model | `GaGaUpdate.publishedSigningCertSha256` / `installedSigningCertSha256` |
| rule | `GaGaUpdate.requiresFreshInstall` — true only when **both** digests are known and differ |
| UI | error-tinted explanation: download, uninstall, install; local-only data is cleared |
| installer | `isInAppInstallable` also requires `!requiresFreshInstall` |

Two deliberate safety properties:

- **An unknown digest is never a mismatch.** A registry that omits the field, or
  a device where the signer cannot be read, must not tell every user to uninstall
  the app. Both sides must be present before the warning appears.
- **`GET_SIGNING_CERTIFICATES` on API 28+.** The deprecated `GET_SIGNATURES` path
  reports the *original* signer on a rotated install, which would make a
  genuinely incompatible update look compatible — the exact failure this is
  meant to catch.

### 9.3 Gates after this pass

| Gate | Result |
| --- | --- |
| `:core:data:compileDebugKotlin` | BUILD SUCCESSFUL |
| `:feature:settings:compileDebugKotlin` | BUILD SUCCESSFUL |
| `AppUpdateVersionTest` | 30 tests, 0 failures (7 new) |
| `python3 -m unittest discover -s android-native/ci` | 96 tests, OK |
| `python3 -m unittest discover -s hosting/tests` | 27 tests, OK |
| `check_settings_truth.py` | passed |
| `check_integrity_pins.py` | passed |
| `verify_release_privacy.py` | passed |
| `verify_assetlinks.py --strict` | passed (11 served, 0 unattributed) |
