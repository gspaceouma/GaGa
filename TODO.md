# GaGa — Complete review, remaining improvements, Play Store release

## Phase 1 — Recon & baseline (done)
- [x] Clone `gspaceouma/GaGa`, inspect structure (78,256 LOC Kotlin, 521 files, 27 modules)
- [x] Read backlog / review docs, Play console kit, signing registry
- [x] Verify local suites: 204 CI python tests, 52 hosting tests, privacy/settings/schema gates
- [x] Probe Google Play Developer API access with supplied service account (403 PERMISSION_DENIED)

## Phase 2 — Deep review (done — see docs/REVIEW_2.13.0.md)
- [x] Audit manifest, permissions, Play policy risk (no REQUEST_INSTALL_PACKAGES, no broad storage, no QUERY_ALL_PACKAGES)
- [x] Audit release hardening (R8 + resource shrink on, v1/v2/v3 signing, cleartext off, allowBackup=false)
- [x] Audit UI/feature completeness vs roadmap & settings registry (found 5 stale PLANNED keys + 1 cosmetic switch)
- [x] Audit hosting site / update manifest consistency (found channels.play could never become non-zero)
- [x] Confirm Play submission blockers (assets, declarations, credentials)

## Phase 3 — Implement remaining improvements (done)
- [x] Add Play publishing workflow (service-account driven, track + rollout) — patch `0003` + `ci/play_upload.py` (18 tests)
- [x] Generate real Play-compliant store screenshots from the app UI — patch `0004` + `ci/ui_driver.py` (15 tests) + `ci/capture_store_screenshots_ci.sh`
- [x] Promote cheap honest PLANNED settings to LIVE with real consumers (5 calls.* keys corrected)
- [x] Enforce `calls.callWaiting` with a real busy-reject path (`declineAsBusy`)
- [x] Enforce `people.confirmRemoveFriend` in PeopleScreen + ChatInfoScreen
- [x] Make `channels.play` writable — `hosting/mark_play_release.py` (10 tests), refuses backwards moves
- [x] Bump version to 2.13.0 (versionCode 93) everywhere — consistency gate green
- [x] Refresh store listing, console kit, play READMEs, release notes to 2.13.0 / 93
- [x] Hosting manifest/redirects: correctly left at the last *published* build (2.11.0/91).
      `channels.apk` may only be rewritten from verified signed bytes by
      `hosting/prepare_android_release.py`; `channels.play` may only be written by
      `mark_play_release.py` after a real Play upload. Hand-editing either would be a lie
      and `release_policy.py` + `test_release_urls.py` reject fabricated hashes.

## Phase 4 — Build & verify
- [ ] Push branch, open PR, green CI (android-repair.yml compiles the Kotlin)
- [ ] Build signed APK + AAB via GitHub Actions (needs the 4 signing secrets in the repo)
- [ ] Verify signatures, package, version, hashes
- [ ] Publish GitHub Release + hosting assets (runs `prepare_android_release.py`)

## Phase 5 — Google Play
- [x] Assemble complete Play submission package (listing, content rating, data safety, checklist)
- [x] Document exact owner steps — automated upload impossible from sandbox (403 on Android Publisher API)
- [x] Deliver review report (`docs/REVIEW_2.13.0.md`)

## 2.14.0 — Wallet + virtual card slice

The 2.13.0 release left one honest gap: the client had no way to ask the server
which money features were live, so the Wallet screen showed a static "Soon" badge
that could not distinguish "no programme" from "not eligible yet". This slice
closes that gap without turning anything on.

- [x] Migration `20261204000400_wallet_client_flags.sql`: `wallet_client_flags()`
      (four booleans, fixed shape), `virtual_cards_for_me()` (display projection),
      `virtual_card_interest` (insert-only waitlist, two RLS policies)
- [x] Edge Function: ordered issuance gates, server-owned reason copy, `/interest`
      path, explicit `VIRTUAL_CARD_KYC_SOURCE`; 17 node tests
- [x] SQL contract suite `supabase/tests/wallet_virtual_card_contract.sql` (read-only)
- [x] Android model / DTO / repository / Hilt binding, all fail-closed
- [x] `VirtualCardScreen`, `VirtualCardDetailScreen`, routes, server-driven Cards
      section in `WalletScreen`, honest `requestTopUp()`
- [x] Shared `WalletActivityFilter` used by both wallet screens
- [x] `VirtualCardViewModelTest`, `WalletActivityFilterTest`, `WalletFeatureFlagsTest`
- [x] `ci/check_wallet_flag_parity.py` + 11 tests, enforced through
      `ci/verify_release_privacy.py` (runs on every push/PR via `release-privacy.yml`)
- [x] Rewrite `docs/VIRTUAL_CARD.md`; add `docs/WALLET_VIRTUAL_CARD_2.14.0.md`
- [x] Bump to 2.14.0 (versionCode 94) across gradle, README, changelog, play kit
- [x] Push branch, open PR #25, green CI — `build` 14m48s (the real Kotlin compile),
      `privacy` x2, `render`. PR is `MERGEABLE` / `CLEAN`.
      CI caught one genuine error this sandbox could not: `SupabaseRestApi.kt` imported
      `VirtualCardSnapshot` from `core.network.dto` when it is declared in `core.model`.
      Fixed in `837fac4`; the next build compiled clean.

## Phase 6 — 2.14.0 GA review, signed build, release surface (done — see docs/REVIEW_2.14.0_GA.md)
- [x] Move Android Firebase client to `oumagaorg`; keep Hosting on `oumaga-chat-app`;
      make the OAuth-coverage tests capability-aware; document Phase 1b of the migration plan
- [x] Confirm the Admin SDK service account is not tracked (`git ls-files` clean; privacy scan green)
- [x] Full review: zero TODO/FIXME in production Kotlin; only `MainActivity` exported;
      backup/data-extraction exclude session + DB; cleartext off; deny-by-default backend rules;
      release not debuggable; version 2.14.0/94 consistent everywhere
- [x] All local gates: 215 CI tests (2 capability-aware skips), 42 hosting tests, privacy scan
- [x] Signed release built from the owner keystore (never committed): AAB + APK, both pin `c8c02d08…`
- [x] Verify artifacts: v2/v3 APK, v1 AAB (726 entries), versionCode 94, minSdk 26, targetSdk 36,
      arm64-v8a + armeabi-v7a, no `debuggable`
- [x] Publish release surface: `android.json` → 2.14.0/94, redirects + download page + SHA256SUMS,
      `hosting/public/downloads/releases/2.14.0/`
- [ ] Owner: R8-minified rebuild on a ≥6 GB host if a shrunk Play artifact is preferred
      (this sandbox built with `-PgagaSkipMinify=true` after R8 was OOM-killed twice)

## Owner-only actions (cannot be done from any sandbox)
- [ ] Grant the service account Release manager on the app in Play Console, or supply a Play Developer API key
- [ ] Add the 4 signing secrets to the repo per `ADD_TO_GITHUB.md`
- [ ] Apply patches `0003`, `0004`, `0005` (GitHub App token has no `workflows` scope)
- [ ] Confirm the `gagachat.app` app record exists in Play Console
- [ ] Run closed test: 12 testers × 14 continuous days (new personal developer accounts)
- [ ] Submit Data Safety, Content Rating, store listing
- [ ] Run patch `0004` with `GAGA_TEST_EMAIL`/`GAGA_TEST_PASSWORD` to capture real screenshots
- [ ] Delete plaintext signing secrets from /workspace; treat key as exposed via chat transcript
