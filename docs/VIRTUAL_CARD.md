# Virtual Card — status, gates and safety rails

**Status: not available. Every money flag is OFF. No card is issued and no money
moves.**

This document is the written answer to "can I get a virtual card?". It exists so
that the answer lives in the repository rather than being implied by a screen, a
commit message or someone's memory. It describes what has been built, what has
deliberately *not* been built, how the client and the server are prevented from
disagreeing, and what has to be true before any flag may be turned on.

It was last rewritten for **2.14.0**, which added the client-visible flag
surface, the display-only card projection, the waitlist, and the whole Android
card flow. The review report for that release is
[`WALLET_VIRTUAL_CARD_2.14.0.md`](WALLET_VIRTUAL_CARD_2.14.0.md).

---

## 1. What a virtual card actually requires

A virtual debit card is not a UI feature. Issuing one means becoming, or
partnering with, a regulated card issuer and programme manager. At minimum:

| Gate | What it means | Owner |
| --- | --- | --- |
| Issuing partner | A signed contract with a card issuer / BIN sponsor and a programme manager. Without a BIN there is no card to issue. | Business + legal |
| KYC / KYB | Identity verification for every cardholder, plus business verification for the programme. Sanctions and PEP screening. | Compliance |
| AML programme | Transaction monitoring, suspicious-activity reporting, record retention. | Compliance |
| PCI DSS | Card data must never touch our servers. Scope reduction via issuer-hosted fields or network tokenisation. | Engineering + security |
| Licensing | Money transmission / e-money authorisation in each jurisdiction served, or reliance on the partner's licence. | Legal |
| Consumer disclosures | Fee schedule, expiry, dispute and chargeback paths, cardholder agreement. | Legal + support |
| Support runbook | Lost/stolen, fraud freeze, refunds, chargeback evidence. | Support |

None of these are code problems, and none of them are satisfied today. That is
why the flags are off, and it is why no amount of client-side work can make a
card appear.

---

## 2. The honesty doctrine

Four rules govern every line of card code in this repository. They are stated
here because they are the reason several obvious-looking features are missing.

**The server owns every money decision.** A boolean compiled into an APK cannot
stop a request that the backend would accept, and it cannot enable one the
backend would refuse. Flags are read from `public.wallet_feature_flags` through a
`SECURITY DEFINER` function; the client mirror is a convenience for offline
rendering and a guard against offering a flow that is known to be off, never an
authority.

**Nothing is reported as done until the server says it is done.** A waitlist
button that writes nothing and then says "you're on the list" is a lie. The
`/interest` endpoint only answers `recorded: true` after the insert committed,
and the Android repository converts a `recorded: false` response into a failure
rather than a cheerful confirmation. A refusal is not an error — the server
answered, and the answer is "not for you yet, because X" — but a *failed write*
is always an error.

**The client never invents copy about availability.** The Edge Function returns a
stable reason code and a server-authored sentence. The screen renders that
sentence. It does not paraphrase "cards are coming soon" out of a
`VIRTUAL_CARD_DISABLED` code, because that would be a promise the business has
not made.

**Sensitive card data has no representation in this codebase.** There is no
field, no DTO, no column and no log line for a PAN, a CVV or a full expiry. This
is not enforced by discipline; it is enforced by the absence of a place to put
the data, plus a webhook guard that rejects any issuer payload containing one.

---

## 3. What has been built

### 3.1 Database

`supabase/migrations/20261204000100_virtual_card.sql` created the storage:

- `virtual_cards` — **display metadata only**: issuer card id, issuer, brand,
  last four digits, expiry month/year, status, currency, daily limit. There is a
  `CHECK (last4 ~ '^[0-9]{4}$')` constraint and a unique
  `(issuer, issuer_card_id)` constraint. There is deliberately **no column for a
  PAN, CVV or full expiry**.
- `virtual_card_events` — the issuer webhook inbox, with
  `unique (issuer, provider_event_id)` so a replayed webhook cannot double-apply.
- Row-level security: a user may `select` their own card row; **all client writes
  are revoked**. Only the service role writes.
- The wallet ledger type check is extended with `card_funding`, `card_spend` and
  `card_refund`, so card movements land in the same append-only
  `wallet_transactions` ledger as every other balance change rather than in a
  parallel table with its own arithmetic.
- Flags `virtual_card` and `virtual_card_funding` are seeded `false`.

`supabase/migrations/20261204000400_wallet_client_flags.sql` (2.14.0) added the
three things the client needed and did not have:

- **`wallet_client_flags()`** — the only client-readable view of the flag table.
  It is `stable security definer set search_path = public, pg_catalog, pg_temp`
  and returns exactly four booleans: `virtual_card`, `virtual_card_funding`,
  `coin_top_up`, `real_money_p2p`. That fixed shape *is* the security property: a
  column added to `wallet_feature_flags` later — a kill-switch reason, an internal
  owner, a rollout percentage — cannot leak through this function, because the
  return type was pinned at creation time. Execute is revoked from `public` and
  `anon` and granted to `authenticated` and `service_role` only.
- **`virtual_cards_for_me()`** — the display projection. The client *could* read
  `virtual_cards` directly, but a table read returns every column, so a sensitive
  column added in a future migration would start shipping to the app with no code
  change and no review. This function pins the projection to
  `(id, brand, last4, exp_month, exp_year, status, currency, daily_limit,
  created_at)` filtered by `c.user_id = auth.uid()` and ordered newest first.
- **`virtual_card_interest`** — the waitlist. One row per user
  (`user_id` primary key), an optional `note` bounded to 280 characters by a
  `CHECK`, and a `status` constrained to `waiting | invited | declined |
  converted`. Exactly two RLS policies exist: `select` own row, and `insert` own
  row **with `status = 'waiting'`**. There is no update and no delete policy, so a
  client cannot promote itself to `invited` and cannot erase its request; both are
  service-role actions. `revoke all` then `grant select, insert` is explicit
  rather than relying on defaults. A `virtual_card_interest_touch()` trigger keeps
  `updated_at` honest.

The `coin_top_up` flag row was inserted here as well. The Android mirror constant
already existed; inserting the row means the server answer and the client
constant describe the same thing instead of one of them being absent.

### 3.2 Edge Function

`supabase/functions/virtual-card/card.mjs` is pure, testable logic:

- `verifySignature` — Stripe-style `t=...,v1=...` HMAC over
  `${timestamp}.${rawBody}`, constant-time comparison, 300-second tolerance,
  rejection of duplicate conflicting signature keys.
- `assertNoCardData` — recursively rejects any payload containing `pan`, `cvv`,
  `number`, `card_number`, etc. If an issuer ever sends card data, the webhook
  fails rather than storing it.
- `toStoredCard` / `toPublicCard` — explicit whitelists, so a new issuer field
  cannot silently leak into storage or into the client response.
- `decideIssuance` — fails closed in a fixed order:
  `VIRTUAL_CARD_DISABLED` → `VIRTUAL_CARD_FUNDING_DISABLED` →
  `KYC_SOURCE_NOT_CONFIGURED` → `KYC_REQUIRED`. The order matters: it is the
  order in which a user would have to satisfy the gates, so the first refusal is
  the most actionable one.
- `REASON_MESSAGES` / `describeReason` — the server-owned sentences. An unknown
  code returns `null` rather than a guess, and the client has its own neutral
  fallback for that case.
- `normaliseInterestNote` — trims, treats blank as absent, and **rejects** an
  over-long note with `NOTE_TOO_LONG` rather than silently truncating it. Cutting
  a user's message without telling them is the kind of small dishonesty this
  module exists to avoid.

`supabase/functions/virtual-card/index.ts` is the Deno entry point. Router order
is deliberate: method check → configuration check → `/webhook` → `verifyUser` →
`/interest` → user path. The webhook is reached before authentication because it
authenticates with an HMAC, not a JWT; everything else requires a verified user.
`VIRTUAL_CARD_KYC_SOURCE` must equal `"issuer"` for KYC to be considered wired at
all — an empty or unrecognised value yields `KYC_SOURCE_NOT_CONFIGURED` instead
of optimistically assuming verification exists. The user path returns
`503 VIRTUAL_CARD_DISABLED` while the flag is off and never fabricates a card. The
webhook verifies the signature *before* touching the database, then inserts first
and lets the unique constraint handle replays.

`supabase/functions/virtual-card/tests/card.test.mjs` covers signature
verification, tampering, replay windows, malformed events, card-data rejection,
whitelisting, the issuance gate order, reason messages and note normalisation.
Run with `node --test supabase/functions/virtual-card/tests/card.test.mjs`.

`supabase/tests/wallet_virtual_card_contract.sql` is a read-only SQL suite that
asserts the *shape* of the 2.14.0 migration: both functions exist and are
`prosecdef`, their return columns are exactly the documented list, `anon` cannot
execute either, the projection contains no `pan`, `cvv`, `cvc`, `card_number`,
`issuer_card_id`, `issuer` or `user_id`, `virtual_card_interest` has RLS enabled
with exactly two policies, and `authenticated` cannot select
`wallet_feature_flags`. It is registered in `supabase/tests/run.sh` and in
`android-native/ci/test_supabase_sql_suites.py`'s `READ_ONLY_SUITES`.

### 3.3 Android

**Model** (`core/model/VirtualCard.kt`). `VirtualCard` carries `id`, `brand`,
`last4`, `expMonth`, `expYear`, `status`, `currency`, `dailyLimit`, `createdAt` —
and nothing else. `dailyLimit` is a decimal *string* because it is a fiat amount
and binary floating point cannot represent money exactly; a rounding error in a
spend limit is a compliance problem, not a cosmetic one. `maskedNumber` renders
`•••• 4242`, or a fully neutral `•••• ••••` when the issuer supplied no digits —
it never invents four digits to look complete. `expiryLabel` returns `null` for a
missing or impossible month rather than rendering `13/29`. `brandLabel` falls back
to "Virtual card". `VirtualCardStatus` maps unknown server values to `UNKNOWN`
instead of crashing, and `isTerminal` marks `CANCELLED` and `FAILED`.

`WalletClientFlags` is the deserialised `wallet_client_flags()` row, defaulting
every field to `false`. `WalletClientFlags.DISABLED` is the value used before the
server has answered. `VirtualCardAvailability` carries `enabled`, `reason`,
`message` and `kycSource`; `UNAVAILABLE` is the fail-closed default and it comes
with the reason code `VIRTUAL_CARD_DISABLED` and a sentence, so the screen has
something true to say even when the backend is unreachable.

**Network** (`core/network/dto/VirtualCardRow.kt`, `SupabaseRestApi`). Row DTOs
map to domain types through public `toDomain()` functions; the status and interest
status mappers are top-level internal functions rather than companion factories so
an unknown wire value has one obvious place to be handled. `SupabaseRestApi` gains
`getWalletClientFlags()`, `getVirtualCards(userId)`, `requestVirtualCard(userId)`,
`getCardInterest(userId)` and `registerCardInterest(userId, note)`, plus a private
`ResponseException.refusalBody()` that extracts a structured refusal so a
`VIRTUAL_CARD_DISABLED` response is understood as an answer rather than a crash.

**Repository** (`core/data/repository/VirtualCardRepository.kt`). The interface
exposes five `StateFlow`s — `flags`, `cards`, `availability`, `interest`, `busy` —
and four operations: `refresh()`, `requestCard()`, `joinWaitlist(note)`, `card(id)`.
Every state starts at its fail-closed value, so an unreachable backend can never
make the UI offer a card that does not exist.

Two details are worth calling out. First, `availabilityFor(flags, cards)` returns
enabled when the user holds a card **regardless of the flag**, because the flag
gates *new issuance*, not an instrument the user already has; a user whose card
was issued during a pilot must not lose sight of it when the programme flag is
switched off. Second, every network call captures an `accountEpoch` and re-checks
it before writing state, so a response that arrives after a sign-out or an account
switch is discarded rather than applied to the wrong user. `joinWaitlist` fails
with `AppError.Server(503, ...)` when the server answers without confirming the
row.

**UI** (`feature/wallet`). `VirtualCardViewModel` merges the repository flows into
a single `ScreenState<VirtualCardUi>` and deliberately refuses to publish a
"loaded, nothing here" state while the flows are still emitting their fail-closed
defaults. A refusal from `requestCard()` is stored as content with the server's
reason and message, not as an error. A failed refresh keeps whatever was already
on screen and adds a banner rather than blanking the page.

`VirtualCardScreen` has three server-driven states: a card is held, the programme
is open, or it is not available (in which case the waitlist is offered).
`VirtualCardDetailScreen` shows display metadata only, in a "Card facts" card, and
states in words that GaGa does not store the card number. `WalletScreen` renders a
Cards section whose subtitle and body are derived from real state — "1 card",
"Available", "Not available yet", or "Couldn't check" when the refresh failed —
and the setup checklist uses `hasCard = cards.isNotEmpty()` and
`cardAvailable = cardAvailability.enabled` instead of a constant. The top-up
button calls `requestTopUp()`, which reports that top-ups are not enabled rather
than opening a fake purchase sheet.

`WalletActivityFilter` is shared by `WalletScreen` and `WalletActivityScreen`, so
the two screens cannot drift into classifying the same ledger row differently.
`SENT` covers `SENT` and `SPEND`; `RECEIVED` covers `RECEIVED`, `TOPUP`, `REWARD`
and `REFUND`; `ALL` is a no-op. Search matches counterparty, note, amount and id,
and also matches the rendered title, so typing "Sent to Alice" finds what the user
is looking at.

### 3.4 The parity gate

`android-native/ci/check_wallet_flag_parity.py` reads the SQL migrations and the
Kotlin mirror and fails when they disagree. Specifically it fails if any flag is
seeded `true`, if any `WalletFeatureFlags` constant is `true`, if any
`WalletClientFlags` constructor default is `true`, if a seeded flag has no model
field, or if a seeded value and its Kotlin constant differ. Its tests live in
`android-native/ci/test_wallet_flag_parity.py`. It is enforced by
`android-native/ci/verify_release_privacy.py`, the source scan that
`.github/workflows/release-privacy.yml` runs on every push and pull request,
which reports its findings as `Wallet flag parity: ...`. That is the same route
the Settings Truth, Play Integrity pin and certificate pin guards already take,
and it means the gate cannot be skipped by a change that touches only Kotlin.

This gate exists because a mirror that disagrees with the server is a lie with a
long tail: the UI says "get a card", the user taps it, and the Edge Function
answers `VIRTUAL_CARD_DISABLED`. Worse, a mirror that is `true` while the server
is `false` trains people to believe the feature exists. The Kotlin side of the
same rule is `WalletFeatureFlagsTest`, which asserts the constants are off and
agree with `WalletClientFlags`'s defaults.

---

## 4. What is deliberately missing

- No issuer SDK, no BIN, no tokenisation keys.
- No KYC provider integration. `VIRTUAL_CARD_KYC_SOURCE` is unset, so the
  function answers `KYC_SOURCE_NOT_CONFIGURED` rather than pretending a check
  happened.
- No card funding path. `virtual_card_funding` is off and there is no client
  write path to any balance.
- No card spend authorisation logic. Authorisation is an issuer-side decision; a
  shadow implementation in our code would eventually disagree with the issuer and
  the disagreement would be discovered by a declined transaction at a till.
- No card freeze/unfreeze control. Freezing is a state transition the issuer owns;
  adding a client button before the issuer API exists would be a control that does
  nothing.
- No physical card support.
- No "add money to card" button anywhere, because there is no funding path behind
  it.

---

## 5. How to turn it on

Turning the flags on is the *last* step, not the first. The order is:

1. Contract signed; BIN and programme id issued.
2. KYC/KYB provider integrated and tested against sandbox identities, and
   `VIRTUAL_CARD_KYC_SOURCE` set to the provider's identifier in the function
   environment.
3. Webhook endpoint deployed with `VIRTUAL_CARD_WEBHOOK_SECRET` set (the function
   refuses to verify without it).
4. `virtual_card_events` receiving sandbox events; replay protection exercised
   with a duplicated `provider_event_id`.
5. Ledger movements (`card_funding`, `card_spend`, `card_refund`) reconciled
   against the issuer's sandbox statement to the cent.
6. Support runbook written and staffed; the waitlist in `virtual_card_interest`
   worked through.
7. Only then: set `virtual_card = true`, and later `virtual_card_funding = true`,
   and flip the matching `WalletFeatureFlags` constants in the same release — with
   `check_wallet_flag_parity.py` passing, which means the change was made on both
   sides deliberately.

Each step is independently reversible, and the flags are separate so that "card
exists" and "card can hold money" can be rolled out at different times.

---

## 6. Honest current state

- A user opening the Wallet screen today sees a Cards section that says cards are
  not available yet, with the server's own sentence, and an offer to join a
  waitlist that really stores the request.
- The Edge Function returns `503 VIRTUAL_CARD_DISABLED` for any user request and
  `KYC_SOURCE_NOT_CONFIGURED` if it is ever asked to decide issuance.
- No card row can exist in production because no issuer is configured and no
  client can write one.
- The waitlist is the only thing a user can actually create, and it is one row
  per user, insert-only, `waiting`-only.
- The tests prove the rails behave. They do not prove a card programme works,
  because there is no card programme.
