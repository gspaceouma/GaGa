-- Account-wide chat defaults: read/write RPCs for `chat_preferences.defaults`.
--
-- WHY THIS EXISTS
-- ---------------
-- `20261206000100_consolidate_duplicate_state.sql` (D9) made disappearing
-- messages real: `messages.expires_at` is stamped by the
-- `trg_messages_disappearing_default` trigger from
-- `chat_preferences.defaults->>'disappearingDefault'`, and
-- `public.gaga_cleanup_expired_messages()` soft-deletes expired rows.
--
-- The backend half was therefore complete, but the client half was not: the
-- Settings Center row `chats.disappearingDefault` wrote the choice to a local
-- DataStore only. `chat_preferences` was never written, so the trigger always
-- read NULL and *no message ever expired*. The toggle was cosmetic.
--
-- These two functions are the missing write/read path. They are deliberately
-- narrow: `chat_preferences` is the account-wide defaults document (see the D1b
-- comment in the consolidation migration), so only known keys are accepted and
-- per-conversation overrides stay in `chat_user_settings`.
--
-- Idempotent: safe to re-run.

-- ---------------------------------------------------------------------------
-- Read
-- ---------------------------------------------------------------------------
create or replace function public.gaga_get_chat_defaults()
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  v_uid uuid := auth.uid();
begin
  if v_uid is null or not gaga_private.session_active() then
    return '{}'::jsonb;
  end if;

  return coalesce(
    (select p.defaults from public.chat_preferences p where p.owner_id = v_uid),
    '{}'::jsonb
  );
end $$;

revoke all on function public.gaga_get_chat_defaults() from public, anon;
grant execute on function public.gaga_get_chat_defaults() to authenticated;

comment on function public.gaga_get_chat_defaults() is
  'Returns the signed-in account''s account-wide chat defaults '
  '(chat_preferences.defaults). Empty object when nothing is saved or when the '
  'session is not active.';

-- ---------------------------------------------------------------------------
-- Write (merge)
-- ---------------------------------------------------------------------------
create or replace function public.gaga_save_chat_defaults(p_defaults jsonb)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_uid uuid := auth.uid();
  v_disappearing text;
  v_merged jsonb;
begin
  if v_uid is null or not gaga_private.session_active() then
    raise exception 'Sign in required' using errcode = '42501';
  end if;

  if p_defaults is null or jsonb_typeof(p_defaults) <> 'object' then
    raise exception 'Invalid chat defaults payload' using errcode = '22023';
  end if;

  -- Reject unknown keys instead of storing them. A silently accepted typo would
  -- create a preference that no consumer ever reads, which is exactly the class
  -- of bug this function exists to remove.
  if exists (
    select 1
      from jsonb_object_keys(p_defaults) as k
     where k not in ('disappearingDefault')
  ) then
    raise exception 'Unknown chat default key' using errcode = '22023';
  end if;

  v_disappearing := p_defaults ->> 'disappearingDefault';
  if v_disappearing is not null
     and lower(v_disappearing) not in ('off', '24 hours', '7 days', '90 days') then
    raise exception 'Invalid disappearingDefault' using errcode = '22023';
  end if;

  insert into public.chat_preferences (owner_id, defaults, updated_at)
  values (v_uid, p_defaults, timezone('utc', now()))
  on conflict (owner_id) do update
    set defaults = public.chat_preferences.defaults || excluded.defaults,
        updated_at = timezone('utc', now())
  returning defaults into v_merged;

  return v_merged;
end $$;

revoke all on function public.gaga_save_chat_defaults(jsonb) from public, anon;
grant execute on function public.gaga_save_chat_defaults(jsonb) to authenticated;

comment on function public.gaga_save_chat_defaults(jsonb) is
  'Merges validated account-wide chat defaults into chat_preferences.defaults '
  'for the signed-in account and returns the merged document. '
  'disappearingDefault drives the messages.expires_at trigger.';

-- ---------------------------------------------------------------------------
-- Backfill sanity: nothing to do. Existing accounts have no row, which means
-- "never expires", the same behaviour they had before this migration.
-- ---------------------------------------------------------------------------
