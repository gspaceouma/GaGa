-- Group announcements.
--
-- WHY THIS EXISTS
-- ---------------
-- The Phase 0 audit lists "group announcements" as one of five features with no
-- implementation anywhere in the tree. Groups already have owners, admins,
-- custom roles, invites and an audit log (`20261127000100_group_foundation_upgrade.sql`),
-- so the missing piece is not a permission system — it is a per-group switch
-- that limits posting to admins, plus the client-visible state to explain why
-- the composer is disabled.
--
-- DESIGN
-- ------
--   * The switch lives on `public.groups` (source of truth) and is mirrored onto
--     `public.chats` for the same reason `circle_type` is: the chat row and the
--     message trigger must be able to read it without joining groups on every
--     insert.
--   * Enforcement is a BEFORE INSERT trigger on `messages`, not a rewrite of
--     `public.enforce_message_insert_rules()`. That function is part of the
--     hosted baseline and is not in version control, so replacing it would be
--     guesswork. A second, additive trigger composes cleanly with it: whichever
--     fires first, an unauthorized message still fails.
--   * Admins are `chats.admins` (the same array `gaga_group_update` authorizes
--     against), so an owner or admin can always post.
--   * The toggle is admin-only, is recorded in `group_audit_logs`, and returns
--     the effective value so the client never has to guess.
--
-- Idempotent: safe to re-run.

-- ---------------------------------------------------------------------------
-- Storage
-- ---------------------------------------------------------------------------
alter table public.groups
  add column if not exists announcements_only boolean not null default false;

alter table public.chats
  add column if not exists announcements_only boolean not null default false;

comment on column public.groups.announcements_only is
  'When true, only group owners/admins may post messages. Mirrored onto '
  'public.chats so the message trigger and the chat row can read it directly.';

-- ---------------------------------------------------------------------------
-- Admin helper
-- ---------------------------------------------------------------------------
-- Several group RPCs inline the same `created_by OR uid = any(admins)` check.
-- A single helper keeps the announcements path consistent with them and gives
-- future group features one place to call.
create or replace function gaga_private.is_group_admin(p_group_id uuid, p_user uuid)
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
  select exists (
    select 1
      from public.groups g
     where g.id = p_group_id
       and (
         g.created_by = p_user
         or p_user::text = any (coalesce(g.admins, '{}'::text[]))
       )
  );
$$;

revoke all on function gaga_private.is_group_admin(uuid, uuid) from public, anon, authenticated;

-- ---------------------------------------------------------------------------
-- Read
-- ---------------------------------------------------------------------------
create or replace function public.gaga_group_announcements(p_group_id uuid)
returns boolean
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  v_uid uuid := auth.uid();
  v_only boolean;
begin
  if v_uid is null or not gaga_private.session_active() then
    raise exception 'Sign in required' using errcode = '42501';
  end if;

  -- Membership check: a non-member must not learn a group's posting policy.
  if not exists (
    select 1 from public.groups g
     where g.id = p_group_id
       and v_uid::text = any (coalesce(g.participants, '{}'::text[]))
  ) then
    raise exception 'Group unavailable' using errcode = '42501';
  end if;

  select g.announcements_only into v_only
    from public.groups g
   where g.id = p_group_id;

  return coalesce(v_only, false);
end $$;

revoke all on function public.gaga_group_announcements(uuid) from public, anon;
grant execute on function public.gaga_group_announcements(uuid) to authenticated;

-- ---------------------------------------------------------------------------
-- Write
-- ---------------------------------------------------------------------------
create or replace function public.gaga_group_set_announcements(
  p_group_id uuid,
  p_enabled boolean
)
returns boolean
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_uid uuid := auth.uid();
  v_enabled boolean := coalesce(p_enabled, false);
begin
  if v_uid is null or not gaga_private.session_active() then
    raise exception 'Sign in required' using errcode = '42501';
  end if;

  if not gaga_private.is_group_admin(p_group_id, v_uid) then
    raise exception 'Not authorized' using errcode = '42501';
  end if;

  update public.groups g
     set announcements_only = v_enabled,
         updated_at = timezone('utc', now())
   where g.id = p_group_id;

  -- Keep the mirror in step. If the group has no chat row yet (a group created
  -- outside `gaga_group_create`), the update simply matches nothing and the
  -- trigger falls back to "not announcements-only".
  update public.chats c
     set announcements_only = v_enabled,
         updated_at = timezone('utc', now())
   where c.id = p_group_id::text;

  begin
    insert into public.group_audit_logs (group_id, actor_id, action, details)
    values (
      p_group_id,
      v_uid,
      case when v_enabled then 'announcements_enabled' else 'announcements_disabled' end,
      jsonb_build_object('announcements_only', v_enabled)
    );
  exception when others then
    -- An audit failure must not roll back the setting the admin asked for.
    null;
  end;

  return v_enabled;
end $$;

revoke all on function public.gaga_group_set_announcements(uuid, boolean) from public, anon;
grant execute on function public.gaga_group_set_announcements(uuid, boolean) to authenticated;

comment on function public.gaga_group_set_announcements(uuid, boolean) is
  'Admin-only. Turns announcements-only mode on or off for a group, mirrors it '
  'onto the chat row, and records the change in group_audit_logs.';

-- ---------------------------------------------------------------------------
-- Enforcement
-- ---------------------------------------------------------------------------
create or replace function gaga_private.enforce_announcements_only()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_only boolean;
  v_admins text[];
begin
  select c.announcements_only, c.admins
    into v_only, v_admins
    from public.chats c
   where c.id = new.chat_id;

  -- Direct chats and ordinary groups are unaffected.
  if v_only is not true then
    return new;
  end if;

  if new.sender_id::text = any (coalesce(v_admins, '{}'::text[])) then
    return new;
  end if;

  raise exception 'Only group admins can post in this group'
    using errcode = '42501';
end $$;

revoke all on function gaga_private.enforce_announcements_only() from public, anon, authenticated;

drop trigger if exists trg_messages_announcements_only on public.messages;
create trigger trg_messages_announcements_only
  before insert on public.messages
  for each row execute function gaga_private.enforce_announcements_only();
