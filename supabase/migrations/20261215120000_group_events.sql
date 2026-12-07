-- Group events.
--
-- WHY THIS EXISTS
-- ---------------
-- `CircleTool.EVENTS` is surfaced for General, Friends, Class, Work and Business
-- circles, but until now the chip had no destination. This migration adds the
-- durable half: a per-group event with an RSVP map.
--
-- DESIGN
-- ------
--   * One row per event in `public.group_events`. RSVPs live in a jsonb object
--     (`{ "<user uuid>": "going" | "maybe" | "declined" }`) because the read
--     pattern is always "show me this event with everyone's answer" — a join
--     table would add a second round trip for no benefit.
--   * RLS is enabled with **no** table policies, matching `group_audit_logs`:
--     every read and write goes through a SECURITY DEFINER RPC that checks
--     membership itself. Direct PostgREST access is denied by default.
--   * Membership is `auth.uid()::text = any(groups.participants)`, the same
--     predicate the announcements RPCs use.
--   * Only the creator or a group owner/admin may delete an event.
--
-- Idempotent: safe to re-run.

-- ---------------------------------------------------------------------------
-- Storage
-- ---------------------------------------------------------------------------
create table if not exists public.group_events (
  id uuid primary key default gen_random_uuid(),
  group_id uuid not null references public.groups(id) on delete cascade,
  created_by uuid not null references auth.users(id) on delete cascade,
  title text not null check (char_length(btrim(title)) between 1 and 120),
  description text check (description is null or char_length(description) <= 2000),
  starts_at timestamptz not null,
  ends_at timestamptz,
  location text check (location is null or char_length(location) <= 200),
  rsvps jsonb not null default '{}'::jsonb
    check (jsonb_typeof(rsvps) = 'object'),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint group_events_time_order check (ends_at is null or ends_at >= starts_at)
);

create index if not exists group_events_group_start_idx
  on public.group_events(group_id, starts_at);

alter table public.group_events enable row level security;

comment on table public.group_events is
  'Group calendar entries. Reads/writes are RPC-only; RLS intentionally has no '
  'table policies.';

-- ---------------------------------------------------------------------------
-- Read
-- ---------------------------------------------------------------------------
create or replace function public.gaga_group_events(p_group_id uuid)
returns setof public.group_events
language plpgsql
stable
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
    select 1 from public.groups g
     where g.id = p_group_id
       and v_uid::text = any (coalesce(g.participants, '{}'::text[]))
  ) then
    raise exception 'Group unavailable' using errcode = '42501';
  end if;

  return query
    select e.*
      from public.group_events e
     where e.group_id = p_group_id
     order by e.starts_at asc;
end $$;

revoke all on function public.gaga_group_events(uuid) from public, anon;
grant execute on function public.gaga_group_events(uuid) to authenticated;

-- ---------------------------------------------------------------------------
-- Create
-- ---------------------------------------------------------------------------
create or replace function public.gaga_group_event_create(
  p_group_id uuid,
  p_title text,
  p_starts_at timestamptz,
  p_ends_at timestamptz default null,
  p_description text default null,
  p_location text default null
)
returns public.group_events
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_uid uuid := auth.uid();
  v_title text := btrim(coalesce(p_title, ''));
  v_row public.group_events;
begin
  if v_uid is null or not gaga_private.session_active() then
    raise exception 'Sign in required' using errcode = '42501';
  end if;

  if not exists (
    select 1 from public.groups g
     where g.id = p_group_id
       and v_uid::text = any (coalesce(g.participants, '{}'::text[]))
  ) then
    raise exception 'Group unavailable' using errcode = '42501';
  end if;

  if char_length(v_title) < 1 or char_length(v_title) > 120 then
    raise exception 'Event title must be 1-120 characters' using errcode = '22023';
  end if;

  if p_starts_at is null then
    raise exception 'Event needs a start time' using errcode = '22023';
  end if;

  if p_ends_at is not null and p_ends_at < p_starts_at then
    raise exception 'Event cannot end before it starts' using errcode = '22023';
  end if;

  insert into public.group_events(
    group_id, created_by, title, description, starts_at, ends_at, location
  ) values (
    p_group_id,
    v_uid,
    v_title,
    nullif(btrim(coalesce(p_description, '')), ''),
    p_starts_at,
    p_ends_at,
    nullif(btrim(coalesce(p_location, '')), '')
  )
  returning * into v_row;

  insert into public.group_audit_logs(group_id, actor_id, action, details)
  values (p_group_id, v_uid, 'event_created', jsonb_build_object('event_id', v_row.id));

  return v_row;
end $$;

revoke all on function public.gaga_group_event_create(uuid, text, timestamptz, timestamptz, text, text)
  from public, anon;
grant execute on function public.gaga_group_event_create(uuid, text, timestamptz, timestamptz, text, text)
  to authenticated;

-- ---------------------------------------------------------------------------
-- RSVP
-- ---------------------------------------------------------------------------
create or replace function public.gaga_group_event_rsvp(
  p_event_id uuid,
  p_status text
)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_uid uuid := auth.uid();
  v_status text := lower(btrim(coalesce(p_status, '')));
  v_group uuid;
  v_rsvps jsonb;
begin
  if v_uid is null or not gaga_private.session_active() then
    raise exception 'Sign in required' using errcode = '42501';
  end if;

  if v_status not in ('going', 'maybe', 'declined') then
    raise exception 'Unknown RSVP status' using errcode = '22023';
  end if;

  select e.group_id into v_group
    from public.group_events e
   where e.id = p_event_id;

  if v_group is null then
    raise exception 'Event unavailable' using errcode = '42501';
  end if;

  if not exists (
    select 1 from public.groups g
     where g.id = v_group
       and v_uid::text = any (coalesce(g.participants, '{}'::text[]))
  ) then
    raise exception 'Group unavailable' using errcode = '42501';
  end if;

  update public.group_events e
     set rsvps = coalesce(e.rsvps, '{}'::jsonb) || jsonb_build_object(v_uid::text, v_status),
         updated_at = now()
   where e.id = p_event_id
  returning e.rsvps into v_rsvps;

  return coalesce(v_rsvps, '{}'::jsonb);
end $$;

revoke all on function public.gaga_group_event_rsvp(uuid, text) from public, anon;
grant execute on function public.gaga_group_event_rsvp(uuid, text) to authenticated;

-- ---------------------------------------------------------------------------
-- Delete
-- ---------------------------------------------------------------------------
create or replace function public.gaga_group_event_delete(p_event_id uuid)
returns boolean
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_uid uuid := auth.uid();
  v_group uuid;
  v_creator uuid;
  v_allowed boolean := false;
begin
  if v_uid is null or not gaga_private.session_active() then
    raise exception 'Sign in required' using errcode = '42501';
  end if;

  select e.group_id, e.created_by into v_group, v_creator
    from public.group_events e
   where e.id = p_event_id;

  if v_group is null then
    return false;
  end if;

  if v_creator = v_uid or gaga_private.is_group_admin(v_group, v_uid) then
    v_allowed := true;
  end if;

  if not v_allowed then
    raise exception 'Not allowed to delete this event' using errcode = '42501';
  end if;

  delete from public.group_events e where e.id = p_event_id;

  insert into public.group_audit_logs(group_id, actor_id, action, details)
  values (v_group, v_uid, 'event_deleted', jsonb_build_object('event_id', p_event_id));

  return true;
end $$;

revoke all on function public.gaga_group_event_delete(uuid) from public, anon;
grant execute on function public.gaga_group_event_delete(uuid) to authenticated;

notify pgrst, 'reload schema';
