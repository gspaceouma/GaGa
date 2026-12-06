# Review pass — 2026-12-06 (second pass)

This pass closes the defects left open after the first review pass and the 2.9.6
design release. Everything below is on branch `fix/review-2.9.6-hardening`.
Nothing here changes the Room schema (still v12) or the signing identity.

## What was fixed

### 1. In-app updater still pointed at the retired repository owner

`AppUpdateRepository.kt` kept `omarouma/GaGa` in two live constants:

- `APK_DESTINATION` — the browser fallback opened when an APK install cannot use
  the in-app installer. It 404'd.
- `ALLOWED_DESTINATIONS` — the allow-list that decides whether the update screen
  may hand a URL to a browser. It rejected the correct `gspaceouma` URL while
  accepting the dead one.

Both now name `gspaceouma/GaGa`. `AppUpdateVersionTest.kt` fixtures were updated
and a new regression test, `retiredRepositoryOwnerIsRejected`, asserts that the
retired owner is refused and the current owner is accepted. This completes the
"dead release URLs" claim that the 2.9.6 changelog already made for the manifest,
hosting redirects and runbook.

### 2. Unchecked `!!` on nullable values

Every remaining `!!` in non-test Android sources was removed:

| File | Was | Now |
| --- | --- | --- |
| `SupabaseRealtimeClient.kt` | `token!!`, `initialToken!!` after `isCompactJwt` | `?.takeIf(::isCompactJwt)` locals, `checkNotNull` |
| `ViewOncePhotoDialog.kt` | `bytes!!` in the decode block | `bytes ?: error(...)` |
| `ChatViewModel.kt` | `bytes!!` on send | `bytes ?: error(...)` |
| `MessageBubble.kt` | `lat!!`/`lng!!` ×3 | `lat != null && lng != null` smart cast |
| `TranslateDialog.kt` | `state.result!!` | local `translated` + smart cast |
| `SplitBillDialog.kt` | `totalMinor!!` ×2 | null-check + `?.let` |
| `AttachmentBrowserSheet.kt` | `size!!` ×2 | `(size ?: 0L)` |
| `ExternalWalletScreen.kt` | `draft!!` ×3 | `draft?.let { d -> ... }` |
| `DiscoverScreen.kt`, `SendCoinsScreen.kt`, `ProfileSetupScreen.kt`, `EditProfileScreen.kt` | `state.error!!` | `state.error.orEmpty()` inside the null guard |
| `SettingsViewModel.kt` | `flag!!` | `flag == true` |

`grep -rn '!!' android-native --include=*.kt` now returns nothing outside tests
and one explanatory comment.

### 3. Stale public website version

`hosting/public/index.html` and `download.html` advertised `2.9.2 (build 85)` in
visible text and JSON-LD while the committed update manifest and the published
release are `2.9.5` / `88`. Both pages and `hosting/tests/test_seo.py` now say
`2.9.5 (build 88)`.

### 4. Workflow fixes delivered as patches

The automation token is a GitHub App installation token without the `workflows`
scope, so any push touching `.github/workflows/**` is rejected. The two fixes are
checked in under `patches/` and verified with `git apply --check`:

- `patches/0001-publish-workflow-immutable-release-idempotency.patch` — the
  publish job no longer tries to add `signature-verification.txt` to an already
  published immutable release (HTTP 422). The existing-release branch is now
  read-only.
- `patches/0002-codeql-java-kotlin-manual-build.patch` — CodeQL `java-kotlin`
  switches from `autobuild` to `manual`, sets up JDK 21, runs
  `android-native/ci/prepare.py`, then `assembleDebug -x lint -x test`.

`patches/README.md` explains how to apply them from a `workflows`-scoped
checkout.

## Verification run in this pass

| Suite | Result |
| --- | --- |
| `android-native/ci` unit tests | 121 passed |
| `hosting/tests` | 32 passed |
| Edge-function `node --test` suites | 108 passed across 12 functions |
| `check_settings_truth.py` | passed |
| `verify_release_privacy.py` | passed |
| `git apply --check` on both patches | passed |

Kotlin compilation is not run locally: this sandbox has no JDK and no Android
SDK. The branch is built and tested by `android-repair.yml` in CI.

## What remains owner-blocked

These are not code defects and cannot be closed from an agent session:

1. **Signed release.** `build-signed-candidate.yml` needs
   `GAGA_RELEASE_KEYSTORE_BASE64` and the three password/alias secrets. They are
   not present in this environment, and no keystore exists in the tree or in git
   history. The 2.9.6 CI artifact is explicitly unsigned
   (`SIGNING-REQUIRED.txt`). Dispatch also needs `actions: write`, which the
   installation token lacks (HTTP 403).
2. **Workflow patches.** Applying `patches/*` needs the `workflows` scope.
3. **DNS.** `gagachat.app` has no A record, which breaks App Links and Supabase
   auth email links. See `docs/DNS_OUTAGE_GAGACHAT_APP_2026-12-06.md`.
4. **Play Console / Play Integrity enforcement / migrations applied to the live
   project / physical-device QA** remain owner actions, as recorded in
   `docs/GAGA_ANDROID_ZIP_REVIEW_BACKLOG_2026-12-04.md`.

## Exact owner commands for the signed release

```bash
# 1. Build and verify the signed candidate.
gh workflow run build-signed-candidate.yml --repo gspaceouma/GaGa --ref main
gh run watch --repo gspaceouma/GaGa

# 2. Download the verified artifact.
gh run download --repo gspaceouma/GaGa \
  --name GaGa-verified-signed-candidate --dir signed-2.9.6

# 3. Publish: stage the verified APK/AAB, update
#    hosting/public/app-updates/android.json to 2.9.6 / 89 with the real
#    sha256 and size, point the six /downloads/* redirects in BOTH
#    firebase.json and hosting/firebase.json at android-2.9.6, then push to
#    main. publish-signed-android.yml mirrors the immutable releases.
```
