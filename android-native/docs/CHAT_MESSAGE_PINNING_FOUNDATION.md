# Chat message pinning — implementation foundation

Status: engineering foundation; no production schema or data has been changed.

## Goal
Add conversation-level pinned messages to GaGa Chat without changing the existing conversation-level inbox pin feature or the owner-only Saved Messages feature.

## Existing architecture verified
- Native Android is Jetpack Compose with a local-first Room cache.
- Message domain model: `core/model/Message.kt`.
- Room message cache: `MessageEntity`, `MessageDao`, schema version 11.
- Message persistence and synchronization: `MessageRepository` / `DefaultMessageRepository`.
- Authenticated PostgREST access: `SupabaseRestApi`.
- Chat UI state and actions: `ChatViewModel`, `ChatScreen`.
- Existing Saved Messages is a separate per-user bookmark feature backed by `public.saved_messages`; it must not be repurposed as shared chat pinning.
- Existing conversation pinning is per-user inbox organization stored in `chat_user_settings`; it must not be confused with message pinning.

## Required product semantics
1. A pinned message is shared by all members of the conversation.
2. Pin and unpin operations are authorized by the backend, not trusted from client UI.
3. The pinned-message list is ordered by pin time and supports multiple messages.
4. A deleted, expired, or inaccessible message must not remain visible in the pinned list.
5. Pinning must reference the authoritative server message ID; unsent local messages cannot be pinned.
6. Realtime updates and a refresh path must keep multiple devices consistent.
7. Existing message content, delivery state, Saved Messages and inbox pin state remain unchanged.

## Implementation stages
### Stage A — backend contract (must precede Android writes)
- Confirm the exact type and constraints of `public.messages.id` and `chat_id` from the canonical schema.
- Add a dedicated `chat_pinned_messages` table with a unique (chat_id, message_id) key, pin actor and timestamp.
- Enforce conversation membership and active-session checks in database policies/RPC.
- Restrict direct client writes; expose narrowly scoped authenticated pin/unpin/list RPCs.
- Ensure message deletion/expiry removes or hides the corresponding pin.
- Add SQL tests for participant access, non-member denial, duplicate pin, unpin, cross-chat references and deleted messages.
- Reconcile migration history before any live deployment. Do not apply this draft to production.

### Stage B — Android data layer
- Add pin DTOs and authenticated API calls.
- Add a repository contract with observe/list, pin and unpin operations.
- Add Room cache + additive migration only after server contract is settled.
- Map server errors into explicit user-visible states; do not optimistically claim success.
- Add contract tests and repository tests.

### Stage C — Chat UX
- Add Pin / Unpin to the message action menu.
- Add a pinned-message strip/list in Chat Info.
- Tapping a pinned item opens the exact message and surrounding thread.
- Show who pinned it and when where appropriate.
- Handle loading, empty, permission-denied, offline and removed-message states.
- Keep the visual treatment consistent with the current premium Compose system.

### Stage D — acceptance
- Two-account direct chat and multi-member group tests.
- Pin from device A; verify device B receives the update.
- Unpin from either device; verify both refresh.
- Verify non-members cannot list or mutate pins.
- Verify saved-message bookmarks and inbox pins are unaffected.
- Verify deleted/expired messages disappear from pinned results.
- Verify offline failure does not leave a false pin indicator.

## Explicit non-goals
- Do not implement disappearing messages in the same change.
- Do not alter message send/edit/delete semantics.
- Do not change the current Chat screen layout wholesale.
- Do not deploy database migrations to production from this feature branch.
- Do not modify signing credentials or release workflows.

## Blocking evidence
The repository uses a PostgREST message row with a server-generated `id`, but this audit has not yet established the canonical SQL type and all constraints for `public.messages.id`. The migration must not guess this type. Resolve it from the authoritative schema/migration history before writing the table foreign key.
