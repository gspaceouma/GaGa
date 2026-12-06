# GaGa Android ZIP Review — Implementation Backlog

**Source archive:** `gaga_8je2x5.zip` (697 entries)  
**Repository baseline:** `omarouma/GaGa`, `main`  
**Review date:** 2026-12-04  
**Scope:** consolidate archive improvements and compare them with the current repository. This document is an implementation backlog, not a declaration that the features are complete.

## Audit result

The current repository already contains a meaningful native wallet foundation: server-authoritative wallet balance, append-only `wallet_transactions` history, transfer request persistence, activity pagination, external watch-wallet UI, and wallet tests. Settings also have persisted preferences and server-backed privacy/discovery controls. These existing implementations must be extended, not replaced.

The archive adds important wallet/card specifications and a Settings Truth discipline. The current `main` tree audit did not find the archive's `docs/VIRTUAL_CARD.md`, `docs/SETTINGS_TRUTH.md`, or `android-native/ci/check_settings_truth.py`; no virtual-card issuer implementation or virtual-card migration was found in the current `main` tree. Treat these as missing from the inspected branch unless a later branch or unindexed path proves otherwise.

## Implementation status — `feat/p0-settings-truth-wallet-hardening`

This section records what the branch actually contains, so the backlog above
stays a plan rather than a claim. Nothing here is deployed, and no feature flag
has been flipped.

**Done on the branch, verified locally**

- **SET-01 Settings Truth.** `core/data/.../preferences/SettingsEffects.kt`
  registers 109 keys with an explicit `LIVE` / `PLANNED` status; 8 are LIVE.
  `android-native/ci/check_settings_truth.py` fails the build on an
  unregistered key, a preference row without its `key = "<key>"` argument, a
  LIVE key with no production consumer, a fake `ActionRow { vm.clearValue() }`
  switch, or a missing `SettingsEffects.isLive(key)` guard. It is invoked from
  `ci/verify_release_privacy.py`, the source scan that the existing
  `release-privacy` workflow already runs on every push and pull request, and
  `ci/test_settings_truth.py` adds 8 passing unit tests.
  `docs/SETTINGS_TRUTH.md` documents the discipline and the LIVE inventory.
- **SET-02 App Lock.** `AppLockPolicy` + `AppLockTimeout`
  (immediately / 30s / 1m / 5m) with 6 passing JUnit tests. The gate uses
  `SystemClock.elapsedRealtime()` and fails closed on a missing timestamp or a
  negative delta (reboot / clock rollback). Settings exposes "Lock after" and
  "Hide preview in Recents" (the latter honest about being Android 13+ only).
  `SensitiveScreenEffect` applies `FLAG_SECURE`, and is wired into the QR
  screen because a QR payload is a replayable account identifier.
- **WLT-02 Virtual card — rails only.** Migration
  `20261204000100_virtual_card.sql` adds display-metadata-only `virtual_cards`,
  a replay-protected `virtual_card_events` inbox, RLS select-own with client
  writes revoked, ledger types `card_funding` / `card_spend` / `card_refund`,
  and seeds `virtual_card` and `virtual_card_funding` as **false**. Edge
  Function `supabase/functions/virtual-card/` verifies Stripe-style webhook
  signatures, rejects any payload containing card data, whitelists stored and
  public fields, and fails closed on issuance. 14 Node tests pass. The Wallet
  screen shows an honest "Virtual card — Soon" card; there is no fake flow.
  `docs/VIRTUAL_CARD.md` lists the issuer, KYC, PCI, licensing and support
  gates that are still unmet.
- **WLT-01 / WLT-03 wallet hardening.** Migration
  `20261204000200_wallet_idempotency_payload_binding.sql` adds a trigger that
  rejects reuse of an idempotency key with a different payload, rewrites
  `create_topup_intent` under an advisory lock with explicit conflict
  detection, and requires a non-empty provider transaction id in
  `credit_wallet_from_settlement`. `20261204000300_wallet_housekeeping.sql`
  adds `expire_stale_topup_intents` (service-role only, refuses windows under
  one hour, `for update skip locked`) and supporting indexes. The wallet quick
  action is now labelled "Top up" (PR #207) and still reports honestly that
  coin funding is unavailable.

- **Release artifacts verified and published.** `ci/verify_artifact_signature.py`
  verifies the shipped bytes with no JDK: it parses the APK Signing Block and
  checks both v3 and v2 against the chunked 1 MiB digest, including the EOCD
  central-directory-offset rewrite the spec requires; for the AAB it walks the
  v1 PKCS#7 over all 714 manifest entries. Both artifacts verify against the
  pinned certificate `89194484…5b40`, independently agreeing with the
  checked-in `apksigner` output. The 2.9.0 APK and AAB are published at
  `releases/tag/android-2.9.0` and `releases/tag/bundle-2.9.0`, and the live
  URLs were re-downloaded and hashed to confirm they serve those exact bytes.
  The update manifest previously advertised `gagachat.app/downloads/gaga-latest.apk`,
  a redirect still pointing at 2.8.24, so clients were offered a binary whose
  hash could never match; it now names immutable release URLs, and two
  regression tests forbid any mutable alias from returning.
- **Play Integrity verification (server side).** The repository had no Play
  Integrity integration at all. `supabase/functions/play-integrity/` now issues
  nonces and evaluates the twelve checks — package name, token age, clock skew,
  nonce match, licensing, `PLAY_RECOGNIZED`, certificate pin, version code,
  device integrity, device activity, Play Protect, app-access risk — with a
  stable reason code per failure. Nonces are consumed before the Google call so
  a replay cannot be amplified. `20261204000400_play_integrity.sql` adds
  RLS-locked, append-only challenge and verdict tables. 26 Node tests pass,
  including the Play Console sample below. `ci/check_integrity_pins.py` fails CI
  if the verifier's certificate pin, package name or minimum version code drifts
  from the keystore we sign with. **This is verification, not enforcement:** no
  Android client integration exists and the API is not enabled in the Cloud
  project, so nothing calls it yet.
- **Two long-failing instrumented tests fixed.** The location card ran 252dp
  against its own 220dp budget; the map preview is a thumbnail (tapping opens
  the full viewer), so it is now 80dp and the card is 212dp. `VideoReviewSheet`
  titled itself "Send video" while the send button said the same, making every
  matcher in `VideoReviewSheetTest` ambiguous; the title now reads "Review
  video" and the test asserts exactly one "Send video" node exists.

**Not done, and not claimed**

- Migrations are **not applied** to any Supabase project. The live migration
  history must be reconciled before they are.
- The Android code has **not been compiled** on this machine (no JDK or Android
  SDK); compile and unit-test verification is delegated to GitHub Actions.
- No physical-device QA: app lock, Recents preview, FLAG_SECURE, wallet states,
  calls, push and media remain untested on hardware.
- No issuer contract, KYC provider, BIN or sandbox integration exists, so the
  virtual card is not a feature, only a set of rails.
- Play Integrity is **not enforced**. The Android client is written and wired
  behind `PlayIntegrityPolicy` (all flags `false`), but enabling the API in the
  Cloud project, linking it to the Play listing, and choosing the per-feature
  rollout are still outstanding; `docs/PLAY_INTEGRITY.md` lists them.
- Play rollout and account-deletion end-to-end checks are untouched by this
  branch.

## P0 — Wallet and virtual card

### WLT-01 — Preserve and finish the existing GaGa Coins wallet
- Keep balance server-authoritative; clients never write balances directly.
- Keep `wallet_transactions` append-only and the only authoritative activity history.
- Preserve stable pagination, ID deduplication, and account-switch cache clearing.
- Keep pending top-up intents separate from settled credits; only a verified provider settlement may credit the ledger.
- Complete truthful loading, empty, offline, stale, error, retry and receipt states.
- Ensure top-up UI never claims success before settlement.
- Keep exact amount/precision validation and stable idempotency across retries.
- Verify counterparty enrichment is privacy-filtered and does not hide ledger rows when lookup fails.

### WLT-02 — Virtual debit card (not present in inspected main)
Archive design requirements:
- One virtual card per eligible user; card state/activity and masked details.
- Add funds from the GaGa USD record; freeze/unfreeze; secure reveal.
- Full PAN/expiry/CVV must be shown only in issuer-hosted secure card UI; never store or log it in GaGa.
- Require device screen-lock authentication before reveal, funding or unfreeze; protect sensitive screens from screenshots/caching.
- Server-side authenticated issuer actions: issue, fund, freeze, unfreeze, reveal.
- Verify issuer webhook signatures, event uniqueness and replay protection.
- Funding must use a server-side hold and atomic ledger operation. Timeout/5xx remains pending and retries with the same idempotency key; definitive rejection reverses the hold. Reusing a key with a different payload must fail.
- Never send an ambiguous zero spend limit if the issuer interprets zero as unlimited.
- Keep `virtual_card` and `virtual_card_funding` feature flags OFF until issuer, deployment, eligibility, KYC/sanctions, operational and jurisdiction gates pass.

Archive migration references: `20261204000100_virtual_card.sql`, `20261204000200_wallet_rpc_hardening.sql`, `20261204000300_wallet_housekeeping.sql`. These files were not found in the inspected `main` tree. Do not deploy them without reconciling the live Supabase migration history and schema first.

Archive-stated limits ($5–$500 per top-up, $1,000/day, $2,500 lifetime per card, one live card per user) are proposed policy values; product/compliance must confirm them before implementation.

Still required: issuer/program contract and supported-country confirmation, KYC/sanctions, authorization/settlement, card close/refunds, reconciliation, dispute/support operations and real issuer sandbox tests. Apple Pay/Google Pay and physical cards are future scope, not implied features.

### WLT-03 — Wallet ledger and transfer safety
- Maintain double-entry or equivalent balanced accounting for each asset before enabling new real-money rails.
- Track available and held funds separately; use exact integer minor units/decimal strings, never floating-point money arithmetic.
- Model operations as created, pending, authorized, settled, failed and reversed.
- Validate provider callbacks, signature, event uniqueness, replay, amount, currency and order identity.
- Use compensating ledger entries for reversals; never rewrite history.
- Require explicit confirmation of recipient, asset, network, amount, fees, total and quote expiry for any future external transfer.
- Add server-side limits, jurisdiction, KYC tier, velocity, session/device and step-up authentication checks.
- Keep withdrawal execution disabled until a real authorized payout provider exists.

### WLT-04 — Connected external wallets
- Keep watch addresses owner-private, network-specific and bounded (archive proposes max 10).
- Validate ownership/session on every RPC; provider calls are fixed/read-only and caller cannot choose arbitrary provider URLs, contracts or methods.
- Upstream failures must show unavailable, never a fabricated zero balance.
- Explain that watched addresses are public and saving an address does not prove ownership.
- External-wallet handoff must not be described as GaGa custody, signing or completed transfer.
- Token transfers, WalletConnect, TON signing, USD valuations and trading remain unimplemented until separately specified and tested.

### Financial safety boundary
Do not activate USDT/USDC trading or tradable/redeemable GaGa Coins for Bangladesh without jurisdiction-specific legal review and appropriately licensed providers. Keep internal app units clearly separate from real-money balances.

## P0 — Settings, privacy and security

### SET-01 — Settings Truth
- Each setting must be genuinely live or clearly marked **Soon**.
- A persisted preference is not “live” unless production code consumes it and changes behaviour.
- Maintain an explicit registry of live keys (archive references `SettingsEffects.kt`) and a CI guard (`android-native/ci/check_settings_truth.py`).
- Planned controls must not be interactive fake switches; always-on behaviour should be explained, not represented by a misleading toggle.
- The archive's Settings Truth document and CI guard were not found in inspected `main`.

### SET-02 — App Lock and sensitive-screen protection
- App Lock timeout options: immediately, 30 seconds, 1 minute, 5 minutes.
- Hide app previews in Android Recents when enabled.
- Screenshot protection for sensitive screens.
- Handle missing timestamps and clock rollback safely.
- Test failed/cancelled unlock, repeated failures, cooldown and optional sign-out policy.
- Preserve permitted active-call/PiP behaviour.
- Require Android device screen lock before sensitive card operations.
- Treat biometric-only or GaGa-specific PIN as a separate product decision.

### SET-03 — Privacy controls
- Verify Last Seen, profile visibility, discovery, message/call permissions and sharing audiences against backend enforcement.
- Keep email and private profile fields hidden unless authorized.
- Keep Blocked Users consistent across Privacy and Settings.
- Do not show online, encryption or security claims unless backed by live state.
- Verify block/report and privacy-filtered profile lookup end-to-end.

### SET-04 — Deferred settings (mark Soon until implemented)
AI assistant/summaries/suggested replies and data permissions; backup/restore; auto-translation and disappearing-message defaults; dashboard date/currency/density/default tab; device sync/conflict handling; network adaptive video/background sync/upload retry; People contact sync/sorting/invite policy; routines/focus/habits; SOS/check-ins/location sharing; saved-message/attachment search; spam/scam/link/unknown-caller protections; widgets and quick actions.

Each control requires a product spec, persisted preference, actual consumer behaviour, localization, tests and migration/default policy before becoming Live.

## P1 — App screens and product consistency

### APP-01 — Premium frontend and profile/wallet entry
- Continue the existing native Kotlin/Jetpack Compose architecture and shared `core/ui` design tokens.
- Preserve the GaGa identity and all working routes.
- Wallet remains a full route and must be discoverable from Profile and contextual chat payment actions.
- Keep external watch-only addresses distinct from custodial deposits/payment rails.
- Avoid Today UI and unsupported controls.
- PR #198 was closed as conflicting. Its still-relevant work was rebased onto 2.9.1 as PR #213 and is now merged into `main` (see `docs/CONSOLIDATION_2.9.1.md`).

### APP-02 — Chat and attachments
- Refine inbox/search/filter/unread/pinned states and conversation header.
- Preserve delivery/read, typing, reply/forward/edit/delete/reactions, media/file previews and voice-note behaviour.
- Preserve attachment preview, upload progress, retry/cancel and offline states.
- Only expose translation where a real service is integrated.

### APP-03 — Groups and communities
- Fix empty-list and refresh/error states.
- Validate group creation and prevent double submission.
- Enforce Owner/Admin/member permissions from backend data.
- Add announcements, polls, events, shared files, notes, tasks, communities and subgroups only with working backend support.

### APP-04 — Audio/video and multi-participant calls
- Complete incoming/outgoing/active/ended and call-history states.
- Preserve LiveKit controls and PiP.
- Add multi-participant layout/host controls only when supported end-to-end.
- Test weak-network reconnect, push delivery, background/OEM behaviour, Bluetooth and audio routing on physical Android devices.

### APP-05 — Design/accessibility
- Extend shared design tokens to wallet (archive notes wallet was excluded from one token pass).
- Light/dark/system themes; English/Bengali/Chinese.
- 48dp touch targets, WCAG AA contrast, TalkBack, keyboard navigation, 320/360/393dp layouts and 1.3x–2.0x font scaling.

## P1 — Backend, CI and release

- Run existing group validation and add/retain module tests for wallet, settings, app lock, groups and UI.
- Reconcile Supabase migration history/schema before any production migration; do not bulk-apply historical migrations.
- Audit RLS, session/ownership checks and privileged RPC grants.
- Keep service-role and issuer credentials server-side; rotate any exposed credentials.
- Verify account deletion across Supabase and any Firebase identities/mirrors before public release.
- Build debug and release APK/AAB in CI; verify package/version/target SDK and signing certificate.
- Keep Play upload signing separate from legacy direct-APK signing where certificates differ.
- Test fresh install, upgrade, account switching, push, calls, media, wallet and app lock on physical devices.
- A green compile or emulator run alone is not a production go decision.

## Repository comparison — current inspected main

**Present in source tree:**
- `WalletRepository.kt`, `WalletViewModel.kt`, `WalletScreen.kt`, `WalletActivityScreen.kt`, `SendCoinsScreen.kt`.
- Append-only wallet ledger model/API and transfer-request store.
- External watch-wallet screen/ViewModel and tests.
- Settings Center ViewModel/preferences/screens; selected privacy/discovery settings bridge to server-enforced policy.
- App Lock gate, blocked users, Security & Privacy hub.
- Shared theme and design-token checks.
- Existing wallet, settings and layout tests.

**Not found in inspected main tree (verify branch/ref before implementation):**
- `docs/VIRTUAL_CARD.md`.
- `docs/SETTINGS_TRUTH.md`.
- `android-native/ci/check_settings_truth.py`.
- Virtual-card issuer Edge Functions/tests and the three December 4 virtual-card/wallet-hardening migrations.
- A Settings Effects registry matching the archive's described guard.

**Important existing work / open PR:**
- PR #198 was closed; its useful subset landed as PR #213 (merged), with the visual workflow green before merge.
- Existing issues #151, #148, #147, #145, #142, #140, #135 and #133 cover release/security, account deletion, Firebase hybrid, Realtime, signing, notifications and whole-app polish. Avoid creating duplicates; update/reuse these where applicable.
- Existing wallet ledger documentation/code already establishes server-authoritative balances and append-only history; do not replace it with a second client-side wallet.

## CI findings on this branch — all three resolved

Running the full workflow on the branch surfaced three failures that already
existed on `main` at `ecf16d2`. All three are now fixed and the branch is green
on `privacy`, `render` and `build` (run 47287266459 / 47287266378 / 47287266423).

**1. `privacy` job — the release registry advertised a version that was not
being served.** `hosting/public/app-updates/android.json` claimed
`latestVersionName: 2.9.0` with the 2.9.0 APK checksum, but its
`channels.apk.url` was the mutable alias
`https://gagachat.app/downloads/gaga-latest.apk`. That alias resolved to the
**2.8.24** object, so the registry advertised 2.9.0 with a checksum the served
file could never match, and `release_policy.validate_artifact_url` correctly
rejected the alias.

This needed release credentials rather than code, and both were supplied: the
verified 2.9.0 APK and AAB are published at `releases/tag/android-2.9.0` and
`releases/tag/bundle-2.9.0`, and the manifest now names those immutable URLs.
Two regression tests assert that no mutable alias can return to the checked-in
manifest, and that `validate_artifact_url` rejects one outright.

**2. `render` job — `ChatConversationLayoutTest.locationCardIsCompactAndOpensAnInAppMap`
failed its 220dp height budget.** The card measured roughly 252dp (34dp header +
120dp map + 50dp label row + 48dp action row). The map is a thumbnail, not a
surface you pan — tapping it opens `LocationMapViewerDialog`, where the real map
lives — so the preview is now 80dp and the card is 212dp. The interaction is
unchanged and the test passes.

**3. `render` job — `VideoReviewSheetTest.sendingIsLatchedEvenWhenParentKeepsSheetOpen`
found two nodes matching "Send video".** The sheet titled itself "Send video"
while the send button said the same, so every matcher in the test was ambiguous.
The title now reads "Review video" — it names the sheet rather than repeating the
action — and the test asserts that exactly one "Send video" node exists so the
collision cannot return.

Items 2 and 3 were in `feature/chat`, which the rest of this branch does not
touch; they are fixed here rather than left to block the run.

## Recommended execution order

1. Finish review/CI for existing PR #198; do not merge until its visual workflow passes and QA APK is tested.
2. Create a dedicated P0 wallet/virtual-card issue. Implement card only after issuer/compliance readiness; first complete wallet dashboard, transfer and ledger safety.
3. Add Settings Truth registry/CI guard and mark unimplemented settings Soon.
4. Complete App Lock/privacy enforcement and physical-device tests.
5. Finish chat/groups/calls/profile regressions and accessibility.
6. Reconcile backend migrations, then prepare the production candidate. Release
   signing is done: the 2.9.0 APK and AAB are published and cryptographically
   verified against the pinned certificate, and `ci/verify_artifact_signature.py`
   checks any future artifact the same way. What remains is applying the
   migrations to a real Supabase project and reconciling the live history.
7. Enable the Play Integrity API, link the Cloud project to the Play listing,
   then flip `PlayIntegrityPolicy` one feature at a time. The server verifier,
   Android client and wallet-transfer wiring now exist; enforcement is off.

## Definition of Done

A task is complete only when implementation exists on the intended branch, CI passes, backend dependencies are deployed and verified where applicable, physical-device tests pass where required, and the UI truthfully reflects actual feature availability. Documentation, mock UI, migration files or a successful compile alone do not count.
