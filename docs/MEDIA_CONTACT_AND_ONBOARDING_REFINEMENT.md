# GaGa 2.8.22 (77): media, contact and onboarding candidate

This is a new development candidate. The public 2.8.21 APK has not been replaced.

## Implemented

- Media actions use equal-width tiles, rounded-square icons, separate labels, an adaptive two/three-column grid, a distinct video sound control and scrollable content.
- The chat attachment sheet exposes all eight media/contact/location tools without paging. Unsupported placeholder money actions are removed.
- GaGa shared cards include a public profile-photo preview and preserve the account ID in message metadata, offline Room storage, retry payloads and forwarding. Opening a card presents a detail sheet with explicit View profile/Add to GaGa friends actions. Adding sends a real friend request, not an automatic friendship. Phone sharing stays off by default; Add to phone contacts opens Android's editor and lets the recipient confirm. Old phone-only cards still work; name-only cards are never matched to an account by guesswork.
- Contact account references are validated before navigation or friend requests. The Room 9→10 migration is additive and preserves existing messages and pending sends.
- Group creation adds name/description limits, the live backend's 99-invitee limit, member search, removable selected-person chips, loading/retry states, and a visible creation state. After creation it opens group settings for the existing photo and member-management tools. The former decorative photo affordance is removed.
- People exposes Add people/My QR/Scan QR/Groups shortcuts and search across friends, favorites, incoming requests, sent requests and blocked people.
- The official GaGa mark gets a one-time entrance animation on splash, welcome, sign-in and registration. It uses native Compose animation, follows system animation scale, and introduces no artificial sign-in/startup delay.
- Sign-in validates the email before opening the email-code route. Registration has a clearer password requirement, smaller brand header, useful account copy and accessible legal links.

## Calling and auth review

The deployed LiveKit token function validates the signed-in user and a live call-history row before minting a room-scoped token. It is not an end-to-end group-call implementation. The Android active-call surface renders its first remote peer; group invite/accept/join/leave handling, participant-grid rendering, background invitations and multi-device qualification remain required. Group call buttons stay gated until this works. No paid calling service or phone-OTP billing was activated.

Phone OTP and Google sign-in are not being presented as newly working providers. Their existing readiness gates remain in place. Real account/device testing and the group-call work are still required before describing this candidate as launch complete.

## Validation

CI compiles the changed modules and full debug app, runs model/chat/UI/auth/call tests, exercises contact metadata/cache round-trip, and checks the Room migration against the released schema. Phone review must cover large text, light/dark themes, media actions, phone-contact editing, account-card requests, group setup and real calls.

On 11 November 2026, GitHub validation run 42986297903 passed against application-code commit `a9855e3e444061e9a263a068e9e4502a10bfbf20`: 149 tests, zero failures, zero errors and zero skipped tests. The full `:app:assembleDebug` build and the contact-card migration check both passed. Room's generated version-10 schema is recorded unchanged from that successful build. This does not represent a signed 2.8.22 release or completed real-device/group-call qualification.
