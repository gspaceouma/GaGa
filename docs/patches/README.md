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
