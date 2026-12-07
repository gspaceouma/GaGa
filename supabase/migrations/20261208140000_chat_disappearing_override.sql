-- Per-chat disappearing-message override.
--
-- WHY THIS EXISTS
-- ---------------
-- `20261206000100_consolidate_duplicate_state.sql` (D9) made disappearing
-- messages real: `messages.expires_at` is stamped by
-- `trg_messages_disappearing_default` from the sender's GLOBAL
-- `chat_preferences.defaults->>'disappearingDefault'`.
-- `20261208120000_chat_defaults_sync.sql` added the read/write RPCs for that
-- global document.
--
-- What was still missing is the per-conversation override. Every other
-- messenger lets one chat expire in 24 hours while the account default stays
-- off, and the roadmap calls for it. `chat_user_settings` is the canonical
-- per-user, per-chat preference table (see the D1 comment in the consolidation
-- migration), so the override belongs there rather than in a new table.
--
-- SEMANTICS
-- ---------
--   disappearing_seconds IS NULL  -> inherit the account-wide default
--   disappearing_seconds = 0      -> never expire in this chat
--   disappearing_seconds > 0      -> expire this chat's messages after N seconds
--
-- Only the three values the UI offers are accepted (0, 86400, 604800, 7776000);
-- anything else is rejected rather than silently coerced, so a client bug
-- cannot quietly disable expiry for a user who asked for it.
--
-- Idempotent: safe to re-run.

-- ---------------------------------------------------------------------------
-- Storage
-- ---------------------------------------------------------------------------
alter table public.chat_user_settings
  add column if not exists disappearing_seconds integer;

comment on column public.chat_user_settings.disappearing_seconds is
  'Per-chat disappearing-message override in seconds. NULL = inherit the '
  'account-wide chat_preferences.defaults->>''disappearingDefault''; 0 = never '
  'expire in this chat; 86400 / 604800 / 7776000 = 24 hours / 7 days / 90 days.';

-- A negative or arbitrary value would make `expires_at` land in the past and
-- silently delete every new message, so constrain it at the storage layer too.
do $$
begin
  if not exists (
    select 1 from pg_constraint
    where conname = 'chat_user_settings_disappearing_seconds_check'
      and conrelid = 'public.chat_user_settings'::regclass
  ) then
    alter table public.chat_user_settings
      add constraint chat_user_settings_disappearing_seconds_check
      check (
        disappearing_seconds is null
        or disappearing_seconds in (0, 86400, 604800, 7776000)
      );
  end if;
end $$;

-- ---------------------------------------------------------------------------
-- Read
-- ---------------------------------------------------------------------------
create or replace function public.gaga_get_chat_disappearing(p_chat_id text)
returns integer
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  v_uid uuid := auth.uid();
  v_seconds integer;
begin
  if v_uid is null or not gaga_private.session_active() then
    raise exception 'Sign in required' using errcode = '42501';
  end if;

  -- Membership check first: an outsider must not be able to probe another
  -- chat's settings, even though the value itself is not sensitive.
  if not exists (
    select 1 from public.chats c
    where c.id = p_chat_id
      and v_uid::text = any (coalesce(c.participants, '{}'::text[]))
  ) then
    raise exception 'Chat unavailable' using errcode = '42501';
  end if;

  select s.disappearing_seconds
    into v_seconds
    from public.chat_user_settings s
   where s.chat_id = p_chat_id
     and s.user_id = v_uid;

  return v_seconds;
end $$;

revoke all on function public.gaga_get_chat_disappearing(text) from public, anon;
grant execute on function public.gaga_get_chat_disappearing(text) to authenticated;

comment on function public.gaga_get_chat_disappearing(text) is
  'Returns the signed-in user''s disappearing-message override for one chat. '
  'NULL means "inherit the account-wide default".';

-- ---------------------------------------------------------------------------
-- Write
-- ---------------------------------------------------------------------------
create or replace function public.gaga_save_chat_disappearing(
  p_chat_id text,
  p_seconds integer
)
returns integer
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_uid uuid := auth.uid();
begin
  if v_uid is null or not gaga_private.session_active() then
    raise exception 'Sign in required' using errcode = '42501';
  end if;

  if not exists (
    select 1 from public.chats c
    where c.id = p_chat_id
      and v_uid::text = any (coalesce(c.participants, '{}'::text[]))
  ) then
    raise exception 'Chat unavailable' using errcode = '42501';
  end if;

  if p_seconds is not null and p_seconds not in (0, 86400, 604800, 7776000) then
    raise exception 'Unsupported disappearing duration'
      using errcode = '22023';
  end if;

  insert into public.chat_user_settings (chat_id, user_id, disappearing_seconds, updated_at)
  values (p_chat_id, v_uid, p_seconds, timezone('utc', now()))
  on conflict (chat_id, user_id) do update
    set disappearing_seconds = excluded.disappearing_seconds,
        updated_at = timezone('utc', now());

  return p_seconds;
end $$;

revoke all on function public.gaga_save_chat_disappearing(text, integer) from public, anon;
grant execute on function public.gaga_save_chat_disappearing(text, integer) to authenticated;

comment on function public.gaga_save_chat_disappearing(text, integer) is
  'Sets the signed-in user''s per-chat disappearing-message override. Pass NULL '
  'to inherit the account default, 0 to disable expiry for this chat.';

-- ---------------------------------------------------------------------------
-- Stamp `messages.expires_at` from the override, then the global default
-- ---------------------------------------------------------------------------
create or replace function gaga_private.apply_disappearing_default()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_override integer;
  v_has_override boolean := false;
  v_default text;
  v_interval interval;
begin
  -- An explicit expiry from the caller always wins.
  if new.expires_at is not null then
    return new;
  end if;

  -- The per-chat override is the sender's own preference, so it is keyed by
  -- (chat_id, sender_id). A row that exists with a NULL value still means
  -- "inherit", which is why the flag is tracked separately from the value.
  select s.disappearing_seconds, true
    into v_override, v_has_override
    from public.chat_user_settings s
   where s.chat_id = new.chat_id
     and s.user_id = new.sender_id;

  if v_has_override and v_override is not null then
    if v_override > 0 then
      new.expires_at :=
        coalesce(new.created_at, timezone('utc', now())) + make_interval(secs => v_override);
    end if;
    -- v_override = 0 means "never expire in this chat": leave expires_at NULL
    -- and do NOT fall through to the account default.
    return new;
  end if;

  select p.defaults ->> 'disappearingDefault'
    into v_default
    from public.chat_preferences p
   where p.owner_id = new.sender_id;

  v_interval := gaga_private.disappearing_interval(v_default);
  if v_interval is not null then
    new.expires_at := coalesce(new.created_at, timezone('utc', now())) + v_interval;
  end if;
  return new;
end $$;

drop trigger if exists trg_messages_disappearing_default on public.messages;
create trigger trg_messages_disappearing_default
  before insert on public.messages
  for each row execute function gaga_private.apply_disappearing_default();
