# Patches that need owner credentials

Some changes cannot be pushed by the automation token because the GitHub App it
uses does not hold the `workflows` permission. They are kept here as plain
patches so an owner can apply them with one command.

## `0001-android-repair-transcribe-voice-test.patch`

Adds the `transcribe-voice` node suite to `.github/workflows/android-repair.yml`
so the new Edge Function is covered by CI on every push.

```bash
git apply docs/patches/0001-android-repair-transcribe-voice-test.patch
git commit -am "ci: test transcribe-voice authorization and SSRF guards"
git push
```

The suite itself passes locally: `node --test
supabase/functions/transcribe-voice/tests/auth.test.mjs` (8/8).

## `0002-sql-policy-harness-ci.patch`

Adds a `sql-policy` job to `.github/workflows/android-repair.yml` that spins up
Postgres 15 and runs `supabase/tests/local/run.sh`, which replays the newest
migrations against a Supabase-shaped stub schema and asserts their RPC/RLS
behaviour (membership gating, `anon` grant denial, `SECURITY DEFINER` +
empty `search_path`, RSVP accumulation, delete authorization, and every error
code of `gaga_call_add_participant`). It also adds `supabase/tests/**` to the
workflow's path filter.

```bash
git apply docs/patches/0002-sql-policy-harness-ci.patch
git commit -am "ci: assert migration RPC/RLS policy against a throwaway Postgres"
git push
```

Both suites pass locally:

```
==> 20_call_add_participant_test  (migration: 20261215130000_call_add_participant.sql)
    PASS
==> 10_group_events_test  (migration: 20261215120000_group_events.sql)
    PASS
all suites passed
```

## `0003-publish-to-play.patch`

Adds `.github/workflows/publish-to-play.yml`, the only path by which a build
reaches Google Play. It is manual-dispatch only, defaults to `dry_run: true`,
and refuses to run unless the active signing channel in
`android-native/ci/signing-identities.json` is `verified` **and** approved for
`play_upload`. The job builds the signed AAB, verifies its certificate against
that pin, gates it with `ci/verify_play_upload.py`, then uploads through
`ci/play_upload.py` (Android Publisher v3, `edits` + `bundles.upload` +
`tracks.update` + `edits.commit`). After a successful commit it records the
release in `hosting/public/app-updates/android.json` through
`hosting/mark_play_release.py`, so the in-app updater finally learns which build
Play is serving.

```bash
git apply docs/patches/0003-publish-to-play.patch
git commit -am "ci: add a manual, verified Google Play upload workflow"
git push
```

Required repository secrets:

| Secret | Purpose |
| --- | --- |
| `GAGA_RELEASE_KEYSTORE_BASE64` | base64 of the PKCS12 release keystore |
| `GAGA_RELEASE_STORE_PASSWORD` | keystore password |
| `GAGA_RELEASE_KEY_PASSWORD` | key password |
| `GAGA_PLAY_SERVICE_ACCOUNT_JSON` | service-account JSON with Play Console *Release manager* access |

`ci/play_upload.py` and `hosting/mark_play_release.py` are covered by
`test_play_upload.py` (18 tests) and `hosting/tests/test_mark_play_release.py`
(10 tests), both of which pass locally.

## `0004-capture-play-screenshots.patch`

Adds `.github/workflows/capture-play-screenshots.yml`, which builds the signed
release APK, boots an emulator with KVM, signs in to a dedicated test account
and captures real framebuffer screenshots through
`android-native/ci/capture_store_screenshots_ci.sh` + `ci/ui_driver.py`. Play
rejects mock-ups, and the sandbox that produced this release has no emulator,
so this workflow is the only repeatable way to produce listing art that matches
the shipping build.

```bash
git apply docs/patches/0004-capture-play-screenshots.patch
git commit -am "ci: capture Play store screenshots from the real release build"
git push
```

Additional secrets: `GAGA_TEST_EMAIL`, `GAGA_TEST_PASSWORD`. The account must
be a throwaway whose profile and chats are obviously sample data.

`ci/ui_driver.py` is covered by `test_ui_driver.py` (15 tests), which pins the
node-matching rules so a layout change cannot silently capture the wrong screen.

## `0005-ci-play-upload-and-ui-driver-tests.patch`

Adds the two new Python suites to the existing `android-repair.yml` job so a
regression in the Play upload body or the UI driver fails CI instead of failing
at upload time.

```bash
git apply docs/patches/0005-ci-play-upload-and-ui-driver-tests.patch
git commit -am "ci: run the Play upload and UI driver suites"
git push
```
