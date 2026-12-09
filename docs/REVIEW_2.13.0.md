# GaGa 2.13.0 — full review, remaining improvements, and Play Store readiness

Branch: `release/2.13.0-play-publish`
Base: `32f5737` (merge of `release/play-store-publishable-2.12.0`)
Version under review: **2.13.0, versionCode 93**, `applicationId gagachat.app`

This document is the record of a complete review pass over the GaGa Android
client, the changes that pass produced, and an honest statement of where the
Google Play submission stands. Every number and claim below was read out of the
working tree or produced by a command in this session; nothing is estimated.

---

## 1. What the app actually is

GaGa Chat is a native Android messaging and calling client, not a wrapper. The
tree at this commit holds **521 Kotlin files totalling 78,256 lines** across
**27 Gradle modules**, with **40 Compose screens** and **36 ViewModels**. Test
coverage is **88 JVM unit-test files** plus **22 instrumented test files**. The
module graph is a conventional feature/core split: `core:common`, `core:model`,
`core:database`, `core:network`, `core:data`, `core:ui`, `core:firebase`, then
twelve `feature:*` modules (onboarding, auth, home, chat, contacts, people,
groups, qr, wallet, calls, profile, settings) and two `sync:*` modules (outbox,
workers). The application module is thin — it wires navigation, the FCM service,
and the foreground-service declarations.

The backend is Supabase (`fcjgbbmfqdkucfpqjxae`) for PostgREST, Realtime, Storage
and GoTrue, with Firebase (`oumaga-chat-app`) layered on for Messaging,
Analytics and Crashlytics. Voice and video run over LiveKit as a WebRTC SFU,
with call signalling carried on Supabase Realtime broadcast topics rather than a
separate socket server. That is a defensible architecture: it keeps the
signalling path inside the same authenticated transport as chat, and it means a
call and a message share one auth token and one reconnect story.

Build configuration is Kotlin 2.0.21, AGP 8.10.1, Gradle 8.11.1, JDK 17,
`minSdk 26`, `targetSdk 36`, `compileSdk 36`, ABIs restricted to `arm64-v8a` and
`armeabi-v7a`.

---

## 2. Method

The review ran in five passes, each of which had to produce evidence rather than
opinion.

The first pass read the repository's own backlog documents, the Play console kit
under `android-native/play/`, and the signing registry at
`android-native/ci/signing-identities.json`, to establish what the project
already believed about itself. The second pass audited the manifest, the
permission set, the network security configuration, the backup rules, the R8 and
resource-shrinking configuration, the signing wiring, and the versioning
plumbing. The third pass cross-referenced every settings key in the
`SettingsEffects` registry against the code that is supposed to consume it,
grepping the whole of `android-native` and `supabase` while deliberately
excluding `feature/settings` and the registry file itself, because a key that is
only read by the settings UI is not implemented — it is a decoration. The fourth
pass checked the hosting site, the update manifest, and the release policy that
guards them. The fifth pass probed the Google Play Developer API with the
supplied service account to find out whether an automated upload was possible at
all.

Two gates were run continuously as a safety net: `ci/check_settings_truth.py`,
which fails the build on an unregistered key, a `LIVE` key with no production
consumer, a fake switch, or a missing `SettingsEffects.isLive()` guard; and
`ci/verify_release_privacy.py`, which scans the tracked tree for leaked
credentials.

---

## 3. Findings, and what changed

### 3.1 The settings registry had drifted out of date

The registry is the project's honesty mechanism. Each of the **109** keys
declares itself either `LIVE` — meaning something outside the settings screen
actually reads it and changes behaviour — or `PLANNED`, meaning the switch is
visible but inert. Before this pass the registry claimed **9 `LIVE` and 100
`PLANNED`**.

That was wrong in five places. `calls.lowDataMode`, `calls.mirrorSelfView`,
`calls.qualityWarnings` and `calls.speakerDefault` were all marked `PLANNED`
even though `CallViewModel.observeCallPreferences` already feeds every one of
them into either `LiveKitCallManager` or `ActiveCallScreen`. The switches worked;
the registry was simply never updated when the call settings were wired. Leaving
them `PLANNED` is not a harmless bookkeeping error — it teaches whoever reads the
registry that call quality settings do nothing, which is the opposite of true,
and it means the `check_settings_truth.py` guard was validating a fiction.

All five are now `LIVE` with their consumer named in the registry entry, for
example `"CallViewModel.observeCallPreferences -> LiveKitCallManager.lowDataMode"`.

### 3.2 Call waiting was stored, surfaced, and never enforced

This was the one genuine functional gap the review found. `calls.callWaiting`
was `LIVE` in the registry and had a real consumer — but the consumer only read
the flag into UI state. Nothing in the incoming-call path consulted it. A user
who turned call waiting off still had a second call ring over the top of the
first, which is exactly the behaviour the switch promises to prevent.

The fix is in `CallViewModel.prepareIncomingCall`. When a call arrives while the
device is already `CONNECTED`, `CONNECTING` or `OUTGOING_RINGING`, and
`callWaitingEnabled` is false, the view model now calls a new private
`declineAsBusy` helper instead of proceeding. That helper joins the call topic,
resolves the peer through `conversationRepository.observeConversation(...)`
guarded by `withTimeoutOrNull(5_000L)` so a slow conversation fetch cannot wedge
the caller, sends a `CallSignal` of kind `BUSY`, and then leaves the call in a
`finally` block so the local room state is cleaned up whether or not the signal
landed. The remote side therefore gets a proper busy signal and a clean
teardown rather than a ringing call that silently goes nowhere.

### 3.3 "Confirm before removing a friend" was cosmetic

`people.confirmRemoveFriend` had no consumer outside the settings screen. The
switch existed, persisted, and changed nothing: removing a friend always showed
the confirmation dialog. It is now read in both places where a friend can be
removed. `PeopleViewModel` and `ChatInfoViewModel` each expose a
`confirmRemoveFriend: StateFlow<Boolean>` derived from `SettingsToggleStore`,
defaulting to `true` and collected with `WhileSubscribed(5_000)` so the
subscription does not outlive the screen. `PeopleScreen` now routes
`onRemove` through the flag — confirmation dialog when on, immediate
`viewModel.removeFriend` when off — and `ChatInfoScreen` does the same for its
management action. The registry entry is `LIVE` with the consumer named.

The registry now reads **15 `LIVE` and 94 `PLANNED`**, and
`check_settings_truth.py` passes against that state.

### 3.4 The Play channel in the update manifest could never become non-zero

`hosting/public/app-updates/android.json` carries two independent channels:
`channels.apk` for the direct-download APK and `channels.play` for the Play
listing. `channels.play.versionCode` has been `0` for the entire history of the
file, and the URL pointed at the site's own `/download` page rather than at
Play. The reason is structural: `hosting/prepare_android_release.py` owns
`channels.apk` and rewrites it from verified bytes, but nothing in the repository
was ever allowed to write `channels.play`. The in-app updater therefore had no
way to learn which build Play was serving, and would keep offering a direct APK
download to users who installed from Play.

The fix is `hosting/mark_play_release.py`, which is now the single legitimate
writer of that channel. It validates that the version name is three-part
semver and the version code a positive integer, that the track is one of
`internal`, `alpha`, `beta`, `production` and the status one of `draft`,
`inProgress`, `completed`, `halted`; it refuses to move the channel backwards to
a lower version code; it deep-copies the manifest so a failed validation cannot
leave a half-written document; and it always writes the canonical
`https://play.google.com/store/apps/details?id=gagachat.app` listing URL. It is
covered by ten tests in `hosting/tests/test_mark_play_release.py`, including the
backwards-move refusal, the foreign-package refusal, and the disk round-trip
that must end in exactly one trailing newline.

Critically, the checked-in manifest still says `versionCode: 0`. That is
correct and deliberate. No Play upload has happened, so writing `93` by hand
would be a lie in the one file the updater trusts. The value is set by the
publish workflow, by this script, only after Play has actually accepted a build.

### 3.5 There was no automated path from a green build to a Play track

The repository could build a signed AAB, but getting it onto a Play track was a
manual console operation with no guard rails. That is where release mistakes
happen: the wrong `versionCode`, a `userFraction` on a track that does not
accept one, a partial rollout left in `draft` so it never reaches users.

Two new pieces close this. `android-native/ci/play_upload.py` encodes Play's
release rules directly — a `userFraction` is only legal on `production`, and a
partial production rollout must be `inProgress` rather than `draft` or
`completed` — refuses to commit an edit whose stored `versionCode` differs from
the build's, and translates the four HTTP failures an operator will actually hit
into the console screen that fixes them: 403 names the Release manager role and
the Users and permissions page, 401 names the
`GAGA_PLAY_SERVICE_ACCOUNT_JSON` secret, 404 names the Play Console app record,
and 400 names the `versionCode` and the upload key. Eighteen tests in
`ci/test_play_upload.py` cover the release-rule matrix, the error translation,
and credential loading.

The workflow itself ships as patch `0003`, because the GitHub App token used for
this work has no `workflows` scope and cannot push to `.github/workflows/`. The
patch adds `publish-to-play.yml`, a seventeen-step `workflow_dispatch` workflow
that reads the version and the pinned upload identity from
`signing-identities.json` (asserting the identity is `verified` and lists
`play_upload` in `applies_to`), restores the keystore from the four repository
secrets and verifies its SHA-256 against the pin, runs the release unit tests,
builds `:app:bundleRelease`, verifies the AAB certificate and `jarsigner
-verify`, runs `ci/verify_play_upload.py --min-version-code 92`, and only then
calls `ci/play_upload.py` — and only when `dry_run` is `false`, which is the
default-safe setting. After a successful upload it records the accepted release
through `mark_play_release.py` and commits the manifest change back to the
branch, which is the only way `channels.play` ever becomes non-zero.

### 3.6 Store screenshots were a manual, device-dependent chore

Play requires real screenshots of the running app, and the repository had only
instructions for taking them by hand on a physical device. That is the kind of
task that silently blocks a release for weeks.

`android-native/ci/ui_driver.py` drives the app over adb by finding controls
through the accessibility tree rather than by hard-coded coordinates, so it does
not break when the layout shifts. Its pure surface — `parse_nodes`, `centre`,
`find_node` — is unit-tested with fifteen tests in `ci/test_ui_driver.py`,
including the six-pass matching order (exact text, case-folded text, exact
content description, case-folded content description, substring in text,
substring in content description), the rule that disabled nodes are never
returned, and the `%s` escaping that lets an email address with spaces survive
`adb shell input text`.

`android-native/ci/capture_store_screenshots_ci.sh` uses that driver to launch
the package, capture the launch screen, sign in with `GAGA_TEST_EMAIL` and
`GAGA_TEST_PASSWORD` if they are present, wait up to ninety seconds for the
Chats tab, and capture the four main tabs plus an optional dark-mode shot, each
normalised to 1080×1920 by scaling to cover and centre-cropping. Patch `0004`
adds `capture-play-screenshots.yml`, which builds the signed release APK, boots
a `pixel_5` x86_64 emulator with KVM enabled, installs the APK, disables
animations, runs the capture script, validates the PNG dimensions with Pillow,
and uploads the images as an artifact.

---

## 4. Play policy posture

The manifest is clean for a Play submission and I want to be specific about why,
because "no policy issues" is the sort of claim that is usually unearned.

There is no `REQUEST_INSTALL_PACKAGES`, so the app cannot prompt users to
install arbitrary APKs — which matters, because the app does have an in-app
updater that downloads its own APK. There is no `QUERY_ALL_PACKAGES`. There is no
broad storage permission: no `READ_EXTERNAL_STORAGE`, no
`WRITE_EXTERNAL_STORAGE`, no `MANAGE_EXTERNAL_STORAGE`, no
`READ_MEDIA_IMAGES`/`VIDEO`/`AUDIO`. Media is exchanged through the system photo
picker and `FileProvider`, which is the pattern Play expects.

The declared permissions are all functional and all justified by a feature a
user can see: `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE` for
transport and the wifi-only-upload setting; `CAMERA` and `RECORD_AUDIO` for
calls and media capture, with the `android.hardware.camera` and
`android.hardware.microphone` features declared so the listing filters
correctly; the `FOREGROUND_SERVICE_*` family (`CAMERA`, `LOCATION`,
`MEDIA_PROJECTION`, `MICROPHONE`, `PHONE_CALL`) for ongoing calls and screen
sharing; `MANAGE_OWN_CALLS` and `USE_FULL_SCREEN_INTENT` for the calling
experience; `POST_NOTIFICATIONS` for messaging; `READ_CONTACTS` for contact
discovery, which is a sensitive permission and must be covered by the Data Safety
form; `BLUETOOTH`/`BLUETOOTH_CONNECT` for audio routing; `VIBRATE`,
`WAKE_LOCK`, `MODIFY_AUDIO_SETTINGS`, `REORDER_TASKS`; and
`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, which is the one declaration that
attracts review attention and is defensible only because a messaging app that
stops receiving calls when the device dozes is broken. The Data Safety document
under `android-native/play/console-kit/DATA-SAFETY.md` already declares contacts
and location.

`allowBackup` is `false`, with `dataExtractionRules` and `fullBackupContent`
still declared so the exclusion is explicit rather than incidental — a chat app
should not hand its message database to a cloud backup. `networkSecurityConfig`
sets `cleartextTrafficPermitted="false"` at the base config with system trust
anchors only, so every Supabase, Firebase and LiveKit connection is TLS and
there is no debug-only trust anchor leaking into release.

---

## 5. Release engineering

R8 is on for release with `proguard-android-optimize.txt` plus the project's own
rules, and resource shrinking runs as a second pass. There is a deliberate
escape hatch, `-PgagaSkipMinify=true`, for build hosts that cannot give R8 the
roughly 3.5 GB of resident memory the full graph needs — LiveKit, Firebase and
`material-icons-extended` together are heavy — and the comment in
`app/build.gradle.kts` says plainly that CI and release owners build with
shrinking on. That is the right shape: a documented, opt-in degradation rather
than a silent one.

Signing is wired so the repository stays secret-free. The release signing config
reads `GAGA_RELEASE_STORE_FILE`, `GAGA_RELEASE_STORE_PASSWORD`,
`GAGA_RELEASE_KEY_ALIAS` and `GAGA_RELEASE_KEY_PASSWORD` from Gradle properties
or the environment, and if the keystore is absent the release build is left
unsigned rather than failing — which is what makes CI dry runs possible. All
three signing schemes (v1, v2, v3) are enabled for installer compatibility.

The version bump to **2.13.0 / versionCode 93** is applied in
`android-native/app/build.gradle.kts`, `README.md` and
`android-native/CHANGELOG.md`, and `ci/test_release_version_consistency.py`
asserts those three agree. It passes.

Two build details are worth noting because they are easy to get wrong. The ABI
filter is restricted to `arm64-v8a` and `armeabi-v7a`, which drops the x86
emulator binaries LiveKit ships and keeps the artifact small; the emulator
screenshot workflow therefore installs the release APK on an x86_64 emulator
through the ARM translation layer, which is slower but works. And
`bundle { language { enableSplit = false } }` is set deliberately: the app
applies the user's language at runtime through `LocaleHelper.wrap` in
`attachBaseContext`, so if Play were allowed to split languages the in-app
picker would fall back to English for any language Play stripped. Lint flags
this as `AppBundleLocaleChanges`; the suppression is correct.

The `google-services.json` handling is also sound. `ci/prepare.py` generates it
from the verified public configuration in `ci/backend-public.json`, and
`app/build.gradle.kts` throws a `GradleException` if a release build is attempted
without it, with an error message that explicitly warns against substituting a
Firebase Admin SDK service-account JSON. That prevents the specific mistake of
shipping a build with FCM silently disabled, and it prevents a service-account
key from ever reaching an APK.

---

## 6. What is still `PLANNED`, and why that is honest

Ninety-four keys remain `PLANNED`. They are not a to-do list someone forgot; they
are the visible surface of a product roadmap, and the registry's job is to make
sure the UI never claims they work. The clusters are `ai.*` (assistants,
summaries, suggested replies), `routines.*` (habits, focus, morning and evening
review), `safe.*` (location sharing, check-ins, SOS), `widgets.*` (home-screen
widgets), `search.*` (advanced filters and saved searches), `trust.*` (spam
filtering, scam warnings, URL warnings), `dashboard.*` (layout and density
preferences), `devices.*` (multi-device sync policy), and a handful of stragglers
in `calls.*`, `chats.*`, `network.*` and `people.*`.

`calls.bluetooth`, `calls.unknownCallers`, `calls.noiseCancellation` and
`calls.missedFollowUp` stay `PLANNED` because none of them is wired to a real
audio-routing, call-screening, noise-suppression or follow-up pipeline.
`chats.saveToGallery` stays `PLANNED` because saving received media to the
gallery needs a scoped-storage write path that does not exist yet.
`people.contactSync`, `people.autoRejectRepeated` and `people.favoriteAlerts`
stay `PLANNED` for the same reason: no sync worker, no rejection ledger, no
alert channel. Promoting any of these without a consumer would defeat the guard
that `check_settings_truth.py` exists to enforce, and the guard would fail the
build if I tried.

---

## 7. Verification

Everything below was run in this session and passed.

| Gate | Result |
| --- | --- |
| `python3 -m pytest -q ci/` (android-native) | 204 passed, 41 subtests passed |
| `python3 -m pytest -q hosting/tests/` | 52 passed, 21 subtests passed |
| `ci/test_release_version_consistency.py` | 3 passed |
| `ci/test_play_upload.py` | 18 passed, 10 subtests passed |
| `ci/test_ui_driver.py` | 15 passed, 4 subtests passed |
| `hosting/tests/test_mark_play_release.py` | 10 passed |
| `ci/check_settings_truth.py` | passed |
| `ci/verify_release_privacy.py` | passed (tracked working tree only) |
| `ci/check_schema_coverage.py` | passed |
| `bash -n` on both capture scripts | OK |
| `yaml.safe_load` on both workflow drafts | OK (17 and 12 steps) |
| `git apply --check` on patches 0003, 0004, 0005 | all apply cleanly |

The Kotlin changes cannot be compiled in this sandbox — there is no JDK, no
Android SDK and no emulator here, on two CPUs and three gigabytes of RAM. They
are compiled by `android-repair.yml` on the pull request, which is why the branch
must be pushed and the PR opened before the change can be called verified at the
bytecode level. Patch `0005` adds the two new Python suites to that workflow so
the upload helper and the UI driver are checked on every run.

---

## 8. Where the Play submission actually stands

I could not complete the upload, and it is important to be precise about why
rather than to imply the release is blocked by anything in the code.

The supplied service account
(`oumaga-chat-app-firebase-adminsdk-fbsvc-7add8eec34.json`) is a Firebase Admin
SDK credential, not a Play Developer API credential. When used against the
Android Publisher API it returns **403 PERMISSION_DENIED**. It has no grant in
Play Console, and no amount of retrying changes that; it needs to be invited as a
release manager on the app in Play Console, or a different service account needs
to be created there and its JSON supplied. That is the single blocking
credential.

The GitHub App token used for this work cannot dispatch workflows (403 on
`gh workflow run`), cannot list repository secrets (403), cannot read Actions
artifacts, and cannot push to `.github/workflows/`. That is why the three
workflows ship as patches under `docs/patches/` following the repository's
existing convention, and why the signing secrets must be added by the owner
following `ADD_TO_GITHUB.md`.

Beyond credentials, four items are owner actions that cannot be automated from
any sandbox: the Play Console app record for `gagachat.app` must exist and be
confirmed; a new personal developer account must run a closed test with twelve
testers for fourteen continuous days before it can apply for production access;
the Data Safety, Content Rating and store listing forms must be submitted by the
account holder; and the screenshots must be captured by running patch `0004`
with real test credentials, because the capture script needs an account that can
sign in.

The checked-in `channels.play.versionCode` remains `0` for the same reason. It
becomes `93` only when `publish-to-play.yml` runs with `dry_run: false` and Play
accepts the build.

What is delivered instead is everything up to that boundary: a reviewed,
improved, version-bumped branch with all local gates green; a CI-verified build
path for signed APK and AAB; an automated Play upload workflow with the release
rules encoded and tested; an automated screenshot path; a single legitimate
writer for the Play channel in the update manifest; and the owner runbook under
`android-native/play/console-kit/UPLOAD-CHECKLIST.md`, which now documents both
the automated and the manual route onto a track.
