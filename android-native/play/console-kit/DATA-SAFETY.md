# Data safety declaration — GaGa Chat 2.14.0 (versionCode 94)

Fill this in at **Play Console → App content → Data safety**. Every answer below
matches what the shipped build actually does; do not add categories the app does
not use, because a mismatch is a policy violation.

## 1. Overview answers

| Question | Answer |
|---|---|
| Does your app collect or share any of the required user data types? | **Yes** |
| Is all of the user data collected by your app encrypted in transit? | **Yes** — all traffic is HTTPS/TLS 1.2+ to Firebase and to the GaGa API |
| Do you provide a way for users to request that their data be deleted? | **Yes** — in-app: Me → Settings → Account → Delete account; web: https://gagachat.app/account-deletion |
| Do you have a privacy policy? | **Yes** — https://gagachat.app/privacy |
| Are you a member of the Play Families programme? | **No** |
| Has your app been independently validated against a global security standard? | **No** |

## 2. Data types collected

For each row: *Collected* = transmitted off the device. *Shared* = passed to a
third party. *Optional* = the user can use the app without providing it.

| Data type | Collected | Shared | Optional | Ephemeral | Purpose | Notes |
|---|---|---|---|---|---|---|
| Name | Yes | No | No | No | Account management, app functionality | Display name shown to contacts |
| Email address | Yes | No | Yes | No | Account management, authentication | Firebase Auth email/Google sign-in |
| Phone number | Yes | No | Yes | No | Account management, authentication | Only if phone sign-in is used |
| User IDs | Yes | No | No | No | Account management, app functionality | Firebase UID |
| Profile photo | Yes | No | Yes | No | App functionality | Uploaded by the user |
| Approximate location | Yes | No | Yes | No | App functionality | Only when the user taps “share location” in a chat; coarse, one-shot |
| Precise location | No | — | — | — | — | The app never requests `ACCESS_FINE_LOCATION` for background tracking |
| Contacts | Yes | No | Yes | No | App functionality | Only after the user taps “find friends”; hashed locally, never uploaded in bulk |
| Messages (in-app) | Yes | No | No | No | App functionality | Chat messages, stored in Firebase Realtime Database |
| Photos and videos | Yes | No | Yes | No | App functionality | Chat attachments chosen by the user |
| Audio (voice notes / calls) | Yes | No | Yes | No | App functionality | Voice notes and call media |
| App interactions | Yes | No | No | No | Analytics, app functionality | Screen views and feature usage |
| Crash logs | Yes | No | No | No | Analytics | Firebase Crashlytics |
| Diagnostics | Yes | No | No | No | Analytics | Performance and error diagnostics |
| Device or other IDs | Yes | No | No | No | Analytics, fraud prevention | Firebase installation ID, FCM token |

## 3. Data types explicitly **not** collected

Financial info, health and fitness, browsing history, calendar, SMS/MMS, call
logs, web browsing history, installed-app list, and any advertising identifier.
The app contains **no advertising SDK** and no ad ID permission.

## 4. Data handling practices

- **Encrypted in transit:** yes, TLS for every network call.
- **Deletion request:** yes, in-app and via the web form above. Deleting an
  account removes the profile record, chat membership records, and the auth
  identity; messages the user sent to other people remain visible to those
  recipients, which is disclosed in the privacy policy.
- **Data retention:** account data is retained while the account exists and for
  up to 30 days in backups after deletion.
- **Children:** the app is not directed to children under 13; the target
  audience is 18+.

## 5. Third parties that receive data

Firebase (Google) — Authentication, Realtime Database, Cloud Messaging,
Crashlytics, Analytics. Google Play services for sign-in. No data brokers, no
advertising networks, no analytics resale.

## 6. Permissions declared in the manifest and why

| Permission | Why |
|---|---|
| `INTERNET`, `ACCESS_NETWORK_STATE` | Core messaging |
| `POST_NOTIFICATIONS` | Message and incoming-call notifications |
| `CAMERA` | QR scanning and in-chat photo capture |
| `RECORD_AUDIO` | Voice notes and voice/video calls |
| `READ_MEDIA_IMAGES` / `READ_MEDIA_VIDEO` (API 33+) | Choosing chat attachments |
| `ACCESS_COARSE_LOCATION` | One-shot location sharing in chat |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE`, `FOREGROUND_SERVICE_CAMERA`, `FOREGROUND_SERVICE_PHONE_CALL` | Keeping an active call alive |
| `USE_FULL_SCREEN_INTENT` | Incoming-call full-screen UI |
| `VIBRATE` | Call and message alerts |

No `ACCESS_BACKGROUND_LOCATION`, no `QUERY_ALL_PACKAGES`, no `READ_SMS`.
