# GaGa Chat — Conversation parity, translation and document intelligence (2.8.25)

## Design constraint

The visual baseline is `release/2.8.24-final-polish` (2.8.24 / versionCode 79). Preserve its header, typography, message bubbles, spacing, colors, composer, attachment sheet, dialogs and bottom navigation. Add actions only to the existing long-press menu, attachment sheet, chat-info screen and media/document viewer. Do not redesign the conversation screen.

## Source review: verified today

### Existing translation foundation
- Long-press message actions already include Translate for copyable text.
- `TranslateDialog` keeps the original visible and lets the user choose a target language.
- `TranslateApi` calls the authenticated Supabase Edge Function `translate-message`; provider credentials are not embedded in the APK.
- Supported targets include auto-detect, English, Bengali, Chinese, Hindi, Arabic, Spanish, French, German, Portuguese, Russian, Japanese, Korean, Indonesian, Turkish and Urdu.
- Translation is cloud processed. The dialog discloses that message text is sent to a third-party translation service. It is not currently an on-device, end-to-end encrypted translation path.
- The current dialog starts a translation immediately on opening, and changing target launches another request. Add explicit consent before the first cloud request, request cancellation, timeout/retry, deduplication and a bounded cache keyed by account + message hash + source + target + provider version. Never cache across accounts.
- The original message must remain immutable. A translation is a derived display result, never a replacement message and never auto-sent.

### Existing OCR foundation
- The media viewer already exposes an image text extraction dialog.
- OCR is performed locally using bundled ML Kit Latin and Chinese recognizers.
- The user can select/copy extracted text, request web search, or separately confirm cloud translation.
- The current implementation explicitly says Bengali OCR is not supported by the bundled models.
- The current path is for an individual image; it is not a full multi-page scan, PDF import, page management, document translation or translated-document export workflow.
- Existing file attachments can be opened externally and the attachment sheet has a Files action; there is no dedicated document scanner entry point.

## Required language bridge

### A. Message translation (manual)
- Add Translate to the existing message long-press menu for eligible text messages, including incoming/outgoing and group messages.
- Preserve the original message and show translated text inline in a compact expandable panel or the existing dialog style.
- Provide source-language auto-detection, target language selection, swap where meaningful, copy translation, retry and show original.
- Add a quick translate action to the existing advanced message actions; do not clutter the default bubble.
- Exclude deleted/empty/system-only payloads and do not pretend locations, contacts, files, stickers or GIFs are plain text.

### B. Per-chat automatic translation
- Add a per-conversation setting in Chat Info: Off / translate incoming messages / choose source language(s) / target language.
- Offer manual-only mode as default. Auto mode must be explicitly enabled by the user.
- Apply only to incoming text messages; do not auto-translate and mutate outgoing messages.
- Keep original visible and allow one-tap original/translation toggle per message.
- Avoid translating the same content repeatedly. Debounce bursts, cancel stale requests when the conversation changes, and use bounded account-scoped cache.
- Clearly distinguish translation loading, unsupported language, offline, rate-limit, provider failure and successful translation.
- Never delay message delivery or block scroll/input while translation runs. Translation must be asynchronous and isolated from the message realtime path.
- Group chats may contain several source languages; detect each message independently and retain sender/message identity.

### C. Translate before sending
- Add an optional Translate preview in the existing composer/attachment-adjacent tools, not a permanent new composer button.
- User enters text, chooses target language, previews both original and translated text, edits if needed, then explicitly taps Send.
- No automatic sending, no silent replacement of draft, and preserve draft if the user closes the preview.
- Show whether the outgoing text is the original or translated version.

### D. Language support and quality
- Initial product priority: Bangla, English and Simplified/Traditional Chinese, then Hindi, Arabic, Urdu, Japanese, Korean and other languages already in the current supported list.
- Run a representative translation QA set for conversational Bangla, Banglish, Chinese names/terms, numbers, dates, currency, addresses and business/legal phrases.
- Preserve names, URLs, phone numbers, IDs, amounts and code tokens. Show uncertainty or offer copy/edit rather than claiming perfect accuracy.
- Store source/target/provider/version metadata for derived results. Do not store sensitive text in analytics or logs.
- Translation service must be configurable and server-side; provider secrets must never be packaged in the APK.
- The current cloud translation disclosure must remain visible unless an actually implemented on-device provider is used. Do not claim end-to-end encrypted translation if text is sent to a cloud provider.

## Required document scanner and translator

### Entry points
- Add **Scan document** to the existing attachment sheet under Files/Share in chat. Keep the same attachment grid visual style.
- Add **Scan & translate** from the existing document/photo viewer actions.
- Support both camera scanning and importing existing images/PDFs through Android's system picker.

### Scan workflow
1. Open scanner with automatic page-edge detection and capture; allow manual capture fallback.
2. Crop, rotate, reorder, retake and delete pages.
3. Apply document cleanup/filter and preview the full page sequence.
4. OCR every page, preserving page order, paragraphs and line breaks as much as possible.
5. Let user correct extracted text before translation.
6. Choose target language and translate page-by-page or whole document.
7. Preview original and translated text side by side or page toggle.
8. Export searchable PDF when text-layer generation is supported; otherwise export translated text as DOCX/PDF and retain the original scan PDF separately.
9. Share to the current chat, another chat, Android share sheet, or save to device only after explicit confirmation.

### Android implementation direction
- Evaluate Google ML Kit Document Scanner API (`play-services-mlkit-document-scanner`) for the scanner UI, multi-page capture, crop/rotation and PDF/JPEG output. Its UI/models are downloaded by Google Play services, it has a small APK-size impact, requires Android API 21+ and at least 1.7 GB RAM, and does not require the app to request camera permission for its scanner flow.
- Provide a graceful fallback for devices without compatible Google Play services or with unsupported hardware/RAM: gallery import + existing camera capture/review flow. Do not make the chat screen crash or hang if scanner initialization fails.
- OCR the returned page images locally. Close recognizers after processing; bound image dimensions and memory; process pages sequentially or with a small bounded concurrency; show per-page progress and cancellation.
- ML Kit Text Recognition v2 currently covers Latin, Chinese, Devanagari, Japanese and Korean scripts; do not claim Bengali script support based on the currently installed Latin/Chinese models. Bengali OCR requires a separately selected and tested engine/model (for example, a vetted offline Bengali-capable model or a consented cloud OCR provider). Benchmark on real printed Bangla documents before claiming accuracy.
- For PDF import, render pages at a controlled DPI using Android PdfRenderer or a vetted library, enforce page/file/size limits, and clean temporary files on cancellation/completion.
- Cloud OCR or translation must disclose exactly what is uploaded and require explicit user consent. Prefer local OCR; never upload scans automatically.

### Document QA
- Printed Bangla, English, Chinese and mixed-language pages; low-light, skew, shadows, stamps, tables, small fonts, multi-column layouts, receipts, forms and multi-page contracts.
- Check page order, missing/duplicate pages, OCR confidence, copy/paste Unicode, punctuation, paragraph structure and amount/date accuracy.
- Never silently alter source scans. Keep original scan and extracted text separately.
- Add page/file limits, progress, cancellation, retry, offline handling, low-storage handling and safe temporary-file cleanup.
- Do not promise perfect OCR or legal/official translation. Display an accuracy disclaimer and let users review before sharing.

## WhatsApp benchmark — feature parity targets

This is a product benchmark, not a request to copy WhatsApp branding or implementation. Official WhatsApp public messaging materials currently describe:
- Chat filters including All, Unread and Groups; favorites lists.
- Up to three pinned messages per chat with configurable pin duration.
- In-chat message translation and Android per-chat automatic translation.
- Rich text formatting.
- HD photos/videos and documents up to 2 GB (subject to WhatsApp's own limits).
- Searchable stickers/GIFs, emoji reactions, voice notes and video notes.
- Voice-note transcripts and playback speed.
- Manage Storage from chat info and deletion of media without deleting the whole chat.

GaGa comparison should assess these categories individually:
1. Core delivery: realtime, ordering, offline queue, retries, deduplication, read/delivery receipts, typing and presence.
2. Message controls: reply, edit, delete-for-me/everyone, forward, copy, reactions, multi-select, pin messages and message info.
3. Media: multiple photos, HD/original toggle, compression preview, videos, documents, audio, upload progress/retry, albums, view-once and shared-media browser.
4. Expression: emoji, stickers, GIFs, rich text, voice notes, video notes and transcription.
5. Organization: chat filters, unread/favorites/groups, pinned chats/messages, in-chat search, media storage management.
6. Language: manual translation, per-chat auto translation, translate-before-send, OCR and multi-page document translation.
7. Calls: reliable audio/video, call history, permission recovery, network transitions and group call roadmap.
8. Privacy/security: access control, blocking/reporting, encrypted transport, explicit cloud processing disclosure, retention and account-scoped cache.
9. Performance/accessibility: fast cold/warm open, instant local input, smooth scroll, lazy media loading, small-screen/font-scale support, TalkBack labels and low-memory resilience.

Do not mark parity as PASS because a button exists. Each row needs an implemented workflow, tests and a two-account/device acceptance result.

## Performance architecture and acceptance targets

- Keep realtime message ingestion, local persistence and send queue independent from translation, OCR, media thumbnail decoding and link previews.
- Use structured concurrency; cancel work when a screen or selected message is no longer active.
- Use bounded IO/CPU dispatchers and avoid main-thread disk/network/bitmap work.
- Coalesce duplicate requests and use request IDs so stale responses cannot overwrite newer state.
- Cache thumbnails and derived translations with bounded LRU/TTL and account isolation.
- Lazy-load older messages and media; avoid loading original full-resolution media in the conversation list.
- Instrument p50/p95 timings for chat open, local send enqueue, server acknowledgement, message render, image thumbnail, OCR per page and translation.
- Initial engineering targets (to be validated on low/mid-range Android devices): local message tap/send feedback under 100 ms; no network operation on main thread; no duplicate messages under retry/reconnect; scrolling stays responsive while translation/OCR runs. Do not publish performance claims until measured.

## Release acceptance checklist

- [ ] 2.8.24 visual regression: screenshots at common phone widths and font scales; no layout redesign.
- [ ] Translation manual flow: incoming/outgoing/group, Bangla-English-Chinese, original toggle, consent, retry, offline, rate limit and cancellation.
- [ ] Per-chat auto-translation: setting persistence, multiple source languages, no duplicate work, no outgoing mutation.
- [ ] Translate-before-send: preview/edit/cancel/send, preserve original draft.
- [ ] OCR image: Latin/Chinese existing flow remains intact.
- [ ] Document scanner: supported Google Play services device, unsupported/no-Play-services fallback, multi-page capture, PDF/image import.
- [ ] OCR: per-page progress, cancel/retry, Bangla engine QA before Bangla OCR is enabled.
- [ ] Translation/export: page order, Unicode, PDF/DOCX output, source scan retained, explicit share confirmation.
- [ ] Privacy: cloud OCR/translation disclosure and consent; no message/document content in logs or analytics.
- [ ] Performance: p50/p95 instrumentation on low/mid-range physical devices.
- [ ] Full Gradle, unit, instrumentation, two-account and release-signing checks.
- [ ] LiveKit physical-device audio/video acceptance remains a separate mandatory release gate.

## Reference sources

- WhatsApp official messaging feature overview: https://www.whatsapp.com/messaging
- Meta official message translation announcement: https://about.fb.com/news/2025/09/introducing-message-translations-whatsapp/
- Google ML Kit Document Scanner for Android: https://developers.google.com/ml-kit/vision/doc-scanner/android
- Google ML Kit Text Recognition v2 language support: https://developers.google.com/ml-kit/vision/text-recognition/v2/languages
