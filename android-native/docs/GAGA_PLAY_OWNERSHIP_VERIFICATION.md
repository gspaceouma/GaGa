# Google Play ownership proof for gagachat.app

The Play Console dialog **Android developer verification → Sign and upload an APK** is not the normal Play testing/release channel. It asks for a specially signed APK that includes a one-time account identifier inside `assets/adi-registration.properties`.

## One-time setup (repository owner only)

1. Open the Google Play verification dialog for `gagachat.app`, ensure its fingerprint matches `A5:1B:98:41:77:9B:2B:CF:D6:55:A4:69:04:CA:77:35:35:54:14:F2:B0:84:2D:69:09:81:BF:68:D6:20:20:E9`.
2. Tap **Copy** beside the snippet. The image is insufficient to reconstruct it reliably. Do not type it from a screenshot or add it to a public PR.
3. In repository **Settings → Secrets and variables → Actions**, configure the **five** secrets:
   - `GAGA_ADI_REGISTRATION_SNIPPET`: the exact copied Google snippet (without added quotation marks or whitespace).
   - `GAGA_RELEASE_KEYSTORE_BASE64`: base64 contents of the existing release keystore, not a newly generated key.
   - `GAGA_RELEASE_STORE_PASSWORD`
   - `GAGA_RELEASE_KEY_ALIAS`
   - `GAGA_RELEASE_KEY_PASSWORD`
4. This workflow must be merged to the repository **default branch** before GitHub makes the manual **Run workflow** control available. It is isolated to this verification purpose and does not merge or publish the GaGa 2.8.19 source to production.
5. Go to GitHub **Actions → GaGa Play package ownership verification → Run workflow**. The workflow is manually triggered only. It checks out the **tested and pinned** GaGa 2.8.19 commit `b9ea1c13287346a1e92734801106be2c566c09c0` (PR #169), injects the snippet into APK assets on the runner, builds, validates matching signing certificate and package, then uploads a proof-only artifact.
6. Download the `GaGa-Play-Package-Ownership-Verification` artifact, extract the zip and upload `GaGa-ADI-Ownership-Verification.apk` to the **Sign and upload an APK** Google Play verification dialog. Tap **Submit**.
7. Delete `GAGA_ADI_REGISTRATION_SNIPPET` from repository secrets when the proof has been accepted, and remove downloaded proof APK copies from shared storage if no longer needed.

## Failure safety
- The workflow fails if any secret is missing or the keystore's SHA-256 does not match the registered certificate. Never alter the pin to force success.
- The proof APK is valid only for **Android developer ownership verification**, not production distribution. It must not be uploaded to an app testing/release track.
- Do not send JKS files, private keys, signing passwords, Google account tokens or recovery secrets through chats or public repository files.
- If the key was delegated to a distribution platform, follow Google's alternate proof-of-ownership instructions; this workflow requires direct access to the matching signing private key.
- This workflow does **not** change the installed APK for existing customers or finish Firebase/Google sign-in setup.

Google instructions: https://support.google.com/googleplay/android-developer/answer/16761055
