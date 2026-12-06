# Virtual Card — status, gates and safety rails

**Status: not available. Both feature flags are OFF. No card is issued and no
money moves.**

This document exists so that the answer to "can I get a virtual card?" is
written down in the repository rather than implied by a screen. It describes
what has been built (storage and safety rails), what has deliberately *not*
been built (any issuer integration), and what has to be true before the flags
may be turned on.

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
why the flags are off.

---

## 2. What has been built

The repository now contains the parts that are safe to build *before* a partner
exists, because they are the parts that must be correct on the day a partner
does exist.

### 2.1 Database (`supabase/migrations/20261204000100_virtual_card.sql`)

- `virtual_cards` — **display metadata only**: issuer card id, issuer, brand,
  last four digits, expiry month/year, status, currency, daily limit. There is
  a `CHECK (last4 ~ '^[0-9]{4}$')` constraint and a unique
  `(issuer, issuer_card_id)` constraint. There is deliberately **no column for
  a PAN, CVV or full expiry**.
- `virtual_card_events` — the issuer webhook inbox, with
  `unique (issuer, provider_event_id)` so a replayed webhook cannot double-apply.
- Row-level security: a user may `select` their own card row; **all client
  writes are revoked**. Only the service role writes.
- The wallet ledger type check is extended with `card_funding`, `card_spend`
  and `card_refund` so that card movements land in the same append-only
  `wallet_transactions` ledger as every other balance change, rather than in a
  parallel table with its own arithmetic.
- Flags `virtual_card` and `virtual_card_funding` are seeded as `false`.

### 2.2 Edge Function (`supabase/functions/virtual-card/`)

- `card.mjs` — pure, testable logic:
  - `verifySignature` — Stripe-style `t=...,v1=...` HMAC over
    `${timestamp}.${rawBody}`, constant-time comparison, 300-second tolerance,
    rejection of duplicate conflicting signature keys.
  - `assertNoCardData` — recursively rejects any payload containing `pan`,
    `cvv`, `number`, `card_number`, etc. If an issuer ever sends card data, we
    fail the webhook rather than store it.
  - `toStoredCard` / `toPublicCard` — explicit whitelists, so a new issuer field
    cannot silently leak into storage or into the client response.
  - `decideIssuance` — fails closed in a fixed order:
    `VIRTUAL_CARD_DISABLED` → `VIRTUAL_CARD_FUNDING_DISABLED` → `KYC_REQUIRED`.
- `index.ts` — the Deno entry point. The user path returns `503
  VIRTUAL_CARD_DISABLED` while the flag is off, and returns
  `ISSUER_NOT_CONFIGURED` rather than fabricating a card when no issuer is
  wired. The webhook path verifies the signature *before* touching the
  database, then inserts first and lets the unique constraint handle replays.
- `tests/card.test.mjs` — 14 tests covering signature verification, tampering,
  replay windows, malformed events, card-data rejection, whitelisting and
  fail-closed issuance. Run with `node --test
  supabase/functions/virtual-card/tests/card.test.mjs`.

### 2.3 Android

- `WalletFeatureFlags.VIRTUAL_CARD` and `VIRTUAL_CARD_FUNDING` are `false` in
  `feature/wallet`. These are a *mirror* of the server flags, not the source of
  truth; the server re-checks before acting.
- The Wallet screen renders a "Virtual card — Soon" card that states plainly
  that no card is issued and no money moves. There is no fake application flow,
  no placeholder card number and no disabled-but-tappable button that pretends
  to work.

---

## 3. What is deliberately missing

- No issuer SDK, no BIN, no tokenisation keys.
- No KYC provider integration.
- No card funding path. `virtual_card_funding` is off and there is no client
  write path to any balance.
- No card spend authorisation logic. Authorisation is an issuer-side decision;
  we have not written a shadow implementation that would disagree with it.
- No physical card support.

---

## 4. How to turn it on

Turning the flags on is the *last* step, not the first. The order is:

1. Contract signed; BIN and programme id issued.
2. KYC/KYB provider integrated and tested against sandbox identities.
3. Webhook endpoint deployed with `VIRTUAL_CARD_WEBHOOK_SECRET` set in the
   function environment (the function refuses to verify without it).
4. `virtual_card_events` receiving sandbox events; replay protection exercised
   with a duplicated `provider_event_id`.
5. Ledger movements (`card_funding`, `card_spend`, `card_refund`) reconciled
   against the issuer's sandbox statement to the cent.
6. Support runbook written and staffed.
7. Only then: set `virtual_card = true`, and later `virtual_card_funding =
   true`, and flip the matching `WalletFeatureFlags` constants in the same
   release.

Each step is independently reversible, and the flags are separate so that
"card exists" and "card can hold money" can be rolled out at different times.

---

## 5. Honest current state

- A user opening the Wallet screen today sees a "Soon" card and a sentence
  explaining why.
- The Edge Function returns `503 VIRTUAL_CARD_DISABLED` for any user request.
- No card row can exist in production because no issuer is configured and no
  client can write one.
- The tests prove the rails behave; they do not prove a card programme works,
  because there is no card programme.
