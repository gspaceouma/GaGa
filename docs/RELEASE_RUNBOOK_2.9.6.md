# GaGa 2.9.6 release runbook

Version: **2.9.6** (versionCode **89**), package `gagachat.app`.
Base: `main` @ `d366aa1`.

## What is already done and verified

| Step | State |
| --- | --- |
| PR #2 merged into `main` | done — merge commit `89e7d75` |
| Version bumped to 2.9.6 / 89 | done — `d366aa1` |
| Dead-owner release URLs repaired | done — `12185f3` |
| Hosting + update manifest consistent | done, 32 hosting tests pass |
| CI guard suite (110 tests) | pass |
| Settings truth guard | pass |
| Release variant compiles + full release unit-test suite | `GaGa Android repair validation` on `d366aa1` |

## What cannot be done from an agent session

Two things require repository-owner authority, and neither is a code problem:

1. **The release keystore.** `build-signed-candidate.yml` restores
   `GAGA_RELEASE_KEYSTORE_BASE64` and verifies its SHA-256 against the pin in
   `android-native/ci/release-signing-public.json`
   (`c8c02d08…1d91`). The keystore is a repository secret and is deliberately
   not in the tree. A build signed with anything else would produce an APK that
   existing installs cannot upgrade over — Android rejects an update whose
   signing certificate differs, so the user would have to uninstall and lose
   local data. Producing a differently-signed "production" APK is therefore
   worse than producing none.
2. **`actions: write` on the automation token.** The GitHub App installation
   token used in this session can read workflows but cannot dispatch them
   (`HTTP 403: Resource not accessible by integration`). `gh workflow run` is
   unavailable.

## The two commands the owner runs

```bash
# 1. Build and verify the signed candidate (APK + AAB, certificate checked
#    against the pinned production identity before and after the build).
gh workflow run build-signed-candidate.yml --repo gspaceouma/GaGa --ref main
gh run watch --repo gspaceouma/GaGa

# 2. Download the verified artifact.
gh run download --repo gspaceouma/GaGa \
  --name GaGa-verified-signed-candidate --dir signed-2.9.6
```

The artifact contains `GaGa-2.9.6-release.apk`, `GaGa-2.9.6-release.aab`,
`SHA256SUMS.txt` and `signature-verification.txt`.

## Publishing

The publisher mirrors an already-published, already-verified release; it does
not bootstrap a new version, because it downloads `SHA256SUMS.txt` from the
manifest's own directory. So publish the release first, then point the manifest
at it:

```bash
# 3. Create the immutable release with all assets in one shot.
gh release create android-2.9.6 \
  signed-2.9.6/GaGa-2.9.6-release.apk \
  signed-2.9.6/SHA256SUMS.txt \
  signed-2.9.6/signature-verification.txt \
  --repo gspaceouma/GaGa --target main \
  --title 'GaGa 2.9.6' --notes-file docs/RELEASE_NOTES_2.9.6.md

gh release create bundle-2.9.6 \
  signed-2.9.6/GaGa-2.9.6-release.aab \
  signed-2.9.6/SHA256SUMS.txt \
  --repo gspaceouma/GaGa --target main --latest=false \
  --title 'GaGa 2.9.6 App Bundle'
```

Then update `hosting/public/app-updates/android.json` with the real
`sha256`/`sizeBytes` from `SHA256SUMS.txt`, bump `latestVersionCode` to 89 and
`latestVersionName` to `2.9.6`, and repoint the six `/downloads/*` redirects in
**both** `firebase.json` and `hosting/firebase.json` to `android-2.9.6`. CI
asserts those two hosting blocks are identical, so they must change together.

Pushing that manifest change auto-runs `publish-signed-android.yml`, which
re-verifies the hash, size, certificate pin and `aapt` badging, then mirrors the
assets. `check_public_surface.py` should then report `update-manifest` and
`download` as PASS for 2.9.6.

## Known red check, unrelated to this release

`Analyze (java-kotlin)` fails on `main` and on every branch. CodeQL's
`java-kotlin` autobuild cannot resolve the Android SDK in that job. The fix is
in `patches/0002-codeql-java-kotlin-manual-build.patch` and is explained in
`docs/CODEQL_JAVA_KOTLIN_FIX.md`; it cannot be pushed from an agent session
because the token lacks the `workflows` scope.

`Publish verified signed GaGa Android release` also currently fails when
re-run against the **already published, immutable** `android-2.9.5` release,
because it tries to attach `signature-verification.txt` to a release that
forbids new assets. That is a workflow idempotency bug, not a release-content
bug: the verification step passes and the release itself is correct. The fix is
`patches/0001-publish-workflow-immutable-release-idempotency.patch`, blocked by
the same `workflows` scope restriction.
