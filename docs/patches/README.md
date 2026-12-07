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
