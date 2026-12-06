# GaGa Android release signing

The active release identity is recorded in `ci/signing-identities.json` and
pinned in `ci/release-signing-public.json` and
`ci/direct-apk-signing-public.json`.

- Package: `gagachat.app`
- Alias: `gaga-release`
- SHA-256: `c8c02d08fb92a228eabd06c7a08651a0119e696ed50d97a4f914a709f84a1d91`
- SHA-1: `306feb31ad3da8f8dcb10ed148441a87c1ac7c7b`

Never regenerate or replace this key as a build workaround. A mismatched
signature prevents direct APK updates and may break Firebase Google Sign-In.
Play App Signing uses Google's managed deployment key for Play-distributed APKs;
the key used to upload an AAB must be accepted by the Play Console.

## GitHub Actions secrets

Configure these repository secrets using the verified keystore backup:

- `GAGA_RELEASE_KEYSTORE_BASE64`
- `GAGA_RELEASE_STORE_PASSWORD`
- `GAGA_RELEASE_KEY_ALIAS` (`gaga-release`)
- `GAGA_RELEASE_KEY_PASSWORD`

`ci/configure_signing_secrets.py` defaults to `gspaceouma/GaGa-` and rejects a
credential alias that differs from the checked-in release pin. It requires an
authenticated `gh` CLI session. The signed-candidate workflow independently
verifies the key's certificate before compiling. Never commit a keystore,
password, or credentials file.

The separate `play_upload_pending` identity in `ci/signing-identities.json` is
not the active production key. Do not select or promote it until Google Play
has accepted it and the identity registry is updated with verified evidence.
