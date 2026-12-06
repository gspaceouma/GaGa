# GaGa 2.9.2 — release notes

**Baseline:** `main@4d4595b9` (2.9.1 / versionCode 83 plus the review pass)
**Release:** `2.9.2` / versionCode **85**
**Package:** `gagachat.app`
**Signing identity:** unchanged — alias `gaga-release`, certificate
`c8c02d08fb92a228eabd06c7a08651a0119e696ed50d97a4f914a709f84a1d91`

2.9.2 is a correctness release. It ships no new screens and no schema change; it
fixes twelve defects found in the five-area review pass (`docs/REVIEW_PASS_2026-12-06.md`)
and bumps the version so the in-app updater can offer it.

## What changed for users

**Messages no longer disappear.** A failed send used to wipe the composer and
drop the reply target, so a message written as a reply came back as a bare
message — or vanished entirely. Both are restored now, and drafts survive process
death instead of dying with the app.

**Queued messages say what they are doing.** A message waiting for the network
used to look identical to a scheduled one, and nothing on screen explained why it
had not arrived. There is now a banner above the composer that distinguishes
"Sending N messages…" from "You're offline. N messages will send automatically
when you reconnect."

**Messages arrive in the order they were typed.** Two messages composed offline
could reach the server in reverse order, making a conversation read as though the
user answered before the question. The outbox now sends older queued messages
first.

**Photos no longer show a false "failed" tick.** An attachment whose upload was
still running was counted as a send failure, burning the retry budget and marking
the message terminally failed while the upload succeeded seconds later.

**An expired session explains itself.** Being signed out involuntarily dropped
the user on a bare login form with no explanation. The sign-in screen now says
why, in a dismissible banner.

**Scrolling back through a long conversation no longer skips messages.** The
pagination cursor was taken from a timestamp that falls back to the device clock,
so one old unsent message could jump the cursor days into the past and silently
skip every message in between.

**"Today" notifications open the app.** `gagachat://today` mapped to a
destination that was never registered, so those notifications did nothing at all.
They now open Home, and any unregistered deep link is logged and falls back to
Home rather than being swallowed.

**Accessibility.** The failed-message retry was a 16 dp tap target — a third of
the Material minimum — on the only control that can rescue a message. It now meets
the 48 dp minimum and carries a "Retry sending" action label. Queued messages
announce "Waiting to send" instead of "Sending".

## What did not change

Wallet and daily-life states were audited and needed no changes: refresh failures
keep the loaded content, pagination failures are non-destructive, and the send
flow uses a real nullable balance with an explicit confirmation step. Cold-start
routing was audited and is already correct with no network at launch.

String externalisation is **not** part of this release. 107 strings are in
`GagaStrings` against roughly 510 hardcoded literals; that migration is mechanical
and belongs in its own change, not mixed into a correctness release.

## Verification

Compilation of `:core:data`, `:feature:chat`, `:sync:workers`, `:feature:auth` and
`:app`; `MessageRegressionTest` 10/10 including two new outbox-ordering tests; 96
CI tests and 27 hosting tests; and all five repository gates
(`check_settings_truth`, `check_integrity_pins`, `test_release_privacy`,
`test_verify_assetlinks`, `verify_assetlinks --strict`).

## Known outstanding, not in this release

- `ci-workflow-fixes.patch` is still unapplied: the `android-repair` workflow
  asserts `project_id == 'oumagachat'` while the real project is
  `oumaga-chat-app`, and `publish-signed-android` derives an `android-<version>`
  tag. Both live in `.github/workflows/`, which the automation token cannot push.
- Play Integrity, Supabase migration reconciliation (#93/#95) and physical-device
  QA remain credential- or hardware-gated.
