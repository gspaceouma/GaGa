# GaGa 2.14.0 — Wallet, virtual card, and production release

Branch: `release/2.14.0-virtual-card`
Base: `main` at `44c4145`
Target version: **2.14.0, versionCode 94**

This document records what changed in the 2.14.0 slice, why each change was made,
what was deliberately *not* built, and what evidence exists that the change works.
Every number below was produced by a command in this session against the working
tree; nothing is estimated. Where a claim could not be verified in this
environment, the document says so instead of asserting it.

---

## 1. Why this release exists

The 2.13.0 review left one honest gap in the wallet: the client had no way to ask
the server which money features were live. `public.wallet_feature_flags` is
`revoke all` for `anon` and `authenticated` — correctly, because a flag table with
a kill-switch reason and an internal owner column is not something a client should
read — so the Android app was reduced to a hardcoded constant in
`WalletFeatureFlags`. A constant in an APK cannot be updated without a release, it
drifts from the database the moment someone flips a flag, and when it drifts the
app tells the user something untrue.

At the same time the Wallet screen advertised a virtual card with a static "Soon"
badge. That badge was accurate but useless: it could not distinguish "no card
programme exists" from "a card programme exists and you are not eligible yet",
and it offered no way for a user to express interest. A "notify me" button that
stores nothing is a lie, so there was no button either.

2.14.0 closes both gaps without turning anything on. The client can now *ask* the
server what is live; the answer is a fixed four-boolean shape that cannot leak a
future column; the user can join a waitlist that really stores the request; and
the card screen renders whatever the server says, including "not available", in
the server's own words. No flag is enabled, no card is issued, and no money moves.

---

## 2. What changed, by layer

### 2.1 Backend — one migration, three additions

`supabase/migrations/20261204000400_wallet_client_flags.sql` (173 lines) adds:

`wallet_client_flags()`, a `stable security definer` SQL function returning
exactly `(virtual_card, virtual_card_funding, coin_top_up, real_money_p2p)`. The
fixed return type is the security control: `returns table (...)` is pinned at
creation time, so a column added to `wallet_feature_flags` in a later migration
cannot appear in this function's output without an explicit `create or replace`.
Each column is `coalesce((select enabled ... where flag = '...'), false)`, so a
missing row reads as off rather than as an error or as null. Execute is revoked
from `public` and `anon` and granted to `authenticated` and `service_role`.

`virtual_cards_for_me()`, a `stable security definer` projection returning
`(id, brand, last4, exp_month, exp_year, status, currency, daily_limit,
created_at)` for `c.user_id = auth.uid()`, newest first. The RLS policy on
`virtual_cards` already allowed a user to select their own row, but a table read
returns every column; this function means a sensitive column added later cannot
reach the app without a deliberate change here. `user_id`, `issuer` and
`issuer_card_id` are deliberately absent from the projection.

`virtual_card_interest`, the waitlist. `user_id uuid primary key` (one row per
user, so pressing the button twice is idempotent), `note text check (note is null
or char_length(note) <= 280)`, `status text not null default 'waiting' check
(status in ('waiting','invited','declined','converted'))`, plus `created_at` and
`updated_at`. RLS is enabled with exactly two policies: `select` own row, and
`insert` own row with `with check (auth.uid() = user_id and status = 'waiting')`.
There is no update policy and no delete policy, so a client cannot promote itself
to `invited` and cannot erase its request; both are service-role actions.
`revoke all` followed by `grant select, insert` is explicit rather than relying on
schema defaults. A `virtual_card_interest_touch()` trigger maintains `updated_at`.

The migration also inserts `('coin_top_up', false)` into `wallet_feature_flags`.
The Android constant already existed; the row makes the server answer and the
client constant describe the same thing instead of one of them being absent.

### 2.2 Backend — Edge Function hardening

`supabase/functions/virtual-card/card.mjs` gained `REASON_MESSAGES`,
`describeReason`, `INTEREST_NOTE_MAX`, `normaliseInterestNote` and
`toPublicInterest`, and `decideIssuance` was extended to a four-gate ordered
decision: `VIRTUAL_CARD_DISABLED` → `VIRTUAL_CARD_FUNDING_DISABLED` →
`KYC_SOURCE_NOT_CONFIGURED` → `KYC_REQUIRED`. The order is the order in which a
user would have to satisfy the gates, so the first refusal is the most actionable
one. `describeReason` returns `null` for an unknown code rather than inventing
copy.

`normaliseInterestNote` trims, treats a blank note as absent, and **rejects** a
note longer than 280 characters with `NOTE_TOO_LONG`. It does not truncate.
Silently cutting a user's message and then confirming success is exactly the class
of dishonesty this module exists to prevent, and the 280 limit matches the SQL
`CHECK` so the two cannot disagree.

`supabase/functions/virtual-card/index.ts` was rewritten around an explicit
router: method check → configuration check → `/webhook` → `verifyUser` →
`/interest` → user path. The webhook is reached before authentication because it
authenticates with an HMAC rather than a JWT; every other path requires a verified
user. `VIRTUAL_CARD_KYC_SOURCE` must equal `"issuer"` for KYC to count as wired at
all — an empty or unrecognised value yields `KYC_SOURCE_NOT_CONFIGURED` instead of
optimistically assuming verification exists. `/interest` answers `409
VIRTUAL_CARD_AVAILABLE` when a card can simply be requested, `422` for a bad note,
and `503 INTEREST_STORE_UNAVAILABLE` when the store cannot be reached. The user
path returns `503 VIRTUAL_CARD_DISABLED` while the flag is off and reads cards
through `rpc/virtual_cards_for_me` with the caller's own JWT.

`supabase/functions/virtual-card/tests/card.test.mjs` grew from 14 to **17 tests**,
all passing (`node --test`, 17 pass / 0 fail).

### 2.3 Backend — SQL contract suite

`supabase/tests/wallet_virtual_card_contract.sql` (182 lines) is a read-only
suite that asserts the shape rather than the behaviour: both functions exist and
are `prosecdef`; their return columns are exactly the documented lists; `anon`
cannot execute either; the projection contains none of `pan`, `cvv`, `cvc`,
`card_number`, `issuer_card_id`, `issuer`, `user_id`; `virtual_card_interest` has
RLS enabled with exactly two policies; and `authenticated` cannot select
`wallet_feature_flags`. It is registered in `supabase/tests/run.sh` and in
`android-native/ci/test_supabase_sql_suites.py`'s `READ_ONLY_SUITES`, so the CI
guard that forbids writes in read-only suites covers it automatically.

### 2.4 Android — model

`core/model/VirtualCard.kt` (198 lines, new) defines `VirtualCard`,
`VirtualCardStatus`, `WalletClientFlags`, `VirtualCardInterest`,
`VirtualCardInterestStatus`, `VirtualCardAvailability`, `VirtualCardSnapshot` and
`VirtualCardInterestResult`.

The model has no field for a PAN, CVV, full expiry or issuer card id. That is the
PCI stance expressed as a type: there is nowhere to put the data, so no code path
can obtain it. `dailyLimit` is a decimal **string** because it is a fiat amount
and binary floating point cannot represent money exactly. `maskedNumber` renders
`•••• 4242`, or a fully neutral `•••• ••••` when `last4` is absent or not four
characters — it never pads or invents digits to look complete. `expiryLabel`
returns `null` for a missing or out-of-range month rather than rendering `13/29`.
`VirtualCardStatus` maps unknown wire values to `UNKNOWN` instead of throwing, and
`isTerminal` marks `CANCELLED` and `FAILED`.

`WalletClientFlags` defaults every field to `false` and exposes `DISABLED`.
`VirtualCardAvailability.UNAVAILABLE` is the fail-closed default and it carries
both a reason code (`VIRTUAL_CARD_DISABLED`) and a sentence, so the screen has
something true to render even when the backend is unreachable.

`VirtualCardSnapshot` lives in `core/model` rather than `core/network` so the UI
never depends on a network DTO.

### 2.5 Android — network

`core/network/dto/VirtualCardRow.kt` (160 lines, new) holds the row DTOs and
public `toDomain()` mappers. The two enum mappers are top-level internal
functions rather than companion factories, so an unknown wire value has exactly
one place to be handled.

`SupabaseRestApi` gained `getWalletClientFlags()`, `getVirtualCards(userId)`,
`requestVirtualCard(userId)`, `getCardInterest(userId)`,
`registerCardInterest(userId, note)` and a private
`ResponseException.refusalBody()`. The last one is what lets a
`VIRTUAL_CARD_DISABLED` response be understood as a structured answer instead of a
crash: a refusal is a successful round trip carrying a reason, and the client must
not turn it into an error screen.

### 2.6 Android — repository

`core/data/repository/VirtualCardRepository.kt` (221 lines, new) exposes five
`StateFlow`s (`flags`, `cards`, `availability`, `interest`, `busy`) and four
operations (`refresh`, `requestCard`, `joinWaitlist`, `card`). Every state starts
at its fail-closed value.

Three decisions in this file are worth recording.

`availabilityFor(flags, cards)` returns enabled when the user holds a card
**regardless of the flag**. The flag gates *new issuance*, not an instrument the
user already has; a pilot cardholder must not lose sight of their card because the
programme flag was switched off.

Every network call captures an `accountEpoch` and re-checks it before writing
state, so a response that arrives after a sign-out or an account switch is
discarded rather than applied to the wrong user. The epoch is also bumped by a
`sessionFlow` collector in `init`, which resets all five flows — a different
account must never inherit the previous account's card, waitlist note or flags.

`joinWaitlist` converts a `recorded: false` response into
`AppError.Server(503, "We could not save your request. Please try again.")`. The
function only sets `recorded` after the insert committed, so a response without it
means the write did not land, and the repository refuses to tell the user
otherwise.

### 2.7 Android — UI

`WalletActivityFilter.kt` (128 lines, new) is shared by `WalletScreen` and
`WalletActivityScreen`, so the two screens cannot drift into classifying the same
ledger row differently. `SENT` covers `SENT` and `SPEND`; `RECEIVED` covers
`RECEIVED`, `TOPUP`, `REWARD` and `REFUND`; `ALL` is a no-op. Search matches
counterparty, note, amount and id, and also matches the rendered title, so typing
"Sent to Alice" finds what the user is looking at. `activityTitle` never invents a
name for a counterparty it does not have.

`VirtualCardViewModel.kt` (225 lines, new) merges the repository flows into a
single `ScreenState<VirtualCardUi>`. It deliberately refuses to publish a "loaded,
nothing here" state while the flows are still emitting their fail-closed
defaults — otherwise the first frame would claim cards are unavailable before the
server had answered. A refusal from `requestCard()` is stored as content carrying
the server's reason and message, not as an error. A failed refresh keeps whatever
was already on screen and adds a banner rather than blanking the page.

`VirtualCardScreen.kt` (326 lines, new) has three server-driven states: a card is
held, the programme is open, or it is not available — in which case the waitlist is
offered. `VirtualCardDetailScreen.kt` (243 lines, new) shows display metadata only
in a "Card facts" section and states in words that GaGa does not store the card
number. `formatIssuedAt` uses `java.time` (available at `minSdk 26` without
desugaring) and falls back to "Not provided" rather than rendering epoch
milliseconds at a human.

`WalletNavigation.kt` gained `CARDS = "wallet/cards"`, `CARD_DETAIL =
"wallet/cards/{cardId}"` and `cardDetail(cardId)`, with the detail route reading
`ARG_CARD_ID` from the `NavBackStackEntry` arguments.

`WalletScreen.kt` gained a server-driven Cards section replacing the static
"Soon" block. Its subtitle is derived from real state — "1 card", "N cards",
"Available", "Not available yet", or "Couldn't check" when the refresh failed —
and its body branches between held cards, a load failure, an open programme, and a
closed one. The setup checklist now uses `hasCard = cards.isNotEmpty()` and
`cardAvailable = cardAvailability.enabled` instead of constants. The top-up button
calls `requestTopUp()`, which reports that top-ups are not enabled rather than
opening a fake purchase sheet; `topUp(amount)` is retained as a deprecated-shaped
alias so existing call sites still compile, but it routes to the same honest
report. The activity chips iterate `WalletActivityFilter.options`, and the
load-more guard only fires when the filter is `ALL` and the query is blank —
paging through a filtered list would otherwise append rows the filter has to
discard.

`WalletViewModel.kt` now takes `VirtualCardRepository` and exposes `cards`,
`cardAvailability` and `cardStateLoaded`. `loadCards()` is silent on failure: the
wallet must stay usable when the card endpoint is down, and `cardStateLoaded`
exists precisely so the Cards section can say "Couldn't check" instead of
presenting the fail-closed default as a server answer.

---

## 3. Tests

| Suite | Count | Result |
| --- | --- | --- |
| `android-native/ci` python tests | 215 | pass |
| `supabase/functions/virtual-card` node tests | 17 | pass |
| `hosting/tests` pytest | 52 | pass |
| `firebase/tests` python tests | 7 | pass |

New Kotlin unit tests (three files, 779 lines):

`WalletActivityFilterTest.kt` (217 lines) covers the enum's labels and order,
`fromLabel` round-trip and its fallbacks, per-type classification, the
disjointness of incoming and outgoing, `ALL` as a no-op, filter application,
search by counterparty / note / amount / id, search matching the *rendered* labels
(`"Sent to Alice"`), composition of filter and query, blank-query handling, empty
input, `activityTitle` never inventing a name, and `activityText` containing title,
amount and id.

`VirtualCardViewModelTest.kt` (484 lines) covers a successful load with no card
(`waitlistOnly`), a held card shown while the flag is off (`canRequest == false`),
an open programme with no card (`canRequest`), a failed first load becoming an
`Error` rather than an empty screen, an offline first load becoming `Offline`, a
failed refresh keeping content and adding a banner, a refusal rendered verbatim
with `reason == "KYC_REQUIRED"` and *not* becoming an error, a successful request
announcing the card, a failed request reported as a failure, no repeat while
`busy`, waitlist success, already-registered wording, a failed waitlist write
leaving `interest == null` with a failure message, `consumeMessage()` clearing the
banner, `card(id)` resolving only held cards, and the display-model guards
(`maskedNumber`, `expiryLabel`, `brandLabel`, `isUsable`, `isTerminal`) with null,
short and impossible inputs.

`WalletFeatureFlagsTest.kt` (78 lines) asserts every mirror constant is `false`,
that the mirror agrees with `WalletClientFlags`'s defaults, that `DISABLED` equals
the no-argument constructor, that `VirtualCardAvailability.UNAVAILABLE` fails
closed *with* a reason code and a non-blank message, and that the shared default
cannot be mutated by a copy.

### 3.1 A new gate: flag parity

`android-native/ci/check_wallet_flag_parity.py` (173 lines) reads the SQL
migrations and the Kotlin mirror and fails when they disagree. It fails if a flag
is seeded `true`, if a `WalletFeatureFlags` constant is `true`, if a
`WalletClientFlags` default is `true`, if a seeded flag has no model field, or if a
seeded value and its Kotlin constant differ. `test_wallet_flag_parity.py` (135
lines, 11 tests) exercises the parser (including the multi-row `values` form), each
failure mode, and the CLI exit code, and it also asserts that the real repository
tree is in parity.

This is the gate the 2.13.0 gap needed. A mirror that is `true` while the server is
`false` trains users to believe a feature exists; a mirror that is `false` while the
server is `true` hides a feature that was deliberately launched. Either direction is
a bug, and neither is visible in a code review of one file.

The gate is enforced through `android-native/ci/verify_release_privacy.py`, which
`release-privacy.yml` runs on every push and pull request, and which reports its
findings as `Wallet flag parity: ...` alongside the Settings Truth, Play Integrity
pin and certificate pin guards. That route was chosen over a dedicated workflow
step deliberately: `android-repair.yml` only triggers on paths under
`android-native/**`, `supabase/**` and the rules files, so a flag change that
touched only `supabase/migrations/**` and not the Kotlin mirror would still be
caught here, and a Kotlin-only change cannot bypass it either. The trade-off is
that the failure appears in the privacy job's log rather than in the Android job.

---

## 4. What was deliberately not built

No issuer SDK, no BIN, no tokenisation keys. No KYC provider integration. No card
funding path. No spend-authorisation logic — authorisation is an issuer-side
decision and a shadow implementation would eventually disagree with the issuer,
with the disagreement discovered by a declined transaction at a till. No
freeze/unfreeze control, because freezing is a state transition the issuer owns and
a button before the API exists is a control that does nothing. No physical card. No
"add money to card" affordance anywhere, because there is no funding path behind
it.

The card screen also does not offer a retry-with-different-parameters flow, because
there are no parameters: issuance is a server decision based on flags and KYC, and
letting the user retype something would imply their input was the obstacle.

---

## 5. Verification performed in this environment

Run and passing:

```
python3 -m unittest discover -s android-native/ci -p 'test_*.py'     # 215 tests
node --test supabase/functions/virtual-card/tests/card.test.mjs      # 17 tests
python3 -m pytest hosting/tests -q                                  # 52 tests
python3 -m unittest discover -s firebase/tests -p 'test_*.py'       # 7 tests
python3 android-native/ci/check_wallet_flag_parity.py               # OK
```

**Not verified in this environment:** the Kotlin sources were not compiled. This
sandbox has no JDK, no Android SDK and no Gradle distribution, so `./gradlew
:feature:wallet:testDebugUnitTest` cannot run here. The Kotlin was written against
the actual signatures in the tree (each model, repository and `ScreenState`
signature was read before use), and the three new test files were checked for
import and symbol correctness by inspection, but the authoritative check is the
`android-repair.yml` job, which does have the toolchain. Treat the Kotlin compile
as **unconfirmed until CI is green**, and do not merge on the strength of this
document alone.

Also not run here: `supabase/tests/run.sh`, which needs a live Postgres with the
Supabase roles and `auth.uid()`. The SQL suite is registered and will run in
whatever environment normally runs that script.

---

## 6. Risk assessment

The change is additive and every new surface fails closed. The migration creates
one table, two functions and one flag row; it drops nothing and alters no existing
column. The Edge Function's new paths are reachable only with a verified user JWT
(or, for the webhook, a valid HMAC), and the user path still returns `503` while
the flag is off. The Android changes add screens and a section; the one behavioural
change to an existing flow is that the top-up button now reports "not enabled"
instead of opening a sheet, which is a correction rather than a regression —
`coin_top_up` was never on.

The largest residual risk is the unverified Kotlin compile described in §5. The
second largest is that `WalletScreen.kt` grew substantially (961 insertions across
13 modified files in total), and a large Compose file is where a stray unused
import or a mis-ordered modifier hides. Both are caught by the CI job, not by this
review.

---

## 7. Release state

Version strings are bumped to **2.14.0 / versionCode 94** across the app module,
the changelog, the README, the Play console kit and the CI scripts, and the
version-consistency test enforces that they agree. The flags remain `false` in
`public.wallet_feature_flags`, in `WalletFeatureFlags`, and in
`WalletClientFlags`'s defaults, and `check_wallet_flag_parity.py` proves all three
agree.

Nothing in this release changes what a user can do with money. It changes what the
app is willing to *claim* about money, which is the part that was wrong.
