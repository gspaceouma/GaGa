# Play Integrity — server-side verification

GaGa ships a signed APK and an AAB. Signing proves *who built the binary*; it
does not prove *what is running on the device right now*. A repackaged APK keeps
the package name, and a rooted device with a hooking framework can call our
Supabase endpoints directly. Play Integrity closes that gap, but only if the
verdict is evaluated on the server.

Before this change the repository had **no** Play Integrity integration at all —
not in the Android client, not in the Edge Functions, not in the database. This
document describes what was added and, just as importantly, what is still
required before it can be switched on.

## What was built

| Piece | Location | Purpose |
| --- | --- | --- |
| Verdict rules | `supabase/functions/play-integrity/integrity.mjs` | Pure, dependency-free evaluation of `tokenPayloadExternal` |
| Endpoint | `supabase/functions/play-integrity/index.ts` | `POST /challenge` issues a nonce; `POST /verify` decodes and evaluates |
| Tests | `supabase/functions/play-integrity/tests/integrity.test.mjs` | 26 Node tests, including the Play Console sample payload |
| Schema | `supabase/migrations/20261204000400_play_integrity.sql` | Single-use challenges + append-only verdict audit |

The rules module is deliberately free of Deno, `fetch`, and Supabase so it can be
tested with plain `node --test`. The Deno entry point is a thin shell around it.

## The checks, in order

Every check fails closed. A missing section is a DENY with an explicit reason
code, never an implicit pass.

1. **`requestDetails.requestPackageName`** must be `gagachat.app`.
2. **`requestDetails.timestampMillis`** must be within ten minutes and not more
   than one minute in the future (clock skew allowance).
3. **`requestDetails.nonce`** must equal the nonce this server issued to *this
   user*. Without this binding, a valid token captured from another session is a
   permanent skeleton key.
4. **`accountDetails.appLicensingVerdict`** must be `LICENSED` (relaxable per
   feature for sideloaded builds).
5. **`appIntegrity.appRecognitionVerdict`** must be `PLAY_RECOGNIZED`.
6. **`appIntegrity.packageName`** must be `gagachat.app`.
7. **`appIntegrity.certificateSha256Digest`** must be pinned to
   `89194484e993214024c86af422c97153abc475d768b81c11b1e2ffcaca015b40`, the
   production certificate in `android-native/ci/release-signing-public.json`.
   Play will happily report `PLAY_RECOGNIZED` for a different app signed with a
   different key; the pin is what ties the token to *our* binary.
8. **`appIntegrity.versionCode`** must be at least `82` (2.9.0), configurable via
   `PLAY_INTEGRITY_MIN_VERSION_CODE`.
9. **`deviceIntegrity.deviceRecognitionVerdict`** must contain
   `MEETS_DEVICE_INTEGRITY`. `MEETS_BASIC_INTEGRITY` alone is not enough for
   anything touching money or private messages. `MEETS_STRONG_INTEGRITY` is
   required per feature (wallet transfers, virtual card).
10. **`recentDeviceActivity.deviceActivityLevel`** must be at least `LEVEL_2`
    (`LEVEL_3` for account recovery).
11. **`environmentDetails.playProtectVerdict`** must be `NO_ISSUES`.
12. **`appAccessRiskVerdict.appsDetected`** is recorded as
    `screenCaptureRisk`. `UNKNOWN_CAPTURING` is a *signal*, not a ban: honest
    users have screen recorders and accessibility tools, and locking them out of
    chat would be a worse outcome than the risk. Sensitive screens react to the
    flag by forcing `FLAG_SECURE`. Callers that genuinely must not run under
    capture pass `blockOnCaptureRisk: true` and get a hard DENY.

## Which feature is being verified

The request body names the feature, and the feature selects the policy:
`wallet_transfer` and `virtual_card` require `MEETS_STRONG_INTEGRITY`,
`account_recovery` requires `LEVEL_3` device activity, and `chat` / `sign_in`
take the base policy.

Because the caller supplies that name, an unrecognised one is **rejected with
`FEATURE_UNKNOWN`** rather than defaulted. Defaulting would be a downgrade path:
label a wallet transfer `"chat"`, or invent a name that maps to the weakest
tier, and strong integrity stops being required. `requiredLevelFor` also fails
closed on an unknown name as a second line of defence, so a future caller that
forgets the boundary check still gets the strictest policy rather than the
loosest.

This is a boundary check, not a substitute for server-side binding. When
enforcement lands, the feature must be derived from the operation the server is
about to authorise — the row it is about to write — not from the request body.
A client that can choose its own policy tier can choose the weakest one.


## The Play Console sample

The sample payload in the Play Console documentation is:

```json
{
  "requestDetails": {
    "requestPackageName": "gagachat.app",
    "timestampMillis": "1764800000000",
    "nonce": "<server issued>"
  },
  "accountDetails": { "appLicensingVerdict": "LICENSED" },
  "appIntegrity": {
    "appRecognitionVerdict": "PLAY_RECOGNIZED",
    "packageName": "gagachat.app",
    "certificateSha256Digest": "89194484...5b40",
    "versionCode": "42"
  },
  "deviceIntegrity": {
    "deviceRecognitionVerdict": [
      "MEETS_BASIC_INTEGRITY",
      "MEETS_DEVICE_INTEGRITY",
      "MEETS_STRONG_INTEGRITY"
    ]
  },
  "recentDeviceActivity": { "deviceActivityLevel": "LEVEL_3" },
  "deviceAttributes": { "sdkVersion": 32 },
  "environmentDetails": { "playProtectVerdict": "NO_ISSUES" },
  "appAccessRiskVerdict": {
    "appsDetected": ["KNOWN_INSTALLED", "UNKNOWN_INSTALLED", "UNKNOWN_CAPTURING"]
  }
}
```

Two things about it are worth stating plainly rather than glossing over:

* `versionCode` is `"42"`, which is Google's illustrative value, not ours. The
  test suite asserts that this exact payload is accepted **when evaluated at its
  own version floor**, and separately asserts that the same payload is rejected
  with `VERSION_CODE_TOO_OLD` against our real floor of 82. Both behaviours are
  correct; conflating them would hide a real bug.
* `appsDetected` includes `UNKNOWN_CAPTURING`. Under the default policy the
  verdict is still `ALLOW`, with `screenCaptureRisk: true`. The test suite pins
  that behaviour, because a "healthy" sample that our own gate rejects would mean
  the gate is wrong.

## Replay protection

The nonce is issued by `POST /challenge`, stored in
`play_integrity_challenges` with a five-minute expiry, and consumed by a
conditional `PATCH ... ?consumed_at=is.null&expires_at=gt.<now>`. The response
must contain exactly one row; zero rows means the nonce was unknown, already
used, or expired, and the request is denied with `409 NONCE_UNKNOWN_OR_USED`.

Consumption happens **before** the Google API call, so a flood of replays cannot
be amplified into Google quota consumption.

## Configuration

| Variable | Required | Meaning |
| --- | --- | --- |
| `PLAY_INTEGRITY_SERVICE_ACCOUNT` | yes | Service-account JSON with the Play Integrity API enabled |
| `PLAY_INTEGRITY_MIN_VERSION_CODE` | no (default `82`) | Release floor |
| `SUPABASE_URL` / `SUPABASE_ANON_KEY` / `SUPABASE_SERVICE_ROLE_KEY` | yes | Injected by Supabase |

Without `PLAY_INTEGRITY_SERVICE_ACCOUNT` the function answers
`503 PLAY_INTEGRITY_NOT_CONFIGURED`. It never pretends to have verified
anything.

## Keeping the pin honest

`PINNED_CERTIFICATE_SHA256` is a hard-coded digest, and nothing at runtime
compares it to the keystore we actually sign with. Rotate the keystore without
updating that array and Google still answers `PLAY_RECOGNIZED` while our code
answers `CERTIFICATE_NOT_PINNED` — every genuine install denied, and no test
would notice.

`android-native/ci/check_integrity_pins.py` closes that gap. It asserts that the
verifier's pin contains `ci/release-signing-public.json`'s `sha256`, that
`PACKAGE_NAME` matches both the signing pin and `applicationId`, that
`MIN_VERSION_CODE` never exceeds the shipping `versionCode`, and that the
migration enables RLS and revokes `anon`/`authenticated`. It runs from
`verify_release_privacy.py`, which CI already executes on every push, so the
check is enforced without adding a workflow entry.

## What is still required before switching on

This is the honest list. None of it can be done from a repository checkout.

1. **Enable the Play Integrity API** in the Google Cloud project linked to the
   Play Console listing, and create a service account with the *Play Integrity
   API User* role. Put its JSON in `PLAY_INTEGRITY_SERVICE_ACCOUNT`.
2. **Link the Cloud project to the Play listing** (Play Console → Setup → App
   integrity). Without the link, `decodeIntegrityToken` returns
   `400 INVALID_ARGUMENT` for every request.
3. **Decide the enforcement policy per feature.** The Android client now
   exists and is wired into the wallet transfer path, but every flag in
   `PlayIntegrityPolicy` is `false`. Turning `ENFORCE_WALLET_TRANSFER` on before
   items 1 and 2 are done would deny every genuine transfer. Enable one feature
   at a time and watch the `play_integrity_verdicts` audit table.
4. **Schedule housekeeping.** `select expire_play_integrity_challenges();` on a
   daily `pg_cron` job, or the challenge table grows forever.

## Android client

`core/network` now depends on `com.google.android.play:integrity` and implements
the flow the server expects:

1. `PlayIntegrityApi.challenge()` calls `POST /play-integrity/challenge` with the
   user's JWT and receives a single-use nonce.
2. `GooglePlayIntegrityTokenProvider` passes that nonce to
   `IntegrityManager.requestIntegrityToken(IntegrityTokenRequest.setNonce(...))`
   and returns the opaque token.
3. `PlayIntegrityApi.verify()` forwards `{ integrityToken, nonce, feature }` to
   `POST /play-integrity/verify` and reads the server's ALLOW/DENY.

The client deliberately uses the **classic** request API, not the standard
`requestHash` API: the verifier binds the token by comparing
`requestDetails.nonce` with the nonce it issued, and a standard token has no
`nonce` field. Switching to the standard API requires changing the server
verifier first.

`DefaultPlayIntegrityRepository` maps the response to three outcomes:

| Outcome | Meaning | Caller behaviour when the feature is enforced |
| --- | --- | --- |
| `Allowed(screenCaptureRisk)` | Server said ALLOW | Proceed; sensitive screens may force `FLAG_SECURE` |
| `Denied(reason)` | Server said DENY | Block and show the "use the Play version" copy |
| `Unavailable(reason)` | Challenge/token/verify outage or malformed response | Block (fail closed) and show a retry message |

The wallet transfer path (`SendCoinsViewModel`) calls the repository only when
`PlayIntegrityPolicy.isEnforced(WALLET_TRANSFER)` is true. With the flag off the
call is skipped entirely, so the current 2.9.0 behaviour is unchanged and no
user is blocked by an API that is not enabled yet.

Cancellation is rethrown rather than mapped to a verdict, so a cancelled screen
cannot be reported as a device-integrity failure.

## Why the client cannot be trusted with this

A common shortcut is to call Play Integrity on-device and send a boolean. That is
theatre: the same hooking framework that motivated the check can return `true`
from it. The only trustworthy design is the one implemented here — the client
forwards an opaque token, and the server, holding the service-account
credentials and the certificate pin, decides.
