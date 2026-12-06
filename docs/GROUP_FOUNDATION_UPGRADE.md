# GaGa Group Foundation Upgrade

This branch begins the group-system implementation without replacing the existing
Kotlin/Jetpack Compose screens or the current `groups` / `group_members` /
`chats` model.

## Migration

`supabase/migrations/20261127000100_group_foundation_upgrade.sql`

Adds the backend foundation for:

- ownership transfer with synchronized `groups` and `chats` owner/admin mirrors;
- group-scoped custom role definitions and member role assignments;
- expiring and use-limited invitation tokens;
- invitation-based membership joins;
- join requests and owner/admin approval;
- append-only group administration audit records.

Existing owner/admin/member values and existing groups remain valid. The migration
does not rename existing tables or replace the current message pipeline.

## RPC contract

All RPCs require an authenticated active GaGa session.

| RPC | Purpose |
| --- | --- |
| `gaga_group_transfer_ownership(p_group_id, p_new_owner_id)` | Transfer ownership to an existing member |
| `gaga_group_create_invite(p_group_id, p_expires_in_seconds, p_max_uses)` | Create a token; return value is the invitation token |
| `gaga_group_revoke_invite(p_token)` | Revoke an invitation |
| `gaga_group_join_by_invite(p_token)` | Join the group and synchronize chat participants |
| `gaga_group_request_to_join(p_group_id)` | Submit a membership request |
| `gaga_group_review_join_request(p_request_id, p_approve)` | Owner/admin approves or rejects a request |
| `gaga_group_create_custom_role(p_group_id, p_role_key, p_display_name, p_permissions)` | Create or update a group-scoped role definition |
| `gaga_group_assign_custom_role(p_group_id, p_user_id, p_role_key)` | Assign a custom role to a regular member |

Invitation expiry accepts 5 minutes through 30 days; null means no expiry.
Use limits accept 1 through 500; null means unlimited. Group joins enforce the
current 100-member ceiling. QR codes should encode a GaGa deep link containing
the returned opaque invitation token, never a database row ID or user credential.

## Important integration status

This migration is backend groundwork, not the completed group feature release.
The Android client still needs:
1. DTOs and repository methods for these RPCs;
2. group-info UI integration that follows the existing GaGa component system;
3. custom-role display and permission-aware action rendering;
4. invitation deep-link routing and QR generation;
5. join-request inbox and review UI;
6. audit-history UI;
7. automated database tests and Android unit/instrumentation tests.

The custom-role permission JSON is currently stored as a definition. Existing
message/admin RPCs have not yet been migrated to enforce those custom permission
keys. Do not expose custom-role assignment as a production permission boundary
until every privileged RPC uses the same server-side permission evaluator.

## Apply and verify

Do not apply this migration to production merely by merging the branch. First
run it against a staging Supabase project, then test:
- owner transfer and old/new owner role changes;
- group and chat mirror consistency after transfer and invite join;
- invalid, expired, revoked, exhausted, and reused invitation tokens;
- duplicate join requests and capacity enforcement;
- non-admin denial for invitation creation/revocation and request review;
- custom-role creation/assignment authorization;
- RLS denial for direct access to management tables.

Only deploy after the SQL has passed those checks and the matching Android client
work has landed.
