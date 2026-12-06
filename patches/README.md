# Workflow patches

These patches change files under `.github/workflows/`. They are kept as
standalone patches instead of direct commits because the automation token used
to prepare this branch is a GitHub App installation token without the
`workflows` scope, so GitHub rejects any push that touches a workflow file:

```
refusing to allow a GitHub App to create or update workflow
`.github/workflows/<file>` without `workflows` permission
```

Apply them from a checkout whose credentials carry the `workflows` scope:

```bash
git apply patches/0001-publish-workflow-immutable-release-idempotency.patch
git apply patches/0002-codeql-java-kotlin-manual-build.patch
git add .github/workflows
git commit -m "Fix CodeQL java-kotlin build and immutable-release re-run"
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
