# GaGa 2.13.0 — Google Play Console upload checklist

Everything in this folder is what you upload or paste into Play Console.
Work top to bottom; step 1 is the one that can block everything else.

---

## 0. What is in this folder

| File | Where it goes in Play Console |
|---|---|
| `GaGa-2.13.0-release.aab` | Production → Create new release → Upload |
| `upload_certificate.pem` | Setup → App signing → Upload key certificate (only if you request an upload-key reset) |
| `icon-512.png` | Store listing → App icon (512×512, 24-bit RGB) |
| `feature-graphic-1024x500.png` | Store listing → Feature graphic (1024×500, 24-bit RGB) |
| `screenshots/` | Store listing → Phone screenshots (2–8 images) |
| `store-listing.md` | Copy/paste source for name, short + full description, What's new |
| `DATA-SAFETY.md` | App content → Data safety |
| `CONTENT-RATING.md` | App content → Content rating questionnaire |
| `KEYSTORE-BACKUP.md` | Not uploaded — read it and back the keystore up today |

Release facts: package `gagachat.app`, versionName `2.13.0`, versionCode `93`,
minSdk 26 (Android 8.0), targetSdk 36, ABIs arm64-v8a + armeabi-v7a.

---

## 0a. Two ways to get the AAB onto a track

**Automated (preferred).** Apply `docs/patches/0003-publish-to-play.patch`, add
the four repository secrets listed in `docs/patches/README.md`, then run
**Actions → Publish GaGa to Google Play** with `dry_run: false`. The workflow
builds the signed AAB, verifies its certificate against the pinned upload
identity, gates it with `ci/verify_play_upload.py`, uploads it through
`ci/play_upload.py`, and finally records the accepted release in
`hosting/public/app-updates/android.json` with `hosting/mark_play_release.py`.
That last step is what makes `channels.play.versionCode` real, so the in-app
updater starts pointing Play-installed users at the listing.

**Manual.** Build with `ci/sign-release.sh`, gate with
`ci/verify_play_upload.py`, then upload the `.aab` in the console and set
`channels.play` by hand:

```bash
python3 hosting/mark_play_release.py \
    --version 2.13.0 --version-code 93 --track production --status completed
```

`mark_play_release.py` refuses to move the Play channel backwards, refuses a
malformed version, and always writes the canonical
`https://play.google.com/store/apps/details?id=gagachat.app` URL.

---

## 1. Signing — the upload key was rotated on 2026-12-04

The keystore password for the previous production key was lost on 2026-12-04 and
PKCS12 offers no recovery path, so that identity can never sign anything again.
A replacement RSA-4096 key was generated the same day under the **same alias**
(`gaga-release`) and the same distinguished name, so no Gradle property or CI
workflow had to change.

`android-native/ci/signing-identities.json` is the single source of truth. Do
not copy fingerprints out of old tickets or chat threads — read the registry.

| Certificate | SHA-256 | SHA-1 | Signs what | Status |
|---|---|---|---|---|
| **Upload key** (`release.jks`, alias `gaga-release`) | `c8c02d08fb92a228eabd06c7a08651a0119e696ed50d97a4f914a709f84a1d91` | `306feb31ad3da8f8dcb10ed148441a87c1ac7c7b` | the AAB you upload, and the APK on gagachat.app | **active** |
| **Play App Signing key** (Google-held, `deployment_cert.der`) | `e17ec9981d7fe88406ec9b98cdb028af5b4515acdc5902d81a0d67b950f3cc31` | `b5fd2c337522776356dd15e3e5c195a31508c0ed` | the APKs Google actually delivers to users | verified |
| ~~Old production key~~ | ~~`89194484…ca015b40`~~ | ~~`fec7d81d…20b9561`~~ | — | **lost 2026-12-04, never reinstate** |
| ~~Legacy 2.8.20 key~~ | `dd6b6f16…5a19af13` | `cd2f9de5…e44bedf9` | 2.8.20 / versionCode 75 and earlier | retired, kept for App Links |
| ~~Phantom `a51b9841…`~~ | — | — | **never signed a shipped artifact** | removed from the registry |

Two live identities remain, plus the fingerprint from the Play Console Digital
Asset Links snippet (`21:B8:D9:BF:…:92:55`) and the hybrid classical/PQC pair.
`hosting/public/.well-known/assetlinks.json` currently serves **11**
fingerprints in a single statement, all documented in
`android-native/ci/assetlinks-trust.json`. Run
`python3 ci/verify_assetlinks.py` after any signing change.

**One consequence to be aware of:** the website APK is signed with the upload
key, Play builds are signed with the Play key, so a user cannot cross-grade
between them without uninstalling first. Android reports "App not installed" on
a signature change. This is normal for any app that distributes both ways.

---

## 2. Firebase SHA-1 registration — DONE, one follow-up

The fingerprints have been added in the Firebase console. Google Sign-In needs
**two** SHA-1s registered for package `gagachat.app` now that App Distribution is
retired:

| SHA-1 | Signs | Needed for |
|---|---|---|
| `B5:FD:2C:33:75:22:77:63:56:DD:15:E3:E5:C1:95:A3:15:08:C0:ED` | Play App Signing key | every Play-installed build |
| `30:6F:EB:31:AD:3D:A8:F8:DC:B1:0E:D1:48:44:1A:87:C1:AC:7C:7B` | current upload key | APKs sideloaded from gagachat.app |
| ~~`FE:C7:D8:1D…:22:0B:95:61`~~ | lost 2026-12-04 upload key | unused — safe to delete in Firebase |
| ~~`10:DE:83:96…:5C:B4`~~ | App Distribution (retired) | unused — safe to delete in Firebase |

### Follow-up: capture the OAuth client IDs

Firebase issues a **new OAuth client_id for every fingerprint**. Those ids cannot
be guessed, so the repo tracks the new hashes as *pending* in
`android-native/ci/backend-public.json` and the build still uses the older
`google-services.json`.

Once the console shows all fingerprints:

```bash
# 1. Download the refreshed file from
#    Firebase console -> Project settings -> Your apps -> Android -> google-services.json
# 2. Drop it in place
cp ~/Downloads/google-services.json android-native/app/google-services.json
# 3. Promote the real client_ids into the public manifest
cd android-native
python3 ci/sync_firebase_clients.py app/google-services.json
# 4. Re-run the gate
python3 -m unittest discover -s ci -p 'test_*.py'
```

`sync_firebase_clients.py --check` reports what is still missing without writing
anything. After the sync, rebuild so the new `google-services.json` is packaged.

---

## 3. Create the app (skip if it already exists)

- App name: **GaGa Chat: Messages & Calls**
- Default language: English (United States)
- App or game: **App**
- Free or paid: **Free**
- Declarations: accept the Developer Program Policies and US export laws.

---

## 4. Store listing

From `store-listing.md`:

- **App name** (30 char max): `GaGa Chat: Messages & Calls`
- **Short description** (80 char max) — copy the line marked "Short description".
- **Full description** (4000 char max) — copy the block marked "Full description".
- **App icon**: `icon-512.png` (512×512, 24-bit RGB, no alpha)
- **Feature graphic**: `feature-graphic-1024x500.png` (1024×500, 24-bit RGB, no alpha)
- **Phone screenshots**: 2–8 images, 320–3840 px, 16:9 to 9:16. Capture them
  with **Actions → Capture Play store screenshots** (patch `0004`), which boots
  an emulator, installs the signed release APK and writes real framebuffer
  PNGs. Never upload mock-ups; Play rejects them.
- **Category**: Communication
- **Contact email**: your verified Play contact email
- **Website**: https://gagachat.app
- **Privacy policy**: https://gagachat.app/privacy

Both graphics are generated, never hand-edited. Regenerate them from the Aurora
Noir brand tokens before uploading:

```bash
cd android-native/play
python3 make_icon.py
python3 make_feature_graphic.py
```

---

## 5. App content (all required before review)

| Section | Answer |
|---|---|
| Privacy policy | https://gagachat.app/privacy |
| App access | Provide a working test account + password in the "All functionality is restricted" flow |
| Ads | **No ads** |
| Content rating | Complete the questionnaire — see `CONTENT-RATING.md` |
| Target audience | 18+ (or 13+ if you prefer; the app has user-generated content and calls) |
| News app | No |
| COVID-19 apps | No |
| Data safety | See `DATA-SAFETY.md` |
| Government app | No |
| Financial features | **None** — do not declare wallet/money transfer |
| Health | No |
| Account deletion | https://gagachat.app/delete-account |

---

## 6. Upload the release

1. **Production → Create new release**.
2. Upload `GaGa-2.13.0-release.aab`.
3. Release name: `2.13.0 (93)`.
4. Release notes: paste the "What's new" block from `store-listing.md`
   (Play allows 500 characters per language).
5. **Save → Review release → Start rollout to Production**.

If Play warns "This APK or App Bundle is signed with the wrong key", go back to
step 1 — the upload key registered in Play Console does not match the key that
signed the bundle. Compare against `ci/release-signing-public.json` before
retrying; do not re-generate a key to "fix" it.

Before uploading, gate the artifact:

```bash
cd android-native
python3 ci/verify_play_upload.py --version 2.13.0 \
    --aab deliverables/GaGa-2.13.0-release.aab \
    --apk deliverables/GaGa-2.13.0-release.apk \
    --min-version-code 92
```

---

## 7. After the rollout starts

- Watch **Production → Release overview** for the review status (first review of
  a new app can take several days).
- Keep the staged rollout at 20% for 24 h, then raise it.
- The website download (https://gagachat.app/download) serves the direct APK.
  Deploy the updated hosting with:

  ```bash
  cd gaga
  firebase deploy --only hosting --project oumagachat
  ```

  and upload the APK to Supabase Storage at
  `gaga-app-releases/2.13.0/GaGa-2.13.0-release.apk` so the redirect resolves.
- **Publish the Play channel in the update registry.** Until this is done, the
  in-app updater will not prompt Play-installed users, because
  `hosting/public/app-updates/android.json` still has
  `channels.play.versionCode = 0`. Once the rollout is live:

  ```bash
  python3 hosting/mark_play_release.py \
      --version 2.13.0 --version-code 93 --track production --status completed
  ```

  Then deploy hosting. The client reads the per-channel code
  (`AppUpdateRepository.shouldOfferUpdate`), so a Play user is only prompted
  once this number is real — an unpublished rollout never nags anyone.
  Play-installed builds are sent to the listing, never to the website APK: Play
  re-signs with the managed deployment key, so a sideloaded website APK would be
  rejected with "App not installed".

---

## 8. Pre-flight numbers to sanity-check in the console

```
versionCode            93
versionName            2.13.0
minSdk                 26
targetSdk              36
APK SHA-256            <recompute after the signed build>
AAB SHA-256            <recompute after the signed build>
```

The artifact digests are intentionally left blank: they are properties of the
specific signed file, so any value written here would be stale the moment the
build is re-run. Record them from the build log with:

```bash
sha256sum deliverables/GaGa-2.13.0-release.aab deliverables/GaGa-2.13.0-release.apk
```
