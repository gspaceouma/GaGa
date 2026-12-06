# Public signing certificates

These are **public** X.509 certificates, DER encoded. They contain no private
key and cannot sign anything. They exist so the fingerprints pinned across the
repository can be re-derived from bytes instead of trusted as literals.

| File | SHA-256 | Trust status | What signs with it |
|---|---|---|---|
| `release-upload.der` | `c8c02d08…a1d91` | `production` | Direct-download APKs. Alias `gaga-release`, RSA-4096, `CN=GaGa Chat`, self-signed leaf, valid to 2054-04-21. |
| `play-deployment.der` | `70df9fe7…967ac` | `play-app-signing` | The APKs Google Play actually delivers. Managed by Google; valid to 2056-12-04. |
| `play-hybrid-classical.der` | `60baecf2…b6e1` | `play-app-signing` | Classical half of Play's hybrid classical + post-quantum signing pair. |
| `play-hybrid-pqc.der` | `743ffc9e…c439` | `play-app-signing` | Post-quantum half (ML-DSA-65) of the same pair. |

`ci/check_certificate_pins.py` enforces three things on every push:

1. each file's SHA-256 equals the fingerprint of the `assetlinks-trust.json`
   entry that names it, and that entry's `status` matches the table above;
2. `release-upload.der` equals the `sha256` in `release-signing-public.json`,
   which is the pin the signing workflows compare `keytool` output against;
3. the release certificate is a non-CA leaf with an RSA key of at least 4096
   bits and subject `CN=GaGa Chat`.

The guard runs from `ci/verify_release_privacy.py`, which CI already executes on
every push and pull request, so no workflow change is needed.

## Provenance

`release-upload.der` was confirmed against a shipped artifact, not just against
the pin. The `META-INF/CERT.RSA` PKCS#7 block inside the published
`GaGa-2.9.5-release.apk` (SHA-256 `c24ef4d6…9673e`) contains exactly this
certificate, so the pin, the certificate and the artifact are the same identity.

The three Play certificates were exported from Play Console on 2026-12-05 after
the app signing key changed on 2026-12-04 18:57. The previous deployment
certificates (`E1:7E:C9:98…`, `21:B8:D9:BF…`, `12:C1:85:AA…`, `EE:D4:1E:9D…`)
remain listed in `assetlinks-trust.json` as `superseded` so existing installs
keep resolving App Links, but they are deliberately not checked in here: they
cannot sign anything new, so there is nothing to re-derive.

## Why this matters

App Links authority is granted by fingerprint. If a stale or fabricated
fingerprint is served in `.well-known/assetlinks.json`, an unrelated app can
claim `https://gagachat.app` links. Before this guard, the same hex string was
copied into three files and nothing verified that any of them described a
certificate that exists.
