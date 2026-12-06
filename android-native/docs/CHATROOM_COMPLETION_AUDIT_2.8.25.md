# GaGa Chatroom Completion Audit — 2.8.25

## Design baseline

- Base branch: `release/2.8.24-final-polish`
- Base version: 2.8.24 / versionCode 79
- Candidate: 2.8.25 / versionCode 80
- UI policy: preserve the 2.8.24 screen geometry, colour tokens, typography, bubble shapes, compact header, attachment sheet and composer. Add actions only inside existing overflow, message-action, attachment and Chat Info surfaces.
- This work is isolated on `codex/chatroom-completion-2.8.25`; it does not modify the 2.8.24 release branch.

## Existing capabilities verified in source

| Area | Existing implementation |
|---|---|
| Header | Contact identity, presence/typing, 1:1 voice/video call actions, overflow menu |
| Composer | Draft input, send, reply/edit banner, emoji panel, voice recording strip |
| Attachments | Photos, camera, video, audio, document/file, location, contacts, polls, scheduling and wallet-related entry points |
| Media | Multi-image albums, photo/video review, captions, view-once photo flow, media viewer |
| Voice | Recording amplitude samples, cancel/send, playback seek and speed controls |
| Message actions | Reply, reaction, edit, forward, copy, delete, delete-for-me, save, save-to-device, translation, message info and multi-select |
| Conversation | Search, unread divider, older-message loading, jump-to-latest, mute, wallpaper, pinned conversation |
| Chat Info | Peer/group identity, pin/mute preferences, photos/videos, files, links, contact/location counts, clear/remove/block/report actions |
| Other | Poll voting, live-location sharing, link previews, call events and contact cards |

A visible control is not treated as proof of a complete backend workflow. Each action still needs sender/recipient and reconnect testing.

## Changes in this candidate

1. Fix incoming avatar grouping. The list now explicitly marks the last message in a sender run as the avatar row. The bubble no longer renders initials on every grouped message when the sender has no photo.
2. Add a photo decode/load error surface with a retry affordance instead of leaving a blank preview.
3. Add the equivalent failed-video-thumbnail retry surface.
4. Add a Compose regression test for initials appearing once per incoming sender run.
5. Keep the 2.8.24 layout and visual tokens unchanged.

## Remaining feature gaps / backend prerequisites

These are intentionally not represented by decorative or non-functional UI controls:

- **Individual message pinning:** current source supports pinning a conversation, but the message model/repository contract inspected here has no message-level pin field or operation.
- **Disappearing messages:** current model supports view-once media and expiring live-location shares; it does not define general message expiry or conversation retention policy.
- **Stickers/GIFs:** the composer has emoji support, but no sticker/GIF message type, picker, upload or receive/render pipeline was found in the inspected chat model.
- **Voice transcription:** voice recording/playback exists; no transcription state, service contract or transcript renderer was found.
- **Shared audio/contact/location browser:** Chat Info currently exposes photo/video and file/link lists plus contact/location counts; it does not expose full browsable lists for every category.
- **Notification customization:** mute exists; per-chat duration, custom sound and vibration configuration were not found in the inspected settings contract.

Before implementing these items, define and migrate the backend/API contract, persistence, access control, realtime sync, retention and notification behaviour. Do not ship controls that only work locally or imply unsupported server guarantees.

## Release gates

- Run the chat feature unit and instrumentation tests, including the grouped-avatar regression test.
- Run the full Android Gradle verification and release-candidate workflow.
- Inspect CI logs and resolve every failure; do not treat a queued workflow as a pass.
- Verify media error/retry with two real accounts and private/signed media URLs.
- Verify the avatar fix with senders both with and without profile photos, including group chat.
- Verify offline queue, reconnect, duplicate-send protection, delivery/read receipts and message history.
- Verify LiveKit audio/video calls on physical devices and test microphone/camera permission denial.
- Confirm min/target SDK, ARM ABIs, package ID, versionCode and signing certificates separately for direct APK and Play AAB.
- Do not publish or replace the 2.8.24 production build until all release gates pass.


## Follow-up language and document review

- Confirmed existing manual message translation is wired to the long-press action menu and the authenticated translation Edge Function.
- Found a consent defect: the translation dialog initiated cloud translation immediately on open even though it disclosed third-party processing. Corrected the dialog to require an explicit consent checkbox and a deliberate Translate tap before any request is sent. Changing the target language no longer silently triggers another cloud request.
- Confirmed existing image OCR is local and limited to bundled Latin/Chinese recognition models. Bengali OCR is not supported by those models.
- Added the full translation, document-scanning, OCR, export, privacy, performance and WhatsApp parity requirements in `CHAT_TRANSLATION_DOCUMENT_SCAN_AND_WHATSAPP_PARITY_2.8.25.md`.
- A multi-page document scanner is not yet implemented. It requires scanner integration, PDF/page processing, OCR engine selection (especially Bengali), translated-document preview/export and device acceptance testing. The Google ML Kit Document Scanner is the preferred Android candidate, with a fallback for devices without compatible Google Play services.


## Additional implementation completed in source (not yet build-verified)

- Added Google ML Kit Document Scanner dependency and launcher using the official Play services IntentSender flow.
- Added a Scan document action to the existing attachment browser without changing the conversation screen layout.
- Scanner requests multi-page JPEG + PDF output, allows gallery import, and limits one scan to 50 pages.
- Copies the returned PDF and page images into app cache before review, avoiding reliance on temporary scanner URIs during upload/OCR.
- Added sequential, on-device Latin/Chinese OCR for scanned pages, page-order labels, extraction progress and a bounded 80,000-character document text buffer.
- Added explicit cloud translation through the existing consent-gated Translate dialog and a translated-PDF export action. Original scanned PDF remains separate and unchanged.
- Added Translate draft to the existing composer attachment/action sheet. It translates a draft only after explicit cloud consent and lets the user apply the result back into the editable composer; sending remains a separate user action.
- Translation ViewModel now splits longer document text into ordered 4,500-character chunks (up to 80,000 characters per document), reports chunk progress, cancels stale target-language requests, ignores stale responses and applies a 25-second timeout per provider request. This matches the Edge Function's 5,000-character request cap.
- The existing composer attachment/action sheet now includes Translate draft. The translated result is returned to the editable draft; the user must still press Send.

## Remaining production blockers

- **Bengali OCR:** not supported by the installed Latin/Chinese ML Kit recognizers. Do not enable Bengali OCR until a separate Bengali-capable engine is selected, licensed/reviewed, and benchmarked on real Bangla pages.
- **Per-chat automatic translation:** not yet implemented. It requires a durable per-user/per-conversation preference API, explicit one-time cloud consent, rate/cost controls, translation caching, group-language detection, offline handling and settings sync. Do not fake this with a UI-only toggle.
- **Translation cache:** no persistent cache has been added yet. A future cache must be bounded, account-scoped, language/provider-version keyed and excluded from analytics/logs.
- **Translated PDF QA:** PDF text layout, Bangla/Chinese glyph fallback, page overflow and very long documents require physical-device and exported-file validation.
- **Scanner availability:** requires compatible Google Play services and at least the SDK's documented device requirements. Existing Files picker remains the fallback. A Google Play services-free fallback scanner is not included.
- **Cache lifecycle:** scanned source/page temporary files need cleanup after successful upload, cancellation, and abandoned review. Add lifecycle cleanup before public release.
- **Build/test:** no Android Gradle compile, unit test, instrumentation test or physical-device scanner/OCR test has yet been run for these commits.



## Continuation hardening — 2026-11-17

- Fixed scanner staging so every returned page image must be copied successfully; page-copy failures are no longer silently dropped with `mapNotNull`.
- PDF and page images are treated as one staging transaction. If staging fails or the screen coroutine is cancelled, temporary files created by that staging attempt are deleted using a non-cancellable cleanup context.
- This is a source-level reliability correction. It has not yet been compile-verified or exercised on a physical device; scanner and OCR acceptance remain release blockers.


## CI compile correction — 2026-11-17

- The first full Android validation reached `:feature:chat:compileReleaseKotlin` and identified two scanner-staging compile errors in `ChatScreen.kt`: the local cache-copy helper did not explicitly return its URI, and the cleanup callback used an unqualified `withContext` reference.
- Both source errors were corrected on the isolated 2.8.25 development branch. A fresh CI run is required to confirm the fix.
- The same failed run reported GitHub Actions artifact-storage quota exhaustion during artifact upload. No APK/AAB was produced because compilation failed; artifact-storage quota must be available for a downloadable build.
