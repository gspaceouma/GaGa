# PR #32 staging validation record

Date: 2026-12-11

## Target

- Staging project: `nbwugievpiurxjdhkixo` (Oumaga.org, ap-southeast-2).
- Production project `fcjgbbmfqdkucfpqjxae` was inspected read-only and was not modified.
- Production Android source baseline remains 2.11.0 Build 91.

## Staging-only schema

The repository documents 27 unversioned production tables and explicitly requires capturing the real baseline rather than reconstructing it from memory (`docs/SCHEMA_BASELINE.md`). To avoid pretending the new project has a complete backend, the staging setup used a narrow test fixture only for the core message RPC contract:

- `public.users`, `public.chats`, `public.messages`, and `public.blocked_users`.
- Production-shaped message/chat columns and the observed global `local_id` and sender/local-ID unique indexes.
- Test equivalents of the message membership guard, block/rate-limit trigger, and last-message trigger.
- The fixture is not a replacement for a complete schema baseline or a full app staging environment.

## Checks performed

- Applied the PR #32 regional/reconciliation migration to the test fixture.
- Same sender + same local ID + same payload returns the original message UUID.
- Same sender + same local ID + altered payload is rejected.
- Cross-sender collision against the production-shaped global `local_id` unique index is rejected.
- A blocked direct-message send is rejected by the existing-style guard path.
- Chat unread count increments once on an idempotent send.
- The above idempotency checks still pass after direct API execution is revoked from trigger-only helper functions.
- Retention SQL queues all three sample private Storage URLs (image, voice object, thumbnail) before scrubbing the message row.
- Service-role-only queue RPCs return pending work, increment failure attempts, and acknowledge completed object deletion.
- All test data was wrapped in transactions and rolled back.

## Security changes

- Revoked API EXECUTE for `anon` and `authenticated` on the staging `public.rls_auto_enable()` helper.
- PR migration revokes API EXECUTE from message trigger-only helpers when present.
- Regional assignment and blocked-user lookup indexes added.
- Queue table is private in `gaga_private`; worker access is through public-schema RPCs granted only to `service_role`.
- Staging security advisor no longer reports anonymous-callable SECURITY DEFINER functions. The remaining two warnings are the intended authenticated RPCs `send_message` and `gaga_get_regional_policy`.

## Not yet complete

- Full production schema baseline capture and replay.
- End-to-end RPC testing against all real production triggers and RLS policies.
- Deploy and schedule `supabase/functions/gaga-storage-retention/index.ts` in staging; no Edge Function has been deployed. The queue and SQL wrappers are tested, but physical Storage object deletion has not yet been executed.
- Cryptographic regional-policy issuer and server-side signature verification. Do not assign or activate regional policies until this exists; client-side pinned-key verification remains fail-closed.
- Physical Android QR, Bluetooth, Wi-Fi Direct, media, voice, and call tests.
- Extend nearby transport beyond text.
- Play Console upload-key acceptance confirmation.

No production database, Firebase configuration, Play release, or main branch was changed.
