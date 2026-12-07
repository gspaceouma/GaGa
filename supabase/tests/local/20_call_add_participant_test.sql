-- =============================================================================
-- Behavioural tests for 20261215130000_call_add_participant.sql
-- =============================================================================
-- The RPC reports policy failures as {"error": "<CODE>"} rather than raising,
-- so each case asserts on the returned code. Anything that is *allowed* must
-- also be checked against the stored row, because the whole point is that the
-- participant list is what `livekit-token` reads when the invitee joins.
-- =============================================================================

-- alice: caller.  bob: callee.  dave: chat member, not in the call.
-- erin: not in the chat.  frank: blocked by alice.
insert into auth.users (id) values
  ('aaaaaaaa-0000-0000-0000-000000000001'),
  ('aaaaaaaa-0000-0000-0000-000000000002'),
  ('aaaaaaaa-0000-0000-0000-000000000004'),
  ('aaaaaaaa-0000-0000-0000-000000000005'),
  ('aaaaaaaa-0000-0000-0000-000000000006')
on conflict do nothing;

insert into public.users (id, display_name) values
  ('aaaaaaaa-0000-0000-0000-000000000001', 'Alice'),
  ('aaaaaaaa-0000-0000-0000-000000000002', 'Bob'),
  ('aaaaaaaa-0000-0000-0000-000000000004', 'Dave'),
  ('aaaaaaaa-0000-0000-0000-000000000005', 'Erin'),
  ('aaaaaaaa-0000-0000-0000-000000000006', 'Frank')
on conflict do nothing;

insert into public.chats (id, type, participants) values (
  'bbbbbbbb-0000-0000-0000-000000000001',
  'group',
  array[
    'aaaaaaaa-0000-0000-0000-000000000001',
    'aaaaaaaa-0000-0000-0000-000000000002',
    'aaaaaaaa-0000-0000-0000-000000000004',
    'aaaaaaaa-0000-0000-0000-000000000006'
  ]
) on conflict do nothing;

insert into public.call_history (
  id, chat_id, caller_id, callee_id, participant_ids, status, started_at
) values (
  'cccccccc-0000-0000-0000-000000000001',
  'bbbbbbbb-0000-0000-0000-000000000001',
  'aaaaaaaa-0000-0000-0000-000000000001',
  'aaaaaaaa-0000-0000-0000-000000000002',
  array['aaaaaaaa-0000-0000-0000-000000000001', 'aaaaaaaa-0000-0000-0000-000000000002'],
  'connected',
  now()
) on conflict do nothing;

insert into public.blocked_users (blocker_id, blocked_id) values
  ('aaaaaaaa-0000-0000-0000-000000000001', 'aaaaaaaa-0000-0000-0000-000000000006')
on conflict do nothing;

-- ---------------------------------------------------------------------------
-- 1. The caller can add a chat member who is not yet in the call.
-- ---------------------------------------------------------------------------
select set_config('request.jwt.claim.sub', 'aaaaaaaa-0000-0000-0000-000000000001', false);
set role authenticated;

create temp table add_ok as
  select public.gaga_call_add_participant(
    'cccccccc-0000-0000-0000-000000000001',
    'aaaaaaaa-0000-0000-0000-000000000004'
  ) as body;

reset role;

select public.test_assert(
  (select body ->> 'error' from add_ok) is null,
  'caller may add a chat member'
);
select public.test_assert(
  (select body -> 'participant_ids' ? 'aaaaaaaa-0000-0000-0000-000000000004' from add_ok),
  'response lists the new participant'
);
select public.test_assert(
  (select participant_ids from public.call_history
    where id = 'cccccccc-0000-0000-0000-000000000001')
    @> array['aaaaaaaa-0000-0000-0000-000000000004']::text[],
  'participant_ids is persisted'
);
select public.test_assert(
  (select array_length(participant_ids, 1) from public.call_history
    where id = 'cccccccc-0000-0000-0000-000000000001') = 3,
  'participant_ids grew by exactly one'
);
select public.test_assert(
  (select last_heartbeat_at is not null from public.call_history
    where id = 'cccccccc-0000-0000-0000-000000000001'),
  'invite refreshes the heartbeat so the call is not swept as stale'
);

-- ---------------------------------------------------------------------------
-- 2. Adding the same person again is rejected, and does not duplicate the id.
-- ---------------------------------------------------------------------------
select set_config('request.jwt.claim.sub', 'aaaaaaaa-0000-0000-0000-000000000001', false);
set role authenticated;

create temp table add_twice as
  select public.gaga_call_add_participant(
    'cccccccc-0000-0000-0000-000000000001',
    'aaaaaaaa-0000-0000-0000-000000000004'
  ) as body;

reset role;

select public.test_assert(
  (select body ->> 'error' from add_twice) = 'ALREADY_PARTICIPANT',
  'repeat invite is rejected as ALREADY_PARTICIPANT'
);
select public.test_assert(
  (select array_length(participant_ids, 1) from public.call_history
    where id = 'cccccccc-0000-0000-0000-000000000001') = 3,
  'rejected repeat invite leaves the list unchanged'
);

-- The callee is implicitly a participant even if the array were empty.
select set_config('request.jwt.claim.sub', 'aaaaaaaa-0000-0000-0000-000000000001', false);
set role authenticated;
create temp table add_callee as
  select public.gaga_call_add_participant(
    'cccccccc-0000-0000-0000-000000000001',
    'aaaaaaaa-0000-0000-0000-000000000002'
  ) as body;
reset role;

select public.test_assert(
  (select body ->> 'error' from add_callee) = 'ALREADY_PARTICIPANT',
  'the callee cannot be invited to their own call'
);

-- ---------------------------------------------------------------------------
-- 3. A non-member of the chat cannot be dragged in.
-- ---------------------------------------------------------------------------
select set_config('request.jwt.claim.sub', 'aaaaaaaa-0000-0000-0000-000000000001', false);
set role authenticated;
create temp table add_outsider as
  select public.gaga_call_add_participant(
    'cccccccc-0000-0000-0000-000000000001',
    'aaaaaaaa-0000-0000-0000-000000000005'
  ) as body;
reset role;

select public.test_assert(
  (select body ->> 'error' from add_outsider) = 'NOT_CHAT_MEMBER',
  'outsider is rejected as NOT_CHAT_MEMBER'
);

-- ---------------------------------------------------------------------------
-- 4. A blocked pair is rejected.
-- ---------------------------------------------------------------------------
select set_config('request.jwt.claim.sub', 'aaaaaaaa-0000-0000-0000-000000000001', false);
set role authenticated;
create temp table add_blocked as
  select public.gaga_call_add_participant(
    'cccccccc-0000-0000-0000-000000000001',
    'aaaaaaaa-0000-0000-0000-000000000006'
  ) as body;
reset role;

select public.test_assert(
  (select body ->> 'error' from add_blocked) = 'BLOCKED',
  'blocked invitee is rejected as BLOCKED'
);

-- ---------------------------------------------------------------------------
-- 5. Someone who is not on the participant list cannot invite.
-- ---------------------------------------------------------------------------
select set_config('request.jwt.claim.sub', 'aaaaaaaa-0000-0000-0000-000000000006', false);
set role authenticated;
create temp table add_by_outsider as
  select public.gaga_call_add_participant(
    'cccccccc-0000-0000-0000-000000000001',
    'aaaaaaaa-0000-0000-0000-000000000005'
  ) as body;
reset role;

select public.test_assert(
  (select body ->> 'error' from add_by_outsider) = 'NOT_A_PARTICIPANT',
  'non-participant cannot invite'
);

-- ---------------------------------------------------------------------------
-- 6. The callee *is* a participant, so the callee may invite.
-- ---------------------------------------------------------------------------
select set_config('request.jwt.claim.sub', 'aaaaaaaa-0000-0000-0000-000000000002', false);
set role authenticated;
create temp table add_by_callee as
  select public.gaga_call_add_participant(
    'cccccccc-0000-0000-0000-000000000001',
    'aaaaaaaa-0000-0000-0000-000000000005'
  ) as body;
reset role;

-- Erin is still not in the chat, so the chat check (not the participant check)
-- is what fires here; that ordering is deliberate.
select public.test_assert(
  (select body ->> 'error' from add_by_callee) = 'NOT_CHAT_MEMBER',
  'callee passes the participant check and hits the chat check'
);

-- ---------------------------------------------------------------------------
-- 7. An ended call rejects every invite.
-- ---------------------------------------------------------------------------
update public.call_history
   set status = 'ended', ended_at = now()
 where id = 'cccccccc-0000-0000-0000-000000000001';

select set_config('request.jwt.claim.sub', 'aaaaaaaa-0000-0000-0000-000000000001', false);
set role authenticated;
create temp table add_ended as
  select public.gaga_call_add_participant(
    'cccccccc-0000-0000-0000-000000000001',
    'aaaaaaaa-0000-0000-0000-000000000004'
  ) as body;
reset role;

select public.test_assert(
  (select body ->> 'error' from add_ended) = 'CALL_NOT_LIVE',
  'ended call is rejected as CALL_NOT_LIVE'
);

update public.call_history
   set status = 'connected', ended_at = null
 where id = 'cccccccc-0000-0000-0000-000000000001';

-- ---------------------------------------------------------------------------
-- 8. Unknown call and unknown user.
-- ---------------------------------------------------------------------------
select set_config('request.jwt.claim.sub', 'aaaaaaaa-0000-0000-0000-000000000001', false);
set role authenticated;
create temp table add_missing_call as
  select public.gaga_call_add_participant(
    gen_random_uuid(), 'aaaaaaaa-0000-0000-0000-000000000004'
  ) as body;
reset role;

select public.test_assert(
  (select body ->> 'error' from add_missing_call) = 'CALL_NOT_FOUND',
  'unknown call is rejected as CALL_NOT_FOUND'
);

-- ---------------------------------------------------------------------------
-- 9. Unauthenticated and inactive-session callers are rejected.
-- ---------------------------------------------------------------------------
select set_config('request.jwt.claim.sub', '', false);
set role authenticated;
create temp table add_anon as
  select public.gaga_call_add_participant(
    'cccccccc-0000-0000-0000-000000000001',
    'aaaaaaaa-0000-0000-0000-000000000004'
  ) as body;
reset role;

select public.test_assert(
  (select body ->> 'error' from add_anon) = 'UNAUTHENTICATED',
  'missing JWT claim is rejected as UNAUTHENTICATED'
);

update gaga_private.test_flags set session_active = false;
select set_config('request.jwt.claim.sub', 'aaaaaaaa-0000-0000-0000-000000000001', false);
set role authenticated;
create temp table add_stale_session as
  select public.gaga_call_add_participant(
    'cccccccc-0000-0000-0000-000000000001',
    'aaaaaaaa-0000-0000-0000-000000000004'
  ) as body;
reset role;
update gaga_private.test_flags set session_active = true;

select public.test_assert(
  (select body ->> 'error' from add_stale_session) = 'SESSION_INACTIVE',
  'logged-out session is rejected as SESSION_INACTIVE'
);

-- ---------------------------------------------------------------------------
-- 10. Grants and RLS posture.
-- ---------------------------------------------------------------------------
select public.test_assert(
  not has_function_privilege('anon', 'public.gaga_call_add_participant(uuid,uuid)', 'execute'),
  'anon must not execute gaga_call_add_participant'
);
select public.test_assert(
  has_function_privilege('authenticated', 'public.gaga_call_add_participant(uuid,uuid)', 'execute'),
  'authenticated may execute gaga_call_add_participant'
);
select public.test_assert(
  (select prosecdef from pg_proc where oid = 'public.gaga_call_add_participant(uuid,uuid)'::regprocedure),
  'gaga_call_add_participant is SECURITY DEFINER'
);
select public.test_assert(
  (select proconfig from pg_proc where oid = 'public.gaga_call_add_participant(uuid,uuid)'::regprocedure)
    @> array['search_path=""']::text[],
  'gaga_call_add_participant pins an empty search_path'
);

select 'call_add_participant: all assertions passed' as result;
