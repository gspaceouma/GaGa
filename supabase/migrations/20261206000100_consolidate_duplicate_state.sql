-- ===========================================================================
-- 20261206000100_consolidate_duplicate_state.sql
--
-- Phase C — backend duplication consolidation.
--
-- HARD RULES ENFORCED BY THIS MIGRATION
--   1. Additive only. No DROP TABLE, no DROP COLUMN, no REVOKE of a live RPC.
--   2. Every legacy name keeps working. Where a table is superseded it is
--      renamed to *_legacy (data preserved) and a compatibility VIEW with
--      INSTEAD OF triggers is installed under the original name. This is the
--      exact pattern already used for public.device_tokens in
--      20260925000100_backend_completion.sql.
--   3. The latest build and every previous build keep functioning. Older
--      clients that write the legacy shape are transparently mapped onto the
--      canonical shape.
--
-- CONCERNS ADDRESSED
--   D1  per-chat preferences existed in three places:
--         chat_user_settings   (canonical, live)
--         per_chat_preferences (orphan, 0 references anywhere)
--         chat_preferences     (account-wide defaults; retained as the
--                               canonical home for the global
--                               disappearingDefault)
--   D2  read state was double-written by the client: chat_reads cursor AND
--       messages.read_at. Server now derives per-message read_at from the
--       cursor so the client no longer has to write both.
--   D3  match_contacts / discover_contacts were near-duplicates with SWAPPED
--       positional arguments. Both names are kept; a single internal entry
--       point now makes the argument order explicit and impossible to mix up.
--   D9  disappearingDefault was a client-side DataStore string with no server
--       enforcement. Now a real global default backed by messages.expires_at.
-- ===========================================================================

-- ---------------------------------------------------------------------------
-- D1. per_chat_preferences  ->  compatibility view over chat_user_settings
-- ---------------------------------------------------------------------------
-- Step 1: preserve the original table under a _legacy name (data intact).
do $$
begin
  if exists (
    select 1 from information_schema.tables
    where table_schema = 'public'
      and table_name = 'per_chat_preferences'
      and table_type = 'BASE TABLE'
  ) and not exists (
    select 1 from information_schema.tables
    where table_schema = 'public' and table_name = 'per_chat_preferences_legacy'
  ) then
    alter table public.per_chat_preferences rename to per_chat_preferences_legacy;
  end if;
end $$;

-- Step 2: backfill anything the legacy table holds into the canonical table.
-- Only the three keys the canonical table models are lifted; the full jsonb
-- stays in *_legacy so no information is lost.
do $$
begin
  if exists (
    select 1 from information_schema.tables
    where table_schema = 'public' and table_name = 'per_chat_preferences_legacy'
  ) then
    insert into public.chat_user_settings (chat_id, user_id, pinned, muted, archived, updated_at)
    select
      l.chat_id,
      l.user_id,
      coalesce((l.prefs ->> 'pinned')::boolean, false),
      coalesce((l.prefs ->> 'muted')::boolean, false),
      coalesce((l.prefs ->> 'archived')::boolean, false),
      coalesce(l.updated_at, timezone('utc', now()))
    from public.per_chat_preferences_legacy l
    on conflict (chat_id, user_id) do nothing;  -- canonical row always wins
  end if;
end $$;

-- Step 3: the compatibility view. Reads are scoped to the caller, so the
-- default (owner-privileged) view cannot leak other users' rows.
create or replace view public.per_chat_preferences as
select
  s.chat_id,
  s.user_id,
  jsonb_build_object(
    'pinned',   s.pinned,
    'muted',    s.muted,
    'archived', s.archived
  ) as prefs,
  s.updated_at
from public.chat_user_settings s
where s.user_id = auth.uid();

comment on view public.per_chat_preferences is
  'Compatibility shim. Canonical storage is public.chat_user_settings. '
  'Kept so older clients and any external integration that still reads or '
  'writes per_chat_preferences keep working. Do not add new columns here.';

revoke all on public.per_chat_preferences from public, anon;
grant select, insert, update, delete on public.per_chat_preferences to authenticated;

-- Step 4: INSTEAD OF triggers forward legacy writes onto the canonical table.
create or replace function gaga_private.per_chat_preferences_ins()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  if auth.uid() is null then
    raise exception 'Sign in required' using errcode = '42501';
  end if;
  if new.user_id is distinct from auth.uid() then
    raise exception 'Cannot write another user''s preferences' using errcode = '42501';
  end if;

  insert into public.chat_user_settings (chat_id, user_id, pinned, muted, archived, updated_at)
  values (
    new.chat_id,
    new.user_id,
    coalesce((new.prefs ->> 'pinned')::boolean, false),
    coalesce((new.prefs ->> 'muted')::boolean, false),
    coalesce((new.prefs ->> 'archived')::boolean, false),
    timezone('utc', now())
  )
  on conflict (chat_id, user_id) do update set
    pinned     = coalesce((new.prefs ->> 'pinned')::boolean,   public.chat_user_settings.pinned),
    muted      = coalesce((new.prefs ->> 'muted')::boolean,    public.chat_user_settings.muted),
    archived   = coalesce((new.prefs ->> 'archived')::boolean, public.chat_user_settings.archived),
    updated_at = timezone('utc', now());
  return new;
end $$;

create or replace function gaga_private.per_chat_preferences_upd()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  if auth.uid() is null then
    raise exception 'Sign in required' using errcode = '42501';
  end if;
  if old.user_id is distinct from auth.uid() then
    raise exception 'Cannot write another user''s preferences' using errcode = '42501';
  end if;

  update public.chat_user_settings
     set pinned     = coalesce((new.prefs ->> 'pinned')::boolean,   pinned),
         muted      = coalesce((new.prefs ->> 'muted')::boolean,    muted),
         archived   = coalesce((new.prefs ->> 'archived')::boolean, archived),
         updated_at = timezone('utc', now())
   where chat_id = old.chat_id and user_id = old.user_id;
  return new;
end $$;

create or replace function gaga_private.per_chat_preferences_del()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  if auth.uid() is null then
    raise exception 'Sign in required' using errcode = '42501';
  end if;
  if old.user_id is distinct from auth.uid() then
    raise exception 'Cannot write another user''s preferences' using errcode = '42501';
  end if;

  -- Deleting a preference row means "reset to defaults", not "forget the chat".
  update public.chat_user_settings
     set pinned = false, muted = false, archived = false, updated_at = timezone('utc', now())
   where chat_id = old.chat_id and user_id = old.user_id;
  return old;
end $$;

drop trigger if exists trg_per_chat_preferences_ins on public.per_chat_preferences;
create trigger trg_per_chat_preferences_ins
  instead of insert on public.per_chat_preferences
  for each row execute function gaga_private.per_chat_preferences_ins();

drop trigger if exists trg_per_chat_preferences_upd on public.per_chat_preferences;
create trigger trg_per_chat_preferences_upd
  instead of update on public.per_chat_preferences
  for each row execute function gaga_private.per_chat_preferences_upd();

drop trigger if exists trg_per_chat_preferences_del on public.per_chat_preferences;
create trigger trg_per_chat_preferences_del
  instead of delete on public.per_chat_preferences
  for each row execute function gaga_private.per_chat_preferences_del();

-- ---------------------------------------------------------------------------
-- D1b. chat_preferences is RETAINED, not merged.
-- It is the account-wide defaults document and is the correct home for the
-- global disappearingDefault. Nothing else may grow into it.
-- ---------------------------------------------------------------------------
comment on table public.chat_preferences is
  'Canonical account-wide messaging defaults (single row per owner). '
  'Holds the GLOBAL disappearingDefault under defaults->>''disappearingDefault''. '
  'Per-conversation overrides belong in chat_user_settings, never here.';

-- ---------------------------------------------------------------------------
-- D2. Single writer for read state.
-- chat_reads is the cursor; messages.read_at is the per-message receipt.
-- The client used to write both. A trigger on chat_reads now derives the
-- per-message receipts, so the two can never disagree.
-- ---------------------------------------------------------------------------
alter table public.messages add column if not exists read_at timestamptz;
alter table public.messages add column if not exists delivered_at timestamptz;

create index if not exists idx_messages_chat_unread
  on public.messages (chat_id, created_at)
  where read_at is null;

create or replace function gaga_private.sync_read_receipts()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  -- Advance per-message read receipts for every message the caller has now
  -- seen, as implied by the cursor they just moved. Never regress a timestamp.
  update public.messages m
     set read_at = coalesce(m.read_at, new.last_read_at)
   where m.chat_id = new.chat_id
     and m.sender_id <> new.user_id
     and coalesce(m.destroyed, false) = false
     and m.created_at <= new.last_read_at
     and m.read_at is null;
  return new;
end $$;

drop trigger if exists trg_chat_reads_sync_receipts on public.chat_reads;
create trigger trg_chat_reads_sync_receipts
  after insert or update of last_read_at on public.chat_reads
  for each row execute function gaga_private.sync_read_receipts();

comment on function gaga_private.sync_read_receipts() is
  'Derives messages.read_at from the chat_reads cursor. Makes chat_reads the '
  'single authoritative writer of read state; clients no longer double-write.';

-- ---------------------------------------------------------------------------
-- D3. Contact lookup — one internal entry point, both public names retained.
--
-- The two legacy functions take their arguments in OPPOSITE orders:
--   match_contacts   (p_emails,       p_phones)
--   discover_contacts(p_phone_hashes, p_email_hashes)
-- Unifying them naively silently corrupts discovery. The wrapper below makes
-- the mapping explicit and is the only place the order is expressed.
-- ---------------------------------------------------------------------------
create or replace function gaga_private.contact_lookup(
  p_emails text[],
  p_phones text[],
  p_hashed boolean
) returns jsonb
language sql
stable
security definer
set search_path = ''
as $$
  select gaga_private.contact_profiles(
    coalesce(p_emails, '{}'::text[]),
    coalesce(p_phones, '{}'::text[]),
    coalesce(p_hashed, false)
  )
$$;

revoke all on function gaga_private.contact_lookup(text[], text[], boolean) from public, anon, authenticated;

-- match_contacts: plaintext identifiers, emails first.
create or replace function public.match_contacts(
  p_emails text[] default '{}',
  p_phones text[] default '{}'
)
returns table(
  id uuid, name text, display_name text, username text, avatar text,
  is_verified boolean, is_premium boolean, phone text, email text
)
language sql
stable
security invoker
set search_path = ''
as $$
  select x.id, x.name, x.display_name, x.username, x.avatar,
         x.is_verified, x.is_premium, x.phone, x.email
  from jsonb_to_recordset(
    gaga_private.contact_lookup(
      p_emails => p_emails,
      p_phones => p_phones,
      p_hashed => false
    )
  ) as x(
    id uuid, name text, display_name text, username text, avatar text,
    is_verified boolean, is_premium boolean, phone text, email text
  )
$$;

-- discover_contacts: hashed identifiers, phones first (legacy order preserved).
create or replace function public.discover_contacts(
  p_phone_hashes text[] default '{}',
  p_email_hashes text[] default '{}'
)
returns table(
  id uuid, name text, display_name text, username text, avatar text, bio text,
  is_verified boolean, phone_hash text, email_hash text
)
language sql
stable
security invoker
set search_path = ''
as $$
  select x.id, x.name, x.display_name, x.username, x.avatar, x.bio,
         x.is_verified, x.phone_hash, x.email_hash
  from jsonb_to_recordset(
    gaga_private.contact_lookup(
      p_emails => p_email_hashes,   -- explicit: hashes travel in the email slot
      p_phones => p_phone_hashes,
      p_hashed => true
    )
  ) as x(
    id uuid, name text, display_name text, username text, avatar text, bio text,
    is_verified boolean, phone_hash text, email_hash text
  )
$$;

revoke all on function public.match_contacts(text[], text[]) from public, anon;
revoke all on function public.discover_contacts(text[], text[]) from public, anon;
grant execute on function public.match_contacts(text[], text[]) to authenticated;
grant execute on function public.discover_contacts(text[], text[]) to authenticated;

-- ---------------------------------------------------------------------------
-- D9. Disappearing messages — GLOBAL default, enforced server-side.
--
-- The client stored `chats.disappearingDefault` in DataStore only, so the
-- toggle did nothing on the server. Now:
--   * the global default lives in chat_preferences.defaults->>'disappearingDefault'
--   * messages.expires_at is stamped on insert from that default
--   * a service_role cleanup soft-deletes expired rows (destroyed = true)
--     so history is never physically removed.
-- ---------------------------------------------------------------------------
alter table public.messages add column if not exists expires_at timestamptz;

create index if not exists idx_messages_expires_at
  on public.messages (expires_at)
  where expires_at is not null and coalesce(destroyed, false) = false;

comment on column public.messages.expires_at is
  'Absolute expiry for disappearing messages. NULL = never expires. '
  'Stamped server-side from the sender''s GLOBAL disappearingDefault.';

-- Map the UI tokens to an interval. Unknown/off => NULL (never expires).
create or replace function gaga_private.disappearing_interval(p_value text)
returns interval
language sql
immutable
set search_path = ''
as $$
  select case lower(coalesce(p_value, 'off'))
    when '24 hours' then interval '24 hours'
    when '24h'      then interval '24 hours'
    when '7 days'   then interval '7 days'
    when '7d'       then interval '7 days'
    when '90 days'  then interval '90 days'
    when '90d'      then interval '90 days'
    else null
  end
$$;

create or replace function gaga_private.apply_disappearing_default()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_default text;
  v_interval interval;
begin
  -- An explicit expiry from the caller always wins.
  if new.expires_at is not null then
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

-- Soft-delete cleanup. A NEW function is added rather than replacing
-- public.cleanup_disappearing_messages(), whose body is provisioned outside
-- the migration chain and must not be overwritten blind.
create or replace function public.gaga_cleanup_expired_messages()
returns integer
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_count integer;
begin
  update public.messages
     set destroyed = true,
         destroyed_at = coalesce(destroyed_at, timezone('utc', now()))
   where expires_at is not null
     and expires_at <= timezone('utc', now())
     and coalesce(destroyed, false) = false;
  get diagnostics v_count = row_count;
  return v_count;
end $$;

revoke all on function public.gaga_cleanup_expired_messages() from public, anon, authenticated;
grant execute on function public.gaga_cleanup_expired_messages() to service_role;

comment on function public.gaga_cleanup_expired_messages() is
  'Soft-deletes messages past expires_at. Granted to service_role only; '
  'intended to be invoked by pg_cron or the housekeeping edge function.';

-- ---------------------------------------------------------------------------
-- D1c. Document the two remaining "pinned" concepts so they are never merged
-- by mistake. They are NOT duplicates.
-- ---------------------------------------------------------------------------
comment on column public.chat_user_settings.pinned is
  'Inbox pin: keeps this CONVERSATION at the top of this user''s chat list. '
  'Distinct from chat_pinned_messages, which pins an individual MESSAGE inside '
  'a conversation. Never merge the two.';

comment on table public.chat_pinned_messages is
  'Chat-wide pinned MESSAGES inside a conversation. Distinct from '
  'chat_user_settings.pinned (inbox conversation pin). Never merge the two.';

comment on table public.call_history is
  'Durable call record (duration, participants, outcome). Distinct from the '
  'CALL_EVENT message that renders the call bubble in the chat timeline. '
  'Both are required; call_history.chat_id links the two.';
