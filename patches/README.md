# Workflow patches

These patches change files under `.github/workflows/`. They are kept as
standalone patches instead of direct commits because the automation token used
to prepare this branch is a GitHub App installation token without the
`workflows` scope, so GitHub rejects any push that touches a workflow file:

```
refusing to allow a GitHub App to create or update workflow
`.github/workflows/<file>` without `workflows` permission
```

Apply them from a checkout whose credentials carry the `workflows` scope. The
one-command path is `patches/apply.sh`, which refuses a dirty tree, applies all
four in order, and commits:

```bash
patches/apply.sh
```

To apply them by hand instead:

```bash
git apply patches/0001-publish-workflow-immutable-release-idempotency.patch
git apply patches/0002-codeql-java-kotlin-manual-build.patch
git apply patches/0003-apksigner-report-format.patch
git apply patches/0004-pin-apksigner-and-derived-report.patch
git add .github/workflows
git commit -m "Fix CodeQL build, immutable-release re-run, apksigner report format"
```

## 0001 — publish workflow immutable-release idempotency

`publish-signed-android.yml` regenerates `signature-verification.txt` into the
staged output directory. On a re-run against an already published, immutable
`android-<version>` release it tried to upload that file, and GitHub answered
`HTTP 422: Cannot upload assets to an immutable release.` The patch makes the
existing-release branch strictly read-only: it compares assets that are already
present and skips anything else instead of adding it. The verification half of
the job is unchanged.

## 0002 — CodeQL `java-kotlin` manual build

CodeQL's `autobuild` runs `./gradlew assemble` without
`android-native/ci/prepare.py`, so it dies at configuration time because
`app/google-services.json` is intentionally not committed. The patch switches
`java-kotlin` to `build-mode: manual`, sets up JDK 21, runs `prepare.py`, then
runs `assembleDebug -x lint -x test`. See `docs/CODEQL_JAVA_KOTLIN_FIX.md`.

## 0003 — apksigner report format

`apksigner verify --print-certs` changed its output between build-tools
releases. Build-tools 35 prints:

```
Signer #1 certificate SHA-256 digest: <hex>
```

Build-tools 36 and later print:

```
V3.0 Signer: certificate SHA-256 digest: <hex>
```

Four workflows matched only the first shape, so `re.search(...)` returned
`None` and the job crashed with `AttributeError` (or, in the production gate,
silently reported the APK as unsigned). The patch matches the invariant part of
the line, `certificate SHA-256 digest:`, in
`publish-signed-android.yml`, `build-signed-candidate.yml`,
`build-play-upload-candidate.yml` and `gaga-play-ownership-verification.yml`.

The same defect was fixed directly in `android-native/ci/verify_production_release.py`,
`hosting/prepare_android_release.py` and `hosting/deploy_verified_release.py`,
because those files are not workflows and could be committed normally.

## 0004 — pin apksigner and compare the derived report by identity

`android-repair.yml` chose its signer with
`find "$ANDROID_HOME/build-tools" -name apksigner | sort -V | tail -1`, i.e. the
highest build-tools present on the runner image. `publish-signed-android.yml`
pins `build-tools/35.0.0`. The two therefore disagreed whenever the runner image
shipped a newer build-tools, and because the two versions render the report
differently (see 0003), the report written at signing time was not byte-equal to
the report the publish job regenerated.

That mismatch is what actually failed run
[47703959214](https://github.com/gspaceouma/GaGa/actions/runs/47703959214):
`AssertionError: Refusing to overwrite an existing different asset:
signature-verification.txt`. The APK itself was correct — the same run's verify
step passed and the published report names the pinned digest
`c8c02d08…4a1d91`.

The patch makes two changes:

1. `android-repair.yml` pins `"$ANDROID_HOME/build-tools/35.0.0/apksigner"`, so
   the tool that signs is the tool the verifier expects.
2. `publish-signed-android.yml` treats `signature-verification.txt` as a
   rendering rather than a build artifact: it asserts the published file names
   the pinned certificate instead of requiring byte equality. This is what lets
   an already-published release re-publish successfully, which the 2.9.6 release
   needs because its report was written by build-tools 36.
