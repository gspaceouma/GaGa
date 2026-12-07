-- =============================================================================
-- Add a participant to a live call.
-- =============================================================================
-- Group calls are created with `participant_ids = {caller, callee}`. Before this
-- migration there was no server-authorised way to grow that list, so a live call
-- could never gain a third person even though `livekit-token` already accepts
-- any id listed in `participant_ids`.
--
-- Policy enforced here (not in the client):
--   * the caller must hold a live session (`gaga_private.session_active()`);
--   * the call must exist and still be live (no `ended_at`, non-terminal status);
--   * only a current participant may invite someone else;
--   * the invitee must be a real user and a member of the call's chat, so a
--     participant cannot drag an unrelated stranger into the room;
--   * neither side may have blocked the other;
--   * the invitee is not already on the list (idempotent, no duplicates).
--
-- The function is SECURITY DEFINER because `call_history` has no client write
-- policy for `participant_ids`; every write goes through this single audited
-- entry point.
-- =============================================================================

create or replace function public.gaga_call_add_participant(
  p_call_id uuid,
  p_user_id uuid
) returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_uid uuid := (select auth.uid());
  v_call public.call_history%rowtype;
  v_chat public.chats%rowtype;
  v_participants text[];
begin
  if v_uid is null then
    return jsonb_build_object('error', 'UNAUTHENTICATED');
  end if;
  if not gaga_private.session_active() then
    return jsonb_build_object('error', 'SESSION_INACTIVE');
  end if;
  if p_call_id is null or p_user_id is null then
    return jsonb_build_object('error', 'INVALID_REQUEST');
  end if;

  -- Lock the row so two concurrent invites cannot interleave and drop one id.
  select * into v_call from public.call_history where id = p_call_id for update;
  if not found then
    return jsonb_build_object('error', 'CALL_NOT_FOUND');
  end if;

  if v_call.ended_at is not null
     or v_call.status not in ('calling', 'ringing', 'connecting', 'connected', 'accepted', 'reconnecting') then
    return jsonb_build_object('error', 'CALL_NOT_LIVE');
  end if;

  v_participants := coalesce(v_call.participant_ids, '{}'::text[]);

  if not (
    v_uid = v_call.caller_id
    or v_uid = v_call.callee_id
    or v_uid::text = any(v_participants)
  ) then
    return jsonb_build_object('error', 'NOT_A_PARTICIPANT');
  end if;

  if p_user_id = v_call.caller_id or p_user_id = v_call.callee_id
     or p_user_id::text = any(v_participants) then
    return jsonb_build_object(
      'error', 'ALREADY_PARTICIPANT',
      'participant_ids', v_participants
    );
  end if;

  if not exists (select 1 from public.users where id = p_user_id) then
    return jsonb_build_object('error', 'USER_NOT_FOUND');
  end if;

  -- The invitee must belong to the same conversation. `call_history.chat_id`
  -- predates the `conversation_id` alias, so read the chat row directly.
  select * into v_chat from public.chats where id = v_call.chat_id;
  if not found then
    return jsonb_build_object('error', 'CHAT_NOT_FOUND');
  end if;
  if not (p_user_id::text = any(coalesce(v_chat.participants, '{}'::text[]))) then
    return jsonb_build_object('error', 'NOT_CHAT_MEMBER');
  end if;

  if exists (
    select 1 from public.blocked_users
    where (blocker_id = v_uid and blocked_id = p_user_id)
       or (blocker_id = p_user_id and blocked_id = v_uid)
  ) then
    return jsonb_build_object('error', 'BLOCKED');
  end if;

  v_participants := array_append(v_participants, p_user_id::text);

  update public.call_history
  set participant_ids = v_participants,
      last_heartbeat_at = now()
  where id = p_call_id;

  return jsonb_build_object(
    'call_id', p_call_id,
    'participant_ids', v_participants,
    'added', p_user_id
  );
end $$;

revoke all on function public.gaga_call_add_participant(uuid, uuid) from public, anon;
grant execute on function public.gaga_call_add_participant(uuid, uuid) to authenticated;

notify pgrst, 'reload schema';
