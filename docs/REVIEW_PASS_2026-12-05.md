# Repository review pass — 2026-12-05

**Baseline:** `main@40f20ee` (2.9.1 / versionCode 83)
**Branch:** `fix/review-pass-null-safety-and-update-channel`
**Scope:** correctness and hardening only. No behaviour change for a user who is
already on 2.9.1, no version bump, no new feature flag.

This pass was run while the 2.9.1 App Bundle is waiting for the Play Console
upload window (blocked until 6 December). The goal was to clear the code-level
items that were still outstanding from
`docs/GAGA_ANDROID_ZIP_REVIEW_BACKLOG_2026-12-04.md` and the CI survey, without
touching anything that would invalidate the pending release.

## What changed

### 1. The in-app updater no longer accepts a mutable download alias

`core/data/.../updates/AppUpdateRepository.kt`

`GaGaUpdate.isInAppInstallable` used to be `channel == apk && url.startsWith("https://")`.
That accepted `https://gagachat.app/downloads/gaga-latest.apk` — the hosting
alias that resolves to *whichever object is newest at request time*. That alias
is exactly what produced the 2.8.24-under-a-2.9.0-manifest incident recorded in
the backlog: the registry advertised a digest that the served bytes could never
match.

The in-app installer is the one code path that turns a network response into
executable code, so it is now strict:

- HTTPS only,
- never a `/downloads/gaga-latest*` alias (`GaGaUpdate.isMutableDownloadAlias`),
- the path must end in `.apk` (query string and fragment ignored).

The SHA-256 check in `AppUpdateDownloader` is unchanged and still the last line
of defence; this change means the app never *starts* a download whose bytes it
cannot predict.

The browser fallback (`APK_DESTINATION`) also stopped pointing at the mutable
alias. It now points at `https://github.com/omarouma/GaGa/releases/latest`, which
is first-party and always shows the newest verified artifacts.

### 2. Removed unchecked `!!` from two render paths

- `core/ui/.../util/TimeFormat.kt` — `ThreadLocal<SimpleDateFormat>.get()` is
  `@Nullable` on the platform, so the six `get()!!` calls were unchecked
  promises that could only fail by throwing inside a Compose recomposition. They
  are replaced by one private `format(...)` helper that falls back to a one-shot
  formatter. The allocation-free fast path is unchanged.
- `core/model/.../SmartActionDraft.kt` — `parseTime` read the regex groups with
  `!!`. The groups are non-optional in the current pattern, but a future edit to
  `clock` would have turned a parse miss into an NPE during a chat render. It now
  degrades to "no time found".

### 3. New regression coverage

- `core/ui/src/test/.../util/TimeFormatTest.kt` — 9 tests. `TimeFormat` renders
  every chat bubble, conversation row, call-history row and day separator and had
  **no coverage at all**. The tests pin `Locale.US`, assert the documented
  fallbacks (minutes → clock time → "Yesterday" → date) and exercise the
  ThreadLocal fast path 1 000 times.
- `core/data/src/test/.../updates/AppUpdateVersionTest.kt` — extended from 3
  installability tests to 7, covering the mutable alias, a non-`.apk` HTTPS URL,
  a query string, and the alias detector itself.

### 4. Emulator OOM in the visual-check job

`android-native/ci/run_visual_checks.sh`

Run `47335989288` failed `:feature:chat`, `:feature:calls` and `:feature:qr`
with

```
java.lang.OutOfMemoryError: Failed to allocate a 2408 byte allocation
with 1392 free bytes ... target footprint 16777216, growth limit 16777216
```

16 777 216 bytes is 16 MiB — the AVD booted with a tiny
`dalvik.vm.heapgrowthlimit` because the emulator was started without an explicit
RAM size. That is a device property, not an application bug. The script now
raises the guest heap (`adb root` → `setprop dalvik.vm.heapgrowthlimit 256m`,
`dalvik.vm.heapsize 512m` → framework restart) before running any suite, and
trims the host side from a 3 GiB Gradle heap to 2 GiB with the Kotlin daemon
capped at 1 GiB, so the AVD has headroom on the same runner.

Both values are overridable via `GAGA_EMULATOR_HEAP_GROWTH_LIMIT` /
`GAGA_EMULATOR_HEAP_SIZE`. On an image that refuses `adb root` the script logs
that it is keeping the stock limits and continues — it never fails the job for
this reason.

## Verification

Run locally on the branch:

| Gate | Result |
| --- | --- |
| `verify_release_privacy.py` (includes Settings Truth) | passed |
| `python3 -m unittest discover -s android-native/ci` | 96 tests OK |
| `python3 -m unittest discover -s hosting/tests` | 26 tests OK |
| `check_integrity_pins.py` | passed |
| `verify_assetlinks.py` | 21 fingerprints, all attributable |
| `node --test supabase/functions/play-integrity/tests/integrity.test.mjs` | 28 pass, 0 fail |

The three edited Kotlin files were compiled with Kotlin 2.0.21 and their test
suites executed on a JDK 17 JVM outside Gradle, because this machine has no
Android SDK:

- `SmartActionDraftTest` — 11 tests OK
- `TimeFormatTest` — 9 tests OK
- `GaGaUpdate` installability contract — 7 tests OK

`run_visual_checks.sh` passes `bash -n`.

## Still blocked, and why

These are real failures but they cannot be fixed from this branch. The
installation token used here has no `workflows` permission, so any push that
touches `.github/workflows/**` is rejected by GitHub with
`refusing to allow a GitHub App to create or update workflow ... without 'workflows' permission`.
Verified twice on throwaway branches.

| Workflow | Failure | Fix (owner, in the workflow file) |
| --- | --- | --- |
| `android-repair` | asserts `backend-public.json` `project_id == 'oumagachat'` and `gcm_defaultSenderId == '545448312835'` | change to `'oumaga-chat-app'` / `'685284450078'` |
| `build-play-upload-candidate` | last run predates the keystore re-pin (`00c562b`, 2026-12-02) | re-run; it compares against `release-signing-public.json`, which now matches the active key |
| `gaga-play-ownership-verification` | needs a one-line verification snippet pasted from the Play Console | owner action |
| `publish-signed-android` | asserts the update manifest still advertises 2.9.0 | resolve together with the direct-download migration decision |
| `android-visual-check` | emulator OOM | addressed here in the script; needs one CI run to confirm |

A ready-made patch for the first row is kept at
`/workspace/signing/ci-release-workflow-fixes.patch`.

## Deliberately not changed

- **`hosting/public/app-updates/android.json` stays at 2.9.0 / 82.**
  *Superseded — see `CONSOLIDATION_2.9.1.md` §9.2.* The reasoning was correct
  (a 2.9.1 APK signed with the replacement key cannot install over a 2.9.0
  install: `INSTALL_FAILED_UPDATE_INCOMPATIBLE`), but freezing the registry was
  the wrong remedy because it also withheld the release from every install that
  *can* upgrade. The registry now advertises 2.9.1 and publishes
  `signingCertSha256`; the client compares it with the installed certificate and
  shows an explicit "uninstall, then install" warning instead of letting the
  user download 52 MB that Android will refuse. Play installs are unaffected
  because Play App Signing re-signs them.
- **The 10 `unattributed-legacy` App Link fingerprints stay.** Their own
  recorded reason says to remove them only *after* a Play release confirms no
  live install depends on them. 2.9.1 has not shipped yet.
- **No version bump.** These changes are non-behavioural hardening; they ride in
  the pending 2.9.1 / 83 build so the uploaded bundle and `main` stay identical.
