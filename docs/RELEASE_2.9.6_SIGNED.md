# GaGa 2.9.6 — signed production release record

Released: 2026-12-06. Package `gagachat.app`, versionName **2.9.6**, versionCode **89**.
Source: `main` @ `a0a45e0`.

## Artifacts

| Artifact | URL | SHA-256 | Size |
| --- | --- | --- | --- |
| APK | `https://github.com/gspaceouma/GaGa/releases/download/android-2.9.6/GaGa-2.9.6-release.apk` | `2de60cea6f0aa7f40ef323c3af1c384078fe6b90dd1e3e5c91e0f50080598ea0` | 52,038,713 B |
| AAB | `https://github.com/gspaceouma/GaGa/releases/download/bundle-2.9.6/GaGa-2.9.6-release.aab` | `ae25f3f5b433bc0e983ff19db421c6261d9c280514d5c6162a76f23f1e3ead88` | 40,052,352 B |

Signing certificate, both artifacts: `c8c02d08fb92a228eabd06c7a08651a0119e696ed50d97a4f914a709f84a1d91`
(`CN=GaGa Chat, OU=Mobile, O=GaGa, L=Khartoum, C=SD`, RSA-4096, valid 2026-12-04 → 2054-04-21),
matching `android-native/ci/release-signing-public.json` and
`android-native/ci/direct-apk-signing-public.json`.

## How it was produced

1. Tag `android-2.9.6` pushed at `a0a45e0`. `android-repair.yml` treats an
   `android-*` tag as a production release and runs
   `verify_production_release.py --strict`.
2. The four repository secrets (`GAGA_RELEASE_KEYSTORE_BASE64`,
   `GAGA_RELEASE_STORE_PASSWORD`, `GAGA_RELEASE_KEY_ALIAS`,
   `GAGA_RELEASE_KEY_PASSWORD`) were present, so the signing step ran:
   `apksigner` for the APK (v2+v3), `jarsigner` for the AAB.
3. The keystore was verified against the pin **before** signing
   (`keytool -exportcert | sha256sum`) and again after (`apksigner verify --print-certs`).
4. Gate output on run
   [47700015374](https://github.com/gspaceouma/GaGa/actions/runs/47700015374):

   ```
   Unsigned build artifacts: present
   Matching-key signed APK/AAB and verification: present
   Play Store/App Signing account validation: still required
   CI signing gate passed — proceed to Play prelaunch/device verification
   ```

5. Independent re-verification outside CI, without a JDK: the APK Signing Block
   was parsed directly and the first signer certificate hashed. Result
   `c8c02d08…4a1d91`. The AAB's `META-INF/GAGA-REL.RSA` yields the same
   fingerprint via `openssl pkcs7`.

## Two defects this release exposed and fixed

**The strict gate rejected a correctly signed build.** `apksigner verify
--print-certs` changed its report between build-tools releases. Older tools
print `Signer #1 certificate SHA-256 digest: …`; build-tools 35 prints
`V3.0 Signer: certificate SHA-256 digest: …`. `verify_production_release.py`
matched only the first shape, so the signed 2.9.6 APK was reported as
"NOT PRESENT" and the release was blocked with "matching original keystore
unavailable" — a false statement about a keystore that had just been used
successfully. Fixed in `a0a45e0` for `verify_production_release.py`,
`prepare_android_release.py` and `deploy_verified_release.py`, with two
regression tests. The four workflow files carrying the same expression are in
`patches/0003-apksigner-report-format.patch`.

**The download page advertised the wrong checksum.** `download.html` prints a
SHA-256 so a user can verify the file they just fetched, but nothing rewrote it.
From 2.9.1 through 2.9.5 it still showed the **2.9.0** checksum
(`2c3854eb…2ec3c`). A user who checked it would have concluded the official APK
had been tampered with. `prepare_android_release.py` now rewrites it, and
`hosting/tests/test_download_page.py` fails if the page disagrees with the
manifest. The same preparation step also rewrote every `NN MB` on the site to the
APK size, silently changing the 50 MB file-sharing limit; the rewrite is now
scoped to the download card only.

## Public surface

`hosting/public/app-updates/android.json` now advertises 2.9.6 / 89 with the
hashes above, and the `artifacts.aab` block points at `bundle-2.9.6`. The six
`/downloads/*` redirects in `firebase.json` and `hosting/firebase.json` resolve
to the immutable 2.9.6 URLs; `check_download_targets.py` confirms HTTP 200 for
each. `index.html` and `download.html` read `Version 2.9.6 (build 89)`.

## What is still not done

- **Hosting has not been deployed.** `deploy_verified_release.py` needs a
  Google-signed publisher identity token; this session has no such credential.
  The source is correct and committed; the live site changes when an owner runs
  that script.
- **`publish-signed-android.yml` will fail until `patches/0003` is applied.**
  It carries the same `Signer #1 certificate` expression. Its substance —
  hash, size, certificate pin, package, versionName, AAB signature — was
  verified by hand and by the strict CI gate, and both immutable releases
  already exist, so nothing is unpublished. The workflow is the mirror step,
  and it needs the one-line regex fix to go green.
- **`patches/0001`, `0002`, `0003` are unapplied.** The automation token has no
  `workflows` scope, so `.github/workflows/**` cannot be pushed from here.
- **No Google Play upload.** The AAB is signed and published as a companion
  release; Play Console upload, internal-track qualification, Play App Signing
  registration and device QA remain owner operations.
- **Migrations in `supabase/migrations/` are not applied.** That needs Supabase
  project access this token does not have.
- **Play Integrity remains implemented but unenforced** — no client integration,
  API not enabled in the Cloud project.
