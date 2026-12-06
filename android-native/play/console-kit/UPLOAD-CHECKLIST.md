# GaGa 2.9.0 — Google Play Console upload checklist

Everything in this folder is what you upload or paste into Play Console.
Work top to bottom; step 1 is the one that can block everything else.

---

## 0. What is in this folder

| File | Where it goes in Play Console |
|---|---|
| `GaGa-2.9.0-release.aab` | Production → Create new release → Upload |
| `upload_certificate.pem` | Setup → App signing → Upload key certificate (only if you request an upload-key reset) |
| `icon-512.png` | Store listing → App icon (512×512, 32-bit PNG) |
| `feature-graphic-1024x500.png` | Store listing → Feature graphic (1024×500) |
| `screenshots/` | Store listing → Phone screenshots (2–8 images) |
| `store-listing.md` | Copy/paste source for name, short + full description, What's new |
| `DATA-SAFETY.md` | App content → Data safety |
| `CONTENT-RATING.md` | App content → Content rating questionnaire |
| `KEYSTORE-BACKUP.md` | Not uploaded — read it and back the keystore up today |

Release facts: package `gagachat.app`, versionName `2.9.0`, versionCode `82`,
minSdk 26 (Android 8.0), targetSdk 36, ABIs arm64-v8a + armeabi-v7a.

---

## 1. Signing — DONE, upload key reset accepted

The upload-key reset was requested and `upload_certificate.pem` was accepted by
Play Console on 2026-12-03. Play will now accept `GaGa-2.9.0-release.aab`.

Three distinct certificates are now in play. Keep them straight:

| Certificate | SHA-256 | Signs what |
|---|---|---|
| **Upload key** (`release.jks`, alias `gaga-release`) | `89:19:44:84:…:5B:40` | the AAB you upload, and the APK on gagachat.app |
| **Play App Signing key** (Google-held, `deployment_cert.der`) | `E1:7E:C9:98:…:CC:31` | the APKs Google actually delivers to users |
| ~~App Distribution test cert~~ | ~~`D8:C4:C3:EE:…:DD:B8`~~ | **retired** — AAB withdrawn from App Distribution |

Two live identities remain, plus the fingerprint from the Play Console Digital
Asset Links snippet (`21:B8:D9:BF:…:92:55`) and the hybrid classical/PQC pair.
`hosting/public/.well-known/assetlinks.json` now serves 17 fingerprints, all
documented in `android-native/ci/assetlinks-trust.json`.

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
| `FE:C7:D8:1D:74:38:AB:E6:3D:A2:B3:70:3B:70:AA:59:22:0B:95:61` | upload key | APKs sideloaded from gagachat.app |
| ~~`10:DE:83:96…:5C:B4`~~ | App Distribution (retired) | unused — safe to delete in Firebase |

### Follow-up: capture the OAuth client IDs

Firebase issues a **new OAuth client_id for every fingerprint**. Those ids cannot
be guessed, so the repo tracks the new hashes as *pending* in
`android-native/ci/backend-public.json` and the build still uses the older
`google-services.json`.

Once the console shows all three fingerprints:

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
- **App icon**: `icon-512.png`
- **Feature graphic**: `feature-graphic-1024x500.png`
- **Phone screenshots**: 2–8 images, 320–3840 px, 16:9 to 9:16. See
  `screenshots/README.md` — these must be captured from the real release build.
- **Category**: Communication
- **Contact email**: your verified Play contact email
- **Website**: https://gagachat.app
- **Privacy policy**: https://gagachat.app/privacy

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
2. Upload `GaGa-2.9.0-release.aab`.
3. Release name: `2.9.0 (82)`.
4. Release notes: paste the "What's new" block from `store-listing.md`
   (Play allows 500 characters per language).
5. **Save → Review release → Start rollout to Production**.

If Play warns "This APK or App Bundle is signed with the wrong key", go back to
step 1 — the upload-key reset has not completed yet.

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
  `gaga-app-releases/2.9.0/GaGa-2.9.0-release.apk` so the redirect resolves.

---

## 8. Pre-flight numbers to sanity-check in the console

```
versionCode            82
versionName            2.9.0
minSdk                 26
targetSdk              36
APK SHA-256            2c3854eb7a2d389b3a7c447b2a5937cfd06a3fb3c380229ca06831e58ea2ec3c
AAB SHA-256            741d9c1348fcb2c0a70547b008ac7293d200200cec7feabc299ac0b7d4dc5527
```
