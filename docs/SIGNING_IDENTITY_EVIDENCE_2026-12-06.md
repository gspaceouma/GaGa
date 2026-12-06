# Signing identity evidence, 2026-12-06

The release owner supplied the public certificate set from the previous signed
build: `gaga-release.der`, `gaga-release.pem`, `certificates.zip` (Play
deployment and hybrid certificates) and `SHA256SUMS.txt` for 2.9.1. This
records what each file proved, and what it did not.

## What the files are

All four are **public** certificates. None contains a private key, so none can
sign a build. They are trust anchors and evidence, not signing material.

| Supplied file | SHA-256 | Identity |
|---|---|---|
| `gaga-release.der` / `.pem` | `c8c02d08…a1d91` | Release upload key, alias `gaga-release`, RSA-4096, `CN=GaGa Chat`, `L=Khartoum`, self-signed leaf, valid 2026-12-04 → 2054-04-21 |
| `certificates.zip: deployment_cert.der` | `70df9fe7…967ac` | Play App Signing deployment certificate, RSA-4096, valid 2026-12-04 → 2056-12-04 |
| `certificates.zip: hybrid_classical_cert.der` | `60baecf2…b6e1` | Classical half of Play's hybrid signing pair |
| `certificates.zip: hybrid_pqc_cert.der` | `743ffc9e…c439` | Post-quantum half (ML-DSA-65) of the same pair |

The `.pem` and `.der` are byte-identical once the PEM is decoded: both hash to
`c8c02d08fb92a228eabd06c7a08651a0119e696ed50d97a4f914a709f84a1d91`, which is
exactly the `sha256` in `android-native/ci/release-signing-public.json` and the
`production` entry in `android-native/ci/assetlinks-trust.json`.

## The pin is now proven against a shipped artifact

Matching a pin to a certificate only shows the pin is self-consistent. The
stronger question is whether that certificate actually signed something users
installed. It did.

The published `android-2.9.5` release APK (SHA-256 `c24ef4d6…9673e`, 52,020,944
bytes) carries a single v1 signature block, `META-INF/CERT.RSA`. Extracting the
PKCS#7 certificate from it yields:

```
subject = C = SD, L = Khartoum, O = GaGa, OU = Mobile, CN = GaGa Chat
issuer  = C = SD, L = Khartoum, O = GaGa, OU = Mobile, CN = GaGa Chat
valid   = Dec  4 17:22:35 2026 GMT → Apr 21 17:22:35 2054 GMT
sha256  = C8:C0:2D:08:FB:92:A2:28:EA:BD:06:C7:A0:86:51:A0:11:9E:69:6E:D5:0D:97:A4:F9:14:A7:09:F8:4A:1D:91
```

That is the supplied certificate, byte for byte. So the chain closes: the
repository pin, the supplied certificate and the artifact users downloaded are
one identity. Nothing in the release pipeline is pinned to a key that does not
exist.

The three Play certificates match, in order, the `play-app-signing` entries
already recorded in `assetlinks-trust.json`, including the note that the
deployment certificate changed on 2026-12-04 18:57 and that the prior managed
certificates (`E1:7E:C9:98…`, `21:B8:D9:BF…`, `12:C1:85:AA…`, `EE:D4:1E:9D…`)
are `superseded` but must stay served so older installs keep resolving App
Links. The supplied set is therefore consistent with the trust list rather than
a competing one.

## What this does not unblock

Signing 2.9.6 still requires the private key behind `c8c02d08…`. The certificate
proves which key to use; it cannot stand in for it. The 2.9.6 artifacts remain
unsigned and are labelled as such in `deliverables/SIGNING-REQUIRED.txt`.

Two paths remain, both owner-only:

1. Run `build-signed-candidate.yml`, which restores the keystore from the
   `GAGA_RELEASE_KEYSTORE_BASE64` secret and refuses to proceed unless `keytool`
   reports `c8c02d08…`. That refusal is the same check this document performed
   by hand.
2. Supply the keystore and its passwords directly.

Do not generate a replacement key. `assetlinks-trust.json` records that the
2.9.0 keystore was lost on 2026-12-04 and its replacement is the current
identity; a third key would orphan every direct-download install, because
Android rejects an in-place upgrade whose signing certificate changed.

## The 2.9.1 checksums

`SHA256SUMS.txt` lists `GaGa-2.9.1-release.apk` (`10a9fa2b…1e2b`) and
`GaGa-2.9.1-release.aab` (`0519fa6c…4128`). Those artifacts are no longer
retrievable: `gh release list` shows only `android-2.9.5`, because the
repository transfer to `gspaceouma` did not carry release assets across. The
checksums are recorded here for provenance but cannot be re-verified against
the files.

## What changed in the repository

The certificates are now checked in under `android-native/ci/certificates/` and
`ci/check_certificate_pins.py` re-derives every fingerprint from those bytes on
each push, wired through `ci/verify_release_privacy.py`. Previously the same hex
string lived in three files and nothing confirmed it described a certificate
that exists.
