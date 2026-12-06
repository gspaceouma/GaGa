# GaGa Calling — GTA Ringtone Setup & Calling Upgrade Map

Status: implemented in this branch (audio + ringtone selection). The wider
calling roadmap from the product plan is mapped at the end.

## 1. What changed

GaGa's calling stack already had a complete LiveKit media path, foreground call
service, picture-in-picture, call history and signalling over Supabase Realtime.
What it did **not** have was a GaGa-owned calling identity: the in-app ringtone
and ringback were generic bundled WAVs, and background/locked-screen calls fell
back to whatever system ringtone the device happened to use.

This change makes the **GTA San Andreas theme the default GaGa calling sound**
for both audio and video calls, in the foreground and in the background, and
adds a user-selectable tone set.

### Assets

| File | Duration | Purpose |
| --- | --- | --- |
| `feature/calls/src/main/res/raw/gaga_ringtone_gta.ogg` | 30.85 s | Incoming ringtone (audio + video), loops |
| `feature/calls/src/main/res/raw/gaga_ringback_gta.ogg` | 9.20 s | Outgoing ringback, loops with a trailing gap |
| `feature/calls/src/main/res/raw/gaga_ringtone_classic.wav` | 12.0 s | Original GaGa ringtone (Classic option) |
| `feature/calls/src/main/res/raw/gaga_ringback_classic.wav` | 10.0 s | Original GaGa ringback (Classic / Device fallback) |

Source: `GTA_San_Andreas___Ringtone___Xtunez.mp4` (30.03 s, AAC 44.1 kHz stereo).

### Mastering pipeline

The source peaks at −0.1 dBFS (already clipping on 87 samples), so both tones
are peak-normalised and given fades plus a short silence tail. The tail is what
makes a `MediaPlayer.isLooping = true` loop sound intentional instead of a hard
cut.

```bash
# Incoming: full theme, −1.5 dB, 0.15 s fade-in, 1.5 s fade-out, 0.8 s tail
ffmpeg -i source.mp4 -vn -ac 1 -ar 44100 full.wav
ffmpeg -i full.wav \
  -af "volume=-1.5dB,afade=t=in:st=0:d=0.15,afade=t=out:st=28.5:d=1.5,apad=pad_dur=0.8" \
  -c:a libvorbis -q:a 5 -ar 44100 -ac 1 gaga_ringtone_gta.ogg

# Outgoing: 8 s hook, −2.5 dB, 0.8 s fade-out, 1.2 s gap
ffmpeg -i full.wav \
  -af "volume=-2.5dB,atrim=0:8,afade=t=in:st=0:d=0.1,afade=t=out:st=7.2:d=0.8,apad=pad_dur=1.2" \
  -c:a libvorbis -q:a 5 -ar 44100 -ac 1 gaga_ringback_gta.ogg
```

Measured output: ringtone mean −16.2 dB / peak −1.7 dB; ringback mean −17.6 dB /
peak −2.8 dB. Mono Vorbis keeps the pair at ~400 KB total instead of ~485 KB of
PCM WAV, and `MediaPlayer` decodes Ogg Vorbis natively on every supported API
level (minSdk 26).

## 2. Integration points

```
CallViewModel ──► CallSoundPlayer ──► CallToneAssets ──► res/raw/*
      │                  ▲
      │                  └── SettingsPreferences.callToneStyle
      │
PushHandler ──► NotificationHelper ──► NotificationChannels ──► CallToneAssets
```

* **`CallToneAssets`** (new) is the single resolver. It maps
  `CallToneStyle` → raw resource id, builds the `android.resource://` URI used by
  notification channels, and falls back to `RingtoneManager` for the
  *Device ringtone* option.
* **`CallSoundPlayer`** now reads `callToneStyle` alongside the existing
  sound/vibration preferences and plays the matching resource. Audio and video
  calls share the same player, so both ring identically. `SYSTEM` uses the
  device ringtone for incoming calls and the classic GaGa ringback for outgoing
  calls (Android has no system ringback concept).
* **`NotificationChannels`** now points the four incoming-call channels
  (`gaga_calls`, `..._sound_only`, `..._vibration_only`, `..._quiet`) at the
  bundled tone instead of `RingtoneManager.TYPE_RINGTONE`. This is what makes a
  backgrounded or locked-screen call ring with the GTA theme.
* **Channel migration.** Android freezes a channel's sound after creation, so
  `applyCallToneStyle()` deletes and recreates only the call channels when the
  sound differs, copying the existing importance (including `IMPORTANCE_NONE`)
  and vibration flag across. A user who muted calls stays muted.
* **`GagaApplication`** observes `callToneStyle` for the process lifetime and
  applies it on start and on every change, so the channel follows the setting
  without the settings module depending on the app module.

## 3. Settings

`Settings → Notifications → Call ringtone` opens a picker:

| Option | Behaviour |
| --- | --- |
| **GTA San Andreas** (default) | Bundled theme for incoming and outgoing calls |
| **GaGa Classic** | Original GaGa ringtone and ringback |
| **Device ringtone** | Phone's own incoming ringtone; classic GaGa ringback outgoing |

The existing `Call sounds`, `Call vibration`, `Preview GaGa ringtone` and
`Preview outgoing ringback` rows are unchanged; the previews now play whichever
tone set is selected. Silent / Vibrate / Do-Not-Disturb are still respected for
incoming alerts, and previews never override them.

## 4. Verification checklist (audio scope)

- [ ] Fresh install: incoming audio call rings with the GTA theme.
- [ ] Incoming video call rings with the same theme.
- [ ] Outgoing audio and video calls play the GTA ringback.
- [ ] Accept / decline / cancel / timeout stops the tone immediately.
- [ ] Backgrounded app: FCM call notification rings with the GTA theme.
- [ ] Locked screen: full-screen incoming call rings with the GTA theme.
- [ ] Switch to GaGa Classic, kill and relaunch: channels use Classic.
- [ ] Switch to Device ringtone: incoming uses the system ringtone.
- [ ] Mute the call channel in Android settings, change the tone, confirm it
      stays muted after migration.
- [ ] Silent mode and DND suppress the incoming tone but not the outgoing
      ringback.
- [ ] Bluetooth / headset routing still works (LiveKit owns the call stream
      after connect).

## 5. Mapping to the full GaGa Calling upgrade plan

The plan is large; this branch deliberately lands the audio identity first
because every other calling feature depends on the ring lifecycle being correct.
The existing codebase already covers more of the plan than the plan assumes:

| Plan area | Current state in `android-native` |
| --- | --- |
| 1. 1-to-1 audio | Implemented: `LiveKitCallManager`, `CallViewModel`, `ActiveCallScreen` |
| 2. 1-to-1 video | Implemented: camera publish, switch camera, mute, PiP (`CallPipController`) |
| 3. Group calling | Partially: room model supports multiple participants; grid/active-speaker UI needs work |
| 4. Screen sharing | Not implemented; needs `MediaProjection` + LiveKit screen track |
| 5. Advanced calling | Call history, filters, missed calls exist; scheduling/notes/tasks do not |
| 6. Incoming/notifications | Implemented: FCM data push, full-screen intent, foreground service, 4 call channels |
| 7. Call history | Implemented: `CallHistoryScreen`, local `CallDao`, REST contract |
| 8. Privacy/security | Server-minted LiveKit tokens, token expiry, block/report surfaces; E2EE not enabled |
| 9. Call UI | Implemented: audio/video/group layouts, animations, themes |
| 10. Audio↔video upgrade | Partially: camera toggle in-call; explicit upgrade signalling needs work |
| 11. Backend | LiveKit + Supabase Realtime + `livekit-token` Edge Function |
| 12. Admin analytics | Not implemented |
| 13. Phases | Phases 1–7 largely present; 8–12 outstanding |
| 14. Competitor parity | Voice/video/group/history parity; screen share, scheduling, E2EE outstanding |
| 15. Acceptance tests | Device-level tests still required (see checklist above) |
| 16. Three experiences | `GaGa Voice` / `GaGa Video` share one pipeline today; Meetings is the gap |

### Recommended next increments

1. **Screen sharing (Phase 8).** `MediaProjection` permission flow, a foreground
   service type `mediaProjection`, LiveKit screen track publication, and a
   "presentation mode" layout that keeps participant tiles visible.
2. **Group call UI (Phase 4).** Participant grid, active-speaker highlighting,
   host/co-host roles, raise hand, in-call chat. The signalling channel already
   carries arbitrary JSON, so roles can travel as room metadata.
3. **E2EE gate (Phase 11).** LiveKit supports E2EE for media and data; enable it
   explicitly, verify with a third-party packet capture, and surface a shield
   indicator in the call UI. Do not claim E2EE until that test passes.
4. **Scheduling + meeting links (Phase 9).** Supabase tables for meetings and
   attendees, deep links (`gagachat://meeting/<id>`), reminders via WorkManager.
5. **Admin analytics (Phase 12).** Aggregate-only call quality metrics from
   LiveKit webhooks; never expose media or message content.

## 6. Notes and constraints

* The bundled tone is a cover/arrangement supplied by the product owner. Confirm
  distribution rights for the composition before a Play Store release; the
  asset is replaceable by dropping a new file at the same resource name.
* `android.resource://` channel sounds are readable by SystemUI for this package
  on AOSP and mainstream OEM builds. If a specific OEM rejects it, the fallback
  is a `FileProvider` content URI — the resolver in `CallToneAssets` is the one
  place to change.
* Channel recreation is rate-limited by Android; it only happens when the sound
  actually differs, so normal launches are no-ops.
