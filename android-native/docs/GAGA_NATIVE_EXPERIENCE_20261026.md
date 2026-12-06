# GaGa — original native Android experience
**Direction:** Chat. Organize. Get things done.  
**Status:** Product design specification; only features identified as IMPLEMENTED in PR #174 are in its code. Do not represent the remaining ideas as shipped.

## Position
GaGa is a conversation-to-action product, not a clone of another messenger. Fast, resilient private messaging stays the core. Its differentiated capability is to turn ordinary conversations into **user-confirmed** tasks, reminders, events, split bills and group decisions, organized by a useful Today feed.

## Visual language (design tokens)
- Identity: GaGa forest + **sea-glass outgoing bubbles** in light mode, **deep-petrol outgoing bubbles** in dark mode; original distinct appearance without sacrificing legibility. Existing semantic primary/secondary roles stay in place.
- Surface: clean, neutral text-first chat canvas; generous but compact row spacing, 48dp+ hit regions for primary actions; minimize fixed UI height.
- Cards: **one intentional signature surface** for Momentum/Today; do not turn every row into competing cards.
- Typography: strong message titles, quiet timestamp/metadata, smaller call and system details; honor Android system font scale and user layout-size settings.
- Icons: consistent Material Symbols weight/sizing, meaningful accessibility descriptions and status shapes; never rely on color alone.
- Motion: brief feedback for confirmed actions, no blocking/surprise animations in send/receive/message rendering.
- Languages: English/Bengali/Chinese copy reviewed by native speakers; long labels must wrap or ellipsize gracefully, not hide actions.

## Signature user journeys
1. **GaGa Momentum / inbox** (PR #174 IMPLEMENTED): action-first opening panel with genuine unread conversation and circle counts, shortcut to Today, direct Unread filter, task editor and Circles. The panel scrolls away with chats and causes **no extra network requests**.
2. **Action Messages** (existing feature; detector noise reduced by PR #174): date → Event/Reminder; explicit instruction → Task; payment → Split/Expense; location → Map; group question → Poll. Nothing is created externally until user confirms. Reduce false positives, never parse arbitrary long descriptions as tasks.
3. **GaGa Today** (EXISTING tools; enhanced priority feed NOT YET SHIPPED): evolve from a tool grid into real, ranked `Needs reply / Due soon / Events / Important people` sections. Show only authorized, correctly timestamped server-backed data; offline state and refresh errors visible.
4. **GaGa Circles** (EXISTING groups; tailored workflows NOT YET SHIPPED): Family, Class, Work, Business and Friends presets with meaningful task/reminder/list tools, not five decorative group categories.
5. **Communication** (existing): crisp audio/video call controls, two-way contact avatars, reliable image/video/voice note uploads, QR adding and local-first inbox. These are foundational; do not trade them for an ornamental design.

## Performance & resilience acceptance targets (not measured results)
- Warm-navigation to Chats and Today: target p95 under 300 ms using local cache when data is available.
- Text send feedback: target p95 under 100 ms for local optimistic UI feedback (does not imply delivered/read).
- Smooth 60 Hz interaction: fewer than 5% slow frames during inbox scroll on representative mid-range Android devices; verify with Macrobenchmark / frame timing, not intuition.
- No extra network fetch solely to paint a decorative dashboard. Paginate media and chat history, lazy-render messages, decode downsampled preview images.
- Stress tests: 3,000 chats, a 15,000-message conversation, poor network/retry, image upload interrupted midway, app restart, low battery, offline, account switch.
- Full-screen/foreground calling, notification deep links, DND and Android channel controls must be tested on **two physical devices**.
- Accessibility: TalkBack and large-text usable with 320dp width, Android dark/light theme, screen-reader labels for all controls.

## Security/production gates
- Require active Supabase identity for message/task/circle access; Firebase mirroring is optional and cannot grant an independent identity.
- Never ship real Firebase Admin keys, signing keys, account tokens or Play verification snippets in source code, client assets or build reports.
- Google account login remains disabled until OAuth provider, nonce, account linking and Play certificate verification are validated.
- Play rollout requires approved signing certificate, production APK/AAB verification, Device QA, Data Safety declarations, staged rollout.
- No “100% faster/stronger” claim without measurements, telemetry and target-device tests.

## Suggested phases
- P0: PR #174 original inbox + task suggestion quality, verify light/dark accessibility and no-regression CI.
- P1: meaningful Today priority feed, contextual action cards tied to actual conversation IDs, false-positive review.
- P1: message search, upload resilience, active-call audio routing, media previews, chat timeline smoothness.
- P2: Circles-specific workflows, business admin roles, collaborative activities, location plans.
- P3: network benchmarking and verified international access/latency by region before any global performance claim.

Design principle: **Less chrome, more clarity; ordinary chat must stay immediate.**
