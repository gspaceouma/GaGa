# Producing the signed GaGa release build — runbook

## 1. The signed build already exists

GaGa **2.9.1 (versionCode 83)**, package `gagachat.app`, is signed, published and
verified. It is not waiting on a build.

| Artifact | Bytes | SHA-256 |
|---|---|---|
| `GaGa-2.9.1-release.apk` | 52,054,259 | `10a9fa2b1250b04a97bf14eff1b68d815469883b371a7beac6eb257a3d291e2b` |
| `GaGa-2.9.1-release.aab` | 39,927,961 | `0519fa6ce7573213c60cafda1ada612ef0192c001e015875fd3a4c50d5e24128` |

Both are live on immutable release paths:

- `https://github.com/gspaceouma/GaGa/releases/download/android-2.9.1-build83/GaGa-2.9.1-release.apk`
- `https://github.com/gspaceouma/GaGa/releases/download/bundle-2.9.1-build83/GaGa-2.9.1-release.aab`

Signature, re-checked against the published bytes:

- APK: **v3 + v2**, certificate `c8c02d08…4a1d91`, `CN=GaGa Chat,OU=Mobile,O=GaGa,L=Khartoum,C=SD`
- AAB: **v1 (JAR)**, same certificate
- `pin match: yes` for both (`android-native/ci/release-signing-public.json`)

`hosting/public/app-updates/android.json` advertises these exact URLs, hashes and
sizes, so the update channel and the shipped bytes agree.

> **2.9.0 is superseded.** Its upload keystore password was lost, so the upload
> key was rotated on 2026-12-04 (see `android-native/ci/signing-identities.json`).
> Any instruction below that names 2.9.0, versionCode 82 or certificate
> `89194484…` refers to that retired identity and must not be followed for a new
> build.

## 2. What a sandbox build can and cannot do

**It can compile and package the app.** The 2.9.1 consolidation did exactly that
on a 4 GB / 8.8 GB-disk host:

```bash
python3 ci/prepare.py                       # writes app/google-services.json + local.properties
gradle --no-daemon -Pkotlin.compiler.execution.strategy=in-process \
       -PgagaSkipMinify=true :app:assembleRelease
```

Two constraints matter and are both documented in `app/build.gradle.kts`:

- **R8 needs more than 3.5 GB RSS** for the full GaGa graph (LiveKit + Firebase
  + material-icons-extended). On a constrained host it is OOM-killed, so use
  `-PgagaSkipMinify=true`. The output is unshrunk but otherwise identical.
- **Disk.** SDK + Gradle caches + intermediates need roughly 1 GB of free space
  beyond the caches themselves.

**It cannot sign.** The release keystore is a CI secret and is deliberately
absent from the repository; `app/build.gradle.kts` attaches the signing config
only when a keystore is present, so a sandbox build yields
`app-release-unsigned.apk`. `gh secret list` returns **HTTP 403 — Resource not
accessible by integration**, so this token cannot read or write the secrets.

Signing therefore has to happen in CI (Path A) or on the release owner's
machine (Path B).

## 3. Path A — rebuild signed in CI (recommended)

The signing key stays in GitHub; it never touches a sandbox.

**Step 1 — set the repository secrets** (Settings → Secrets and variables →
Actions). The workflows read these names:

| Secret | Purpose |
|---|---|
| `GAGA_RELEASE_KEYSTORE_BASE64` | `release.jks`, base64-encoded, single line |
| `GAGA_RELEASE_STORE_PASSWORD` | keystore password |
| `GAGA_RELEASE_KEY_ALIAS` | **`gaga-release`** |
| `GAGA_RELEASE_KEY_PASSWORD` | key password (same as store password) |
| `GAGA_PLAY_UPLOAD_KEYSTORE_BASE64` | Play upload key, for the upload-candidate path |
| `GAGA_PLAY_UPLOAD_STORE_PASSWORD` | Play upload store password |
| `GAGA_PLAY_UPLOAD_KEY_PASSWORD` | Play upload key password |
| `GAGA_ADI_REGISTRATION_SNIPPET` | Play ownership verification only |

```bash
base64 -w0 release.jks    # paste the output as GAGA_RELEASE_KEYSTORE_BASE64
```

**Step 2 — fix the alias mismatch first.** `build-signed-candidate.yml` hard-codes
the alias `gaga` in two places (line 56 `keytool … -alias gaga`, line 65
`GAGA_RELEASE_KEY_ALIAS=gaga`), but the pinned production identity's alias is
**`gaga-release`** — that is what `ci/release-signing-public.json`,
`ci/signing-identities.json` and `KEYSTORE-BACKUP.md` all say, and what
`android-repair.yml` uses via the secret. With the secrets configured but the
alias left as `gaga`, `keytool` finds no such alias, `actual` comes back empty,
and the job aborts with *"Keystore identity does not match the pinned GaGa
release certificate."* Change both to `gaga-release` (or read the secret).
This file is under `.github/workflows/`, which this token cannot push to.

**Step 3 — dispatch the build.**

```bash
gh workflow run build-signed-candidate.yml --repo gspaceouma/GaGa --ref main
gh run watch --repo gspaceouma/GaGa
```

It compiles, signs with the pinned key, asserts the certificate against
`ci/release-signing-public.json`, checks `gagachat.app` / versionCode / versionName,
and uploads `GaGa-verified-signed-candidate` (APK + AAB + `SHA256SUMS.txt` +
`signature-verification.txt`).

## 4. Path B — build and sign locally, with the key in hand

On a machine that has the keystore and a JDK 17 + Android SDK:

```bash
python3 android-native/ci/prepare.py
cd android-native
gradle --no-daemon --max-workers=2 \
  '-Dorg.gradle.jvmargs=-Xmx4096m -XX:MaxMetaspaceSize=1536m -Dfile.encoding=UTF-8' \
  :app:assembleRelease :app:bundleRelease
```

Then sign exactly as `android-repair.yml` does — APK with `apksigner` (v2+v3),
AAB with `jarsigner` — using alias `gaga-release`, and verify the result with:

```bash
python3 android-native/ci/verify_artifact_signature.py \
  --artifact app/build/outputs/apk/release/app-release.apk \
  --pin-file android-native/ci/release-signing-public.json
```

## 5. After either path — publish

Publishing is already automated and does not need the key:
`publish-signed-android.yml` downloads the public artifacts, verifies them with
real `apksigner`/`jarsigner`/`aapt`, and mirrors them to the immutable tags. It
triggers when `hosting/public/app-updates/android.json` changes on `main`, or
can be dispatched:

```bash
gh workflow run publish-signed-android.yml --repo gspaceouma/GaGa --ref main
```

**The publish workflow is currently red, for a reason that is now understood.**
It derives its download bases from the version string alone:

```python
release        = '.../releases/download/android-' + version + '/'
bundle_release = '.../releases/download/bundle-'  + version + '/'
stage          = '.../gaga-app-releases/' + version + '/'
```

so for 2.9.1 it asks for `android-2.9.1` / `bundle-2.9.1`, while the artifacts
are actually published under the build-numbered tags `android-2.9.1-build83` /
`bundle-2.9.1-build83`. The Supabase stage path `gaga-app-releases/2.9.1/` does
not exist either. All candidates 404, and the job dies at the first asset:

```
RuntimeError: Verified public asset unavailable: SHA256SUMS.txt
```

It would fail again one line later, because it also asserts
`bundle_config['url'] == bundle_release + bundle_name`, which the build-numbered
URL cannot satisfy. The durable fix is in `ci-workflow-fixes.patch`
(`publish-signed-android.yml` now accepts `-build[0-9]+`), not in
`android.json` — rewriting the manifest to the tag-less URLs would point the
updater at assets that do not exist.

Do **not** work around this by creating duplicate `android-2.9.1` /
`bundle-2.9.1` releases: that would publish a second, unverified copy of a
52 MB APK and a 40 MB AAB and leave two competing "latest" URLs.

## 6. What is still not done, and is not claimed

- The migrations in `supabase/migrations/` are **not applied** — that needs
  Supabase project access this token does not have. It is the real gate between
  the branch and production behaviour.
- Play Integrity is **implemented server-side but not enforced**: no Android
  client integration, no `com.google.android.play:integrity` dependency, and
  the API is not enabled in the Cloud project. Flipping the five enforcement
  flags before that is done would lock out every real client.
- **2.9.1 (83) does contain the consolidated work.** The signed artifacts
  published on 2026-12-04 were built from the merged `main`, so the settings-truth
  registry, wallet hardening, App Lock, FLAG_SECURE/Recents masking, localized
  copy and the premium Profile/Wallet entry are all inside them. What is *not*
  inside them is anything merged after that build — including the release-surface
  fixes at `f1d2df37` and `8168721d`, which are hosting/manifest/docs only and
  change no app code, so no rebuild is needed for them.
- No physical-device QA, no Play internal-track run, no issuer/KYC/BIN contract.
- The four workflow defects below cannot be fixed from this token (see §7).

## 7. State of `main` at `8168721d` (2026-12-05)

Workflow outcomes on the current head:

| Workflow | Result | Cause |
|---|---|---|
| Release privacy checks | **success** | — |
| GaGa Android repair validation | failure | stale Firebase literals, see 7.1 |
| Build approved signed GaGa candidate | failure | signing secrets unset, see 7.2 |
| Publish verified signed GaGa Android release | failure | build-numbered tags, see §5 |

None of the three is a regression from the consolidation: each is a defect in a
workflow file, and `.github/workflows/**` cannot be pushed with this token
(`git push` is rejected for lack of the `workflows` permission). The complete
fix is `ci-workflow-fixes.patch`; `git apply --check` passes against
`main@8168721d`.

### 7.1 Repair validation — stale Firebase literals

The inline `Validate Firebase public configuration` step asserts the retired
project:

```python
assert firebase['project_id'] == 'oumagachat'
assert firebase['gcm_defaultSenderId'] == '545448312835'
```

but `android-native/ci/backend-public.json` — and the real
`app/google-services.json` — carry `oumaga-chat-app` / `685284450078`. The step
dies on line 5 with a bare `AssertionError`, before it ever reaches the Gradle
build. The patch updates both literals. **The manifest is right and the workflow
is wrong; do not "fix" this by editing `backend-public.json`.**

### 7.2 Signed candidate — the key is not configured

`build-signed-candidate.yml` needs `GAGA_RELEASE_KEYSTORE_BASE64` and friends.
They are unset, so the job stops at the identity check. It also hard-codes the
alias `gaga` where the pinned identity uses `gaga-release`; both occurrences are
corrected in the patch, so configuring the secrets alone would not be enough.

### 7.3 The immutable-release 422 is still open

`publish-signed-android.yml`'s mirror step tries to *add*
`signature-verification.txt` to a release that has immutable releases enabled,
and GitHub answers `HTTP 422: Cannot upload assets to an immutable release.`
The step already refuses to *overwrite* an existing asset; it should also refuse
to *add* one. Owner-side options, unchanged: disable immutable releases for the
repository, or make the mirror step additive-safe. The patch does the latter.

Note that the verification half of that job is the part that matters, and when
it had reachable assets it **passed**: it downloaded the published APK and AAB,
matched their SHA-256s against the manifest, ran real `apksigner` against the
pinned certificate and `jarsigner`/`keytool` against the AAB. The published
2.9.1 artifacts are confirmed good by GitHub's own tooling.
