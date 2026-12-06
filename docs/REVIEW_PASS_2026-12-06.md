# Repository review pass — 2026-12-06

**Baseline:** `main@96b319fd` (2.9.1 / versionCode 83)
**Branch:** `fix/chat-wallet-sync-auth-a11y-pass`
**Scope:** correctness and resilience only. No version bump, no new feature flag,
no schema change, no new dependency.

This pass worked through the five areas that were still unexercised after the
2.9.1 consolidation: the chat screen, the wallet, offline/sync semantics,
onboarding/auth, and Material 3 consistency. Every item below is a defect that
was reproduced by reading the code path end to end, not a refactor for taste.

## 1. Chat — send, retry, pagination, drafts

### 1.1 The pagination cursor could skip messages

`feature/chat/.../ChatViewModel.kt` — `loadOlder()`

The cursor was `messages.minOf { it.sortTimestamp }`, and `sortTimestamp` is
`createdAtServer ?: createdAtClient`. A single message that never reached the
server — an offline draft from three days ago, or any message on a device with a
skewed clock — dragged the cursor days into the past. `loadOlder()` then asked
for "messages older than three days ago" and the entire page in between was
**silently skipped**: it was never fetched, and because the page came back full
the UI believed it had paged correctly.

The cursor now comes from `createdAtServer` only. If nothing loaded carries a
server timestamp there is no older server page to ask for, so paging stops
instead of retrying forever.

### 1.2 A failed send destroyed the draft *and* the reply target

`feature/chat/.../ChatViewModel.kt` — `send()`

`send()` cleared `draft`, cleared the `DraftStore` entry and cleared `replyTo`
*before* dispatching. Two failure paths returned without restoring any of it:

- the non-`IOException` path (permissions, validation) restored only `text`, so a
  message composed as a **reply** came back as a bare message on the next tap;
- the `sendText` failure path restored nothing at all, so the composer was empty
  and the user's text was gone.

Both now restore the whole composer state. The restore is guarded by
`if (draft.value.isBlank())` so a late failure cannot overwrite text the user has
started typing since.

### 1.3 Drafts did not survive process death

`core/data/.../preferences/DraftStore.kt`

The class documented itself as a per-conversation draft store, but it was a
`MutableStateFlow<Map<String, String>>` and nothing else. Every draft vanished on
process death — the exact scenario drafts exist for (the user switches to another
app to copy something, Android kills the process, the half-written message is
gone). It is now written through to a dedicated `gaga_drafts` DataStore and
rehydrated at start-up; the in-memory map stays as the synchronous cache the
composer needs on the first frame.

Because hydration is asynchronous, `ChatViewModel` now *follows*
`DraftStore.all` until the user starts typing, instead of reading the store once
in the constructor and missing a draft restored a few milliseconds later.

### 1.4 Drafts leaked across accounts

`core/data/.../repository/AuthRepository.kt` — `clearLocalSession()`

Sign-out wipes the database, the cache and the session, but not the drafts.
Drafts are keyed by conversation id, and conversation ids survive a sign-out, so
the next account to sign in on the same device could find the previous user's
unsent text waiting in the composer. `clearLocalSession()` now calls
`DraftStore.clearAll()`.

### 1.5 Queued and scheduled messages looked identical

`feature/chat/.../components/MessageBubble.kt` — `StatusTick`

`PENDING` and `SCHEDULED` shared `Icons.Outlined.Schedule`, and `PENDING`
announced "Sending" to TalkBack for as long as the message stayed queued — hours,
if the phone was offline. The two states mean opposite things: one is waiting for
the network, the other is waiting for a clock. `PENDING` now uses `CloudQueue`
and announces "Waiting to send".

### 1.6 The only recovery path for a failed message was a 16 dp target

`feature/chat/.../components/MessageBubble.kt` — `StatusTick`

The failed-message retry icon was a bare `Icon` with a 16 dp tap target — a third
of the 48 dp Material minimum, on the one affordance that can rescue a message
that will otherwise never arrive. It is now a `Box` with
`minimumInteractiveComponentSize()` (icon keeps its 16 dp visual size) and
`onClickLabel = "Retry sending"`.

## 2. Offline and sync

### 2.1 A still-uploading attachment burned the send retry budget

`core/data/.../repository/MessageRepository.kt` — `retry()`
`sync/workers/.../MessageSendWorker.kt`

When a message had a local media path but no uploaded URL, `retry()` returned
`AppResult.Failure`. `MessageSendWorker` treated that as a send failure, retried
five times with exponential backoff, then called `markFailed()` — marking a
message terminally FAILED while its upload was still running. The upload would
finish seconds later with nothing left to deliver it, and the user saw a red
"failed" tick on a photo that had in fact uploaded successfully.

`retry()` now returns `AppResult.Loading` ("not ready, ask again later") and
re-enqueues the media upload. The worker treats exhausted `Loading` attempts as
`Result.success()` — it stops, hands ownership back to the media pipeline, and
the pipeline re-enqueues the send after a successful upload. `Loading` never
consumes the retry budget that exists for genuine send failures.

### 2.2 Offline messages could arrive out of order

`core/data/.../repository/MessageRepository.kt` — `retry()`

Every queued message gets its own unique WorkManager job, and WorkManager runs
independent jobs in parallel. Two messages typed in order while offline could
therefore reach the server in the opposite order, so the conversation read as if
the user had answered before the question. `retry()` now refuses to dispatch
while an older `PENDING` message exists in the same conversation, returning
`Loading` (no retry budget spent). The block is bounded: a message that exhausts
its attempts is marked `FAILED` and stops being `PENDING`.

### 2.3 Nothing on screen said a message was queued

`feature/chat/.../ChatScreen.kt`

`ChatUiState.hasQueued` and `ChatUiState.isOnline` existed and were **never
read**. A queued message looked the same whether the phone was online or had been
offline for hours. A banner above the composer now states which it is: "Sending
2 messages…" when online, "You're offline. 2 messages will send automatically
when you reconnect." when not.

## 3. Onboarding and auth

### 3.1 Involuntary sign-out was completely silent

`core/data/.../repository/AuthRepository.kt`
`feature/auth/.../login/LoginViewModel.kt`, `LoginScreen.kt`

`GagaApp` swaps to the auth graph the instant `sessionFlow` becomes null. When
that happened because the refresh token was revoked or had expired, the user went
from reading a chat to a blank sign-in form with no explanation — indistinguishable
from a bug or from having been signed out deliberately.

`AuthRepository` now exposes `sessionEndedReason: StateFlow<String?>` plus
`consumeSessionEndedReason()`. It is set on both involuntary paths (revoked
session, refresh returning `Unauthorized`) and cleared on a successful sign-in and
on a deliberate `signOut()`. The sign-in screen shows it as a dismissible
`errorContainer` banner above the brand header — persistent, not a snackbar,
because the reason has to stay on screen until the user acts on it.

### 3.2 Cold start offline

Audited, no change needed: `SplashViewModel` reads the persisted session
synchronously and never touches the network on the critical path, so an offline
launch with a valid session goes straight to Home and an offline launch without
one goes to Sign In (where the attempt fails with a normal network message).
`validateAndRefresh()` only clears the session on `Unauthorized`, so a network
error at launch keeps the user signed in — which is correct.

## 4. Wallet

Audited `WalletScreen` (931 lines), `SendCoinsScreen`, `WalletActivityScreen`,
`ExternalWalletScreen` and their view models. Empty, loading, refresh-failure and
pagination-failure states are already handled and non-destructive (a failed
refresh keeps the loaded ledger on screen and says so; a failed "load more" keeps
the list). `topUp()` deliberately refuses to fake a funding path, and every figure
in the insights card is derived from the server ledger. No change made.

## 5. Deep links

`app/.../push/DeepLinkRouter.kt`, `app/.../navigation/MainNavHost.kt`

`gagachat://today` mapped to the route `"daily"`, which is not registered in
`MainNavHost` — Daily Life has no destination yet. `navigate()` threw,
`runCatching` swallowed it, and the notification was a silent no-op that left the
user on whatever tab was already open. `"today"` now routes to Home (where the
entry point will live once Daily Life ships), and an unregistered deep-link route
is now logged and falls back to Home instead of doing nothing.

## 6. Material 3 and accessibility

- `contentDescription`: audited every `IconButton` in `feature/` and `app/`. All
  icon-only buttons carry a label; the `contentDescription = null` sites are
  decorative icons inside already-labelled rows, which is the correct choice.
- Touch targets: fixed the failed-message retry (16 dp → 48 dp, §1.6).
- Dark-theme contrast: `ColorContrastTest` already asserts every semantic pair in
  both light and dark; it still passes.
- String externalisation: unchanged, and still the largest known gap — 107
  properties in `GagaStrings` versus ~510 hardcoded `Text("…")` literals. This is
  a mechanical migration that should not be mixed into a correctness pass.

## Verification

- `:core:data:compileDebugKotlin`, `:feature:chat:compileDebugKotlin`,
  `:sync:workers:compileDebugKotlin`, `:feature:auth:compileDebugKotlin`,
  `:app:compileDebugKotlin` — all succeed.
- `:core:data:testDebugUnitTest --tests MessageRegressionTest` — 10 tests, 0
  failures (2 added: the ordering guard blocks on an older queued message in the
  same conversation and does not block across conversations).
- `:feature:chat`, `:feature:auth`, `:feature:wallet` unit tests — pass.
- `python3 -m unittest discover -s ci -p 'test_*.py'` — 96 tests OK.
- `python3 -m unittest discover -s hosting/tests` — 27 tests OK.
- `ci/check_settings_truth.py`, `ci/check_integrity_pins.py`,
  `ci/test_release_privacy.py`, `ci/test_verify_assetlinks.py`,
  `ci/verify_assetlinks.py --strict` — all pass.
