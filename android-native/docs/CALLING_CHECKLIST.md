# GaGa calling feature checklist — implementation status

This is the calling/QA checklist for the native Android app, mapped to the code
that implements each item. **An item is only "done" when the code exists *and*
it has been exercised on a real device** — the "Status" column is deliberately
conservative, because emulators do not reproduce Doze, OEM battery killers, or
real radio hand-off.

Legend: **✅ implemented** · **⚠️ implemented, needs device verification** ·
**❌ not implemented**

| # | Checklist item | Status | Where |
|---|---|---|---|
| 1 | One-to-one audio calling | ✅ | `feature/calls/.../call/LiveKitCallManager.kt` — `isVideo = false` path builds audio-only `RoomOptions`; `setMicrophoneEnabled` publishes a mic track |
| 2 | Network recovery — restore connectivity | ⚠️ | `LiveKitCallManager.startNetworkWatch()` + `DefaultReconnectPolicy`; `CallUiState.networkRecovering` → "Reconnecting…" in `ActiveCallScreen.statusText()` |
| 3 | Background synchronization — recover missed events | ⚠️ | `sync/workers/*` (WorkManager) + `core/data/sync/RealtimeCoordinator.kt` reconcile-on-reconnect; `CallSignalingCoordinator` + FCM recover a missed `RINGING` |
| 4 | Crash monitoring — detect background failures | ✅ | `app/.../diagnostics/CrashReporter.kt` (uncaught handler, installed via `androidx.startup` before any ContentProvider) + `CrashlyticsSink` + `BackgroundFailureMonitor` |
| 5 | ANR monitoring — detect unresponsive services | ✅ | `core/common/.../diagnostics/AnrWatchdog.kt` (5 s main-looper ping, stack snapshot, `gaga_anr.txt`) |
| 6 | Battery optimization handling — guide users through restrictions | ⚠️ | `core/common/.../system/BatteryOptimization.kt`; prompt in `feature/onboarding/PermissionsScreen.kt` and `feature/settings/.../SettingsSubScreens.kt` |
| 7 | Notification permission handling — detect denial | ⚠️ | `feature/onboarding/PermissionsScreen.kt` (`POST_NOTIFICATIONS` rationale), `SettingsSubScreens.kt` re-request, `NotificationHelper.kt` detects `IMPORTANCE_NONE` |
| 8 | Android channel manager — maintain channel configurations | ✅ | `app/.../push/NotificationChannels.kt` — creates/updates all channels, re-creates call channels when the ringtone changes (Android freezes a channel's sound at creation) |

## What changed in this pass

Items 1, 3, 6, 7 and 8 were already present. Item 4 was only half-done: crashes
were written to a local file, but the Crashlytics dependency that ships in the
build was never called, so nothing ever reached the console. Item 5 did not
exist at all — an ANR never reaches `Thread.setDefaultUncaughtExceptionHandler`,
so a frozen UI thread left no evidence anywhere.

Added:

- `DiagnosticsSink` / `BackgroundFailureMonitor` — one funnel for worker,
  service and call failures, with a 64-entry in-memory ring buffer for the
  in-app diagnostics screen.
- `AnrWatchdog` — 5 s main-looper ping; one report per stall, not one per
  timeout window.
- `CrashlyticsSink` — defensive wrapper; no-ops when Firebase is unconfigured
  (debug builds without `google-services.json`, benchmark builds, unit tests).
- `CrashReporter.persistAnr()` / `buildAnrReport()` / `lastAnrReport()` — ANRs
  get their own file so they never trigger the "Previous launch crashed" dialog
  (the process usually survives an ANR).
- `ActiveCallService` now records a refused `startForeground` and disconnects
  cleanly.
- `LiveKitCallManager.networkRecovering` + the "Reconnecting…" call status.

## Still requires a real device

These cannot be signed off from CI. Run them on a physical handset (ideally one
per OEM family — Samsung, Xiaomi, Oppo/Realme, Pixel):

1. **Airplane-mode mid-call.** Start a call, enable airplane mode for ~20 s,
   disable it. Expect "Reconnecting…" during the gap and the call to resume
   without a re-dial. Check `adb logcat -s GaGaBgFailure` shows the loss and the
   recovery.
2. **Doze / OEM battery killer.** Leave the app backgrounded for 30 min on a
   Xiaomi or Oppo device, then place a call. Expect the incoming call to ring
   (requires the battery-optimisation exemption from item 6).
3. **Notification denial.** Deny `POST_NOTIFICATIONS`, place a call. Expect the
   in-app rationale rather than a silent missed call.
4. **ANR.** Force a stall (`adb shell am hang` or a debug-only sleep on the main
   thread), wait 5 s, then check `gaga_anr.txt` in Downloads contains the stack.
5. **Foreground-service refusal.** Revoke the microphone permission while a call
   is live; the service must end the call, not linger.
6. **Channel changes.** Switch the call ringtone in Settings → the call channel
   must be re-created with the new sound on the next call.
