# Keystore backup & recovery — GaGa Chat release identity

> **Read this before you upload anything.** The signing key is the single most
> valuable file in this project. If you lose it you cannot ship an update to the
> existing install base. Back it up today, in at least two physically separate
> places.

## 1. What you have

| Item | Value |
|---|---|
| Keystore file | `release.jks` (also delivered as `gaga-keys/release.jks` in the workspace) |
| Key alias | `gaga-release` |
| Key algorithm | RSA 4096-bit |
| Validity | 2026-12-03 → 2054-04-20 |
| Distinguished name | `CN=GaGa Chat, OU=Mobile, O=GaGa, L=Khartoum, C=SD` |
| Store password | stored in `keystore.pass` (single line, no newline) |
| Key password | **same as the store password** |
| SHA-256 fingerprint | `89:19:44:84:E9:93:21:40:24:C8:6A:F4:22:C9:71:53:AB:C4:75:D7:68:B8:1C:11:B1:E2:FF:CA:CA:01:5B:40` |
| SHA-1 fingerprint | `FE:C7:D8:1D:74:38:AB:E6:3D:A2:B3:70:3B:70:AA:59:22:0B:95:61` |

Verify any copy of the keystore with:

```bash
keytool -list -v -keystore release.jks -alias gaga-release
```

The SHA-256 line printed must match the table above character for character.
If it does not, you are holding the wrong file.

## 2. Back it up — do all four

1. **Encrypted archive on offline media.** Create a password-protected archive
   and copy it to two USB sticks that live in different buildings:

   ```bash
   tar czf gaga-keystore-backup.tar.gz release.jks keystore.pass
   gpg --symmetric --cipher-algo AES256 gaga-keystore-backup.tar.gz
   # produces gaga-keystore-backup.tar.gz.gpg — copy this to both USB sticks
   ```

2. **Password manager.** Store the store password and the GPG passphrase as two
   separate entries in a password manager that at least two people can reach.
   Never store the password in the same place as the keystore.

3. **Encrypted cloud object.** Upload `gaga-keystore-backup.tar.gz.gpg` to a
   private bucket (S3, GCS, Supabase Storage) with versioning and MFA-delete
   enabled. Do **not** put it in the public `gaga-app-releases` bucket.

4. **A sealed envelope with a lawyer or co-founder.** Written on paper: alias,
   store password, key password, SHA-256 fingerprint, and where the archive
   lives. Paper survives dead disks.

## 3. What NOT to do

- Do not commit `release.jks` or `keystore.pass` to the GaGa repo. They are
  git-ignored; keep it that way.
- Do not email the keystore or the password.
- Do not store it only on the machine that built the release.
- Do not regenerate the keystore “to be safe”. A new key means a new app
  identity for Play, and every existing install can no longer be updated.

## 4. Play App Signing — the safety net

When you create the app in Play Console, **opt in to Play App Signing**. Google
then holds the real *app signing key* and your `release.jks` becomes the
*upload key*. If the upload key is ever lost, you request an upload-key reset in
Play Console and keep your install base — no new app listing required.

With Play App Signing the certificate Play uses to sign the delivered APK is
Google's, not yours, and the SHA-1 that must be registered in Firebase for
Google Sign-In is the one shown at **Play Console → Release → Setup → App
signing → App signing key certificate**, not the SHA-1 of `release.jks`. Register
**both** SHA-1 values in Firebase to be safe.

## 5. Recovering from a lost upload key

1. Play Console → your app → **Release → Setup → App signing**.
2. Click **Request upload key reset**.
3. Generate a new keystore:

   ```bash
   keytool -genkeypair -v -keystore upload2.jks -alias gaga-release \
     -keyalg RSA -keysize 4096 -validity 10000 \
     -dname "CN=GaGa Chat, OU=Mobile, O=GaGa, L=Khartoum, C=SD"
   ```

4. Export the new public certificate and upload it:

   ```bash
   keytool -export -rfc -keystore upload2.jks -alias gaga-release -file upload_certificate.pem
   ```

5. Google reviews the request (usually 1–2 business days), then you can upload
   builds signed with `upload2.jks`.
6. Add the new SHA-1 to Firebase → Project settings → Your apps → Android app →
   Add fingerprint, then download a fresh `google-services.json`.

## 6. Emergency checklist

- [ ] `release.jks` archived and GPG-encrypted
- [ ] Archive on two offline USB sticks in two locations
- [ ] Passwords in a shared password manager, separate entries
- [ ] Encrypted copy in a private cloud bucket with versioning
- [ ] Paper copy sealed and stored off-site
- [ ] SHA-256 fingerprint recorded here and in `ci/signing-identities.json`
- [ ] Play App Signing enabled at app creation
- [ ] Both SHA-1 values registered in Firebase
- [ ] A restore test performed: decrypt the archive on a clean machine and run
      `keytool -list -v` against it
