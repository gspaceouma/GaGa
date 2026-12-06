# GaGa 2.8.23 — Release Notes

Version 2.8.23 (versionCode 78) builds on the 2.8.22 wallet and notification
release. This cycle closes two user-visible gaps in the coin wallet and adds a
release-integrity gate to CI.

## 1. Counterparty names in coin activity

Until now every ledger row rendered generically: `counterpartyName` was
hard-coded to `null`, so a transfer showed "Sent coins" rather than "Sent to
Amina", and searching activity by name could never match anything.

The repository now resolves display names for the counterparties referenced by
the rows it has just loaded, using the existing privacy-filtered
`gaga_profiles` RPC. The lookup is best-effort by design:

- It runs only for ids that appear in the current page and are not the caller.
- It is chunked at 200 ids per call, matching the network layer.
- Name selection follows `displayName -> name -> username`.
- **A failed lookup degrades to the generic label.** It never fails the ledger
  load and never hides already-posted, server-authoritative activity.

The UI surfaces the result in three places: the row title becomes
`Sent to <name>` / `Received from <name>`, the row subtitle appends the
transfer note when one exists (single line, ellipsised), and the receipt dialog
shows `Counterparty: <name>`.

## 2. Paged coin ledger

Activity was previously capped at the newest 100 rows with no way to reach
older history — money that had genuinely moved was simply unreachable in the
UI.

`WalletRepository` now exposes `hasMoreActivity` and `loadMoreActivity()`.
Correctness details that matter for a financial ledger:

- **Stable total order.** Reads use `order=created_at.desc,id.desc`. Ordering by
  `created_at` alone can tie for rows written in the same second, which lets an
  offset page skip or duplicate an entry.
- **Id-based dedupe.** Appended rows are filtered against the ids already held,
  so a row that shifts across a page boundary cannot appear twice.
- **Union merge.** New pages are merged into the current list rather than
  replacing it, so a concurrent refresh cannot be clobbered by a stale page.
- **Single in-flight guard.** A `paginationLock`-protected `loadedPages` counter
  plus a `loadingMore` flag ensure only one page request is outstanding.
- **Account-epoch cancellation preserved.** A page response that arrives after
  the signed-in user changed throws `CancellationException` instead of leaking
  one account's history into another's.

The screen offers a "Load older activity" footer, shown only for the unfiltered
view where "more" is unambiguous, with a spinner while a page is in flight.

## 3. Release integrity gate

`ci/verify_apk_signer.py` compares a built APK's signing certificate against the
pinned identity in `ci/release-signing-public.json`. It resolves `apksigner`
from an explicit flag, `ANDROID_HOME/build-tools/*/apksigner` (highest version
first), or `PATH`, and exits 0 on match, 1 on mismatch, 2 on bad invocation.

Running it against the shipped 2.8.22 APK fails: that build was signed with
`4f23340f…`, which matches neither the Play pin (`a51b9841…`) nor the approved
upload-keystore pin (`dd6b6f16…`). The gate now makes that class of mistake
impossible to ship silently.

## Ledger invariants preserved

None of the above changes ledger authority. The balance is still
server-authoritative; only the server-side RPCs (`wallet_transfer`,
`credit_wallet_from_settlement`, the latter `service_role`-only) mutate
balances; `wallet_transactions` remains append-only and the sole source of
history; there are no client-side balance writes and no fake top-ups. The new
work is read-only enrichment and read-only pagination.

## Verification

- `:core:data:testDebugUnitTest` — **114 tests, 0 failures**, including 10
  wallet repository tests (name enrichment, profile-lookup degradation, paged
  append without duplicates).
- `:feature:wallet:compileDebugKotlin` — clean.
- `:app:assembleRelease` — success, 51.9 MB APK, `gagachat.app` 2.8.23 (78).
- `:app:bundleRelease` — success, 39.7 MB AAB.
- `apksigner verify` — v2 and v3 schemes verify; `jarsigner -verify` on the AAB
  reports `jar verified`.
- Firebase public client config gate — pass.
- Credential scan over the tracked tree — pass.
- APK signer pin gate — **fail**, as designed: this environment holds only a QA
  keystore, not the approved release key.

## Remaining launch blockers

1. Sign with the approved upload keystore (`dd6b6f16…`), or upload the AAB and
   let Play app signing (`a51b9841…`) re-sign it. The 2.8.22 upgrade path
   additionally requires the `4f23340f…` key, which is not in the repository.
2. Play Console: app-signing enrolment, prelaunch report, staged rollout.
3. Live service validation: Firebase/FCM delivery, Supabase wallet RPCs, and
   the ledger migrations applied to the production project.
