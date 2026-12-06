# GaGa 2.8.23 — Wallet activity identity improvements

Baseline: the shipped **2.8.22** APK (`gagachat.app`, versionCode 77), whose
source is `feat/2.8.22-wallet-notifications-v3` (commit `5391cc4a`).
This change builds directly on that baseline — it does not rebase onto `main`
(which is still at 2.8.20 / code 75).

## What changed

### 1. Coin activity now shows *who* a transfer was with

The ledger (`wallet_transactions`) stores only a `related_user_id`, never a
display name. The 2.8.22 repository hard-coded `counterpartyName = null`, so
every row rendered as a generic "Sent coins" / "Received coins" and search could
not match a person.

`DefaultWalletRepository.loadInto()` now resolves the distinct counterparty ids
through the existing privacy-filtered `gaga_profiles` RPC (`getUsers`) and
attaches the human label using the app-wide convention
`displayName → name → username`.

Rules preserved:

* The ledger remains the **only** source of transaction truth. Names are
  presentation data layered on top of already-posted rows.
* Name resolution is **best-effort**: if the profile lookup fails, the wallet
  still loads and rows fall back to the neutral label. A cosmetic failure can
  never hide a real transaction.
* Hidden/deleted users simply resolve to no label — no name is invented.
* Resolution happens **after** the account-epoch check, so an in-flight response
  from a previous account is still discarded before any profile lookup.

### 2. UI surfacing

* `TransactionRow` titles become "Sent to Alice" / "Received from Alice" when a
  name is known, otherwise keep "Sent coins" / "Received coins".
* The row subtitle now includes the transfer note alongside the timestamp.
* The receipt dialog shows `Counterparty: <name>` when known.
* Search already indexed `counterpartyName`, so name search now works.

### 3. Version

`versionCode 77 → 78`, `versionName 2.8.22 → 2.8.23`.

## Verification

```
:core:data:testDebugUnitTest --tests "*WalletRepositoryTest"
  → 7 tests, 0 failures (5 existing + 2 new)
:feature:wallet:compileDebugKotlin
  → BUILD SUCCESSFUL
```

New tests:

* `ledgerActivityIsEnrichedWithCounterpartyDisplayName`
* `profileLookupFailureKeepsAuthoritativeLedgerActivity`

## Release-integrity finding (must be resolved before publishing)

The shipped 2.8.22 APK is signed by:

```
SHA-256 4f23340f7a22cb6c26e4efda653fa57c1af2d976b6f830d1927848c4c2806230
SHA-1   5314f8008144a255b2e8dd4e3bbab83b9f61e795
DN      CN=GaGa Chat, OU=Mobile, O=GaGa, L=Kampala, ST=Kampala, C=UG
```

Both `ci/release-signing-public.json` and `ci/direct-apk-signing-public.json`
pin `dd6b6f166100e0db29a3f58af7439f5065c0148632d78ca5cd1d1a585a19af13`
(SHA-1 `cd2f9de5…`). The 2.8.22 signer therefore matches **neither** pin. An APK
signed by a different key cannot be installed as an upgrade over the pinned
release, and must not be published as the official build.

New gate:

```
python3 ci/verify_apk_signer.py <apk> \
  --apksigner "$ANDROID_HOME/build-tools/35.0.0/apksigner"
```

It exits non-zero on any mismatch. Running it against the shipped 2.8.22 APK
confirms the discrepancy. Resolving it requires the actual 2.8.22 signing
keystore (or an intentional, documented re-pin plus a migration plan); no private
key material is stored in the repository.

## Not done here

A full R8 release build was not produced in this sandbox because the filesystem
has ~0.5 GB free, well below what the release pipeline needs. Build with
`ci/build_local_release.sh` (which raises the R8 heap) in an environment with
adequate disk, then run `ci/verify_apk_signer.py` before publishing.
