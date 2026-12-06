# GaGa Chat — Messenger-style media UX implementation (2.9.3)

Status: active implementation in PR #222. Source changes are committed; automated and physical-device validation remain open. This document does not claim the UX work is complete.

## Baseline inspected

Repository: `omarouma/GaGa`
Base: `main` at `0a795a83432032d0ca5cb9d9b8a4a426f51f6a9d`
App baseline: 2.9.2, versionCode 85 (per root README and latest merged release-site commit).

Relevant existing implementation:
- `:feature:chat` is Kotlin + Jetpack Compose.
- `MediaPicker.kt` uses Android Photo Picker contracts, multi-image selection capped at 10, scoped document/audio pickers, and full-resolution camera capture via FileProvider.
- `MediaReviewSheet.kt` already supports photo ordering/removal, caption, original-quality choice, view-once eligibility, non-destructive edit copies, preview and save-copy actions.
- `PhotoEditorDialog.kt` already includes crop modes, rotation, flip, filters, doodle/sticker annotation history and export.
- `VideoReviewSheet.kt` already supports preview, trim range, mute, text overlay, undo/redo and export of an edited copy.
- `MediaViewer.kt` already supports full-screen viewing, photo pinch-zoom/pan, video playback, album paging, save/share/forward/favorite/edit actions.
- `MessageBubble.kt` already renders image/video message types and multi-image grids.
- `AttachmentBrowserSheet.kt` currently provides Chat, Favorites, Gallery and Phone files tabs; Gallery hands off to the Android system picker rather than rendering an in-app thumbnail grid.


## Implementation progress in PR #222

Committed on `feature/messenger-style-media-ux-2.9.3`:

- Photo and video review sheets now keep their Send/Cancel footer outside the scrolling editor details. The video footer also responds to the IME so it remains reachable while entering captions.
- Added stable UI test tags for photo and video Send controls.
- Added a photo-review UI regression test that scrolls review details and asserts the Send footer remains visible.
- Updated the video-review UI test to target the pinned Send control and verify the send latch.
- Full-screen photo viewing now supports double-tap zoom/reset and clamps pan offsets to the visible zoomed viewport so the image cannot be dragged entirely off-screen.
- Added focused gesture tests for pan bounds and safe scale/viewport handling.
- Picker results are normalized in a dedicated helper: duplicate URIs are removed while preserving selection order and the 10-photo limit. Added regression tests for order, deduplication, cap and empty selection.
- Cancelled or failed camera captures clear the pending URI and attempt to delete the abandoned temporary capture.
- Upload status surfaces expose a concise accessibility description and a named retry action for TalkBack users.
- Full-screen viewer photo/video failure states now offer a retry action; private media retries explicitly request a fresh signed URL instead of reusing a failed cached capability.

Validation snapshot:
- GitHub privacy checks have passed on earlier commits in this PR; checks on the latest commit are still queued/in progress.
- Android emulator UI/build checks have not yet been confirmed green for the latest commit.
- No physical-device, two-account or weak-network test has been run from this PR.

## UX target

Adopt Messenger-like interaction patterns, not Messenger branding:
- Keep GaGa green as the primary brand, existing purple accents only where already used, and current GaGa chat navigation and visual language.
- Use rounded media surfaces, clear hierarchy, accessible controls, stable bottom actions and responsive layouts.
- Keep Android's scoped Photo Picker as the default media source. Do not introduce broad storage permissions solely to imitate a gallery UI.
- The in-app review stage should feel continuous with selection: preserve order, selection count, caption, quality controls and clear Send/Cancel actions.
- Photo and video editor actions must remain non-destructive. The original source must not be overwritten.
- Do not promise view-once, HD, multi-video or editor operations unless the selected media type and upload path support them.

## Work packages

### P0 — media selection and handoff
1. Refine the Gallery entry in `AttachmentBrowserSheet` so the user understands that selection opens the system media picker and returns to the GaGa review step.
2. Preserve Android Photo Picker behavior, the 10-photo cap, persistable URI grant best-effort handling and cancellation behavior.
3. Make the selected count, ordered thumbnails, remove/reorder affordances and fixed Send action obvious in the review step.
4. Ensure camera captures and gallery picks enter the same review and durable upload path.
5. Verify photo/video MIME and extension detection, unique staging filenames, and URI access after process recreation.

### P0 — reliable media message rendering
1. Resolve an existing local file first, otherwise use the signed remote URL; never keep a stale cache path as the only source.
2. Keep optimistic album tiles visible while uploads are pending.
3. Show per-message/per-item upload progress, retry and clear failure states.
4. Show video thumbnail, duration and playable state after local cache eviction.
5. Verify one user send action maps to one stable clientMessageId and cannot create duplicate messages on retry.

### P1 — photo review and editor
1. Improve the review sheet's selected-item focus and editor entry affordance.
2. Keep caption, order and selection stable when returning from editing.
3. Preserve original media and provide an explicit restore-original action.
4. Add accessibility labels and UI tests for reorder, remove, edit, restore and send.
5. Keep export and compression off the main thread and expose cancellable progress.

### P1 — video review and editor
1. Keep trim handles usable on compact devices and with enlarged font scale.
2. Make the selected range and resulting duration explicit.
3. Distinguish source preview from exported edited preview.
4. Keep text overlay, mute and trim changes reversible until export.
5. Validate unsupported codecs, corrupt input, long-running export, cancellation and temporary-file cleanup.

### P1 — full-screen viewer
1. Preserve pinch-to-zoom/pan, album paging and full-screen video controls.
2. Add clear loading, offline, expired-link and retry states.
3. Ensure save/share/forward/edit actions use the currently selected album item.
4. Restore system bars and playback resources safely when the viewer closes.

## Acceptance criteria

- Android 9–16: picker, camera, review, editor, send, receive and viewer tested on supported API levels.
- No broad storage permission is added for gallery access.
- Selecting 1–10 photos preserves order and does not overwrite staging files.
- Selecting a video shows a real thumbnail and duration after upload and after cache eviction.
- Slow/interrupted network: progress is visible, retry is idempotent, and the UI remains responsive.
- Process death during upload: WorkManager resumes or reports a recoverable failure without duplicate messages.
- Local cache eviction: valid remote media continues to render.
- Photo edits never modify the original source.
- Video trim/mute/text export produces a playable file with correct duration and metadata.
- TalkBack labels, minimum touch targets, compact widths and font scaling are verified.
- Unit tests, chat feature tests, Android compile, emulator UI tests and physical-device checks pass before marking production-ready.

## Explicit non-goals for this pass

- No backend schema or Storage policy changes without a demonstrated requirement and security review.
- No new paid media SDK or subscription.
- No changes to app signing, release identity, package ID or version code in this feature branch.
- No production deploy or release publication.
- No claim that physical-device QA has passed until real-device results are attached.

## Next implementation order

1. Inspect and test the current picker/review handoff and media upload state.
2. Close any remaining correctness defects in URI staging, MIME resolution, retry/idempotency and remote fallback.
3. Refine the review sheet and video editor responsive layout.
4. Refine chat media bubbles and full-screen viewer.
5. Add regression tests and run the existing Android CI/emulator workflows.
6. Only after CI is green, qualify on physical devices across Android versions and weak networks.
