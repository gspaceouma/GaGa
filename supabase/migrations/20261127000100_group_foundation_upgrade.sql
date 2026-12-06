-- GaGa Group Foundation Upgrade (phase 1)
-- Backward-compatible foundations for ownership transfer, custom role
-- definitions, invite links, join requests, and auditable group administration.
-- Existing groups, chats, and the owner/admin/member role values are preserved.

create table if not exists public.group_roles (
  id uuid primary key default gen_random_uuid(),
  group_id uuid not null references public.groups(id) on delete cascade,
  role_key text not null check (role_key ~ '^[a-z][a-z0-9_]{1,31}$'),
  display_name text not null check (length(btrim(display_name)) between 1 and 48),
  permissions jsonb not null default '{}'::jsonb
    check (jsonb_typeof(permissions) = 'object'),
  created_by uuid not null references auth.users(id),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (group_id, role_key),
  unique (id, group_id)
);

alter table public.group_members
  add column if not exists custom_role_key text;

create index if not exists group_roles_group_idx
  on public.group_roles(group_id, created_at);

create table if not exists public.group_invites (
  id uuid primary key default gen_random_uuid(),
  group_id uuid not null references public.groups(id) on delete cascade,
  token uuid not null unique default gen_random_uuid(),
  created_by uuid not null references auth.users(id),
  expires_at timestamptz,
  max_uses integer check (max_uses is null or max_uses between 1 and 500),
  use_count integer not null default 0 check (use_count >= 0),
  revoked_at timestamptz,
  created_at timestamptz not null default now()
);

create index if not exists group_invites_group_idx
  on public.group_invites(group_id, created_at desc);

create table if not exists public.group_join_requests (
  id uuid primary key default gen_random_uuid(),
  group_id uuid not null references public.groups(id) on delete cascade,
  user_id uuid not null references auth.users(id) on delete cascade,
  invite_id uuid references public.group_invites(id) on delete set null,
  status text not null default 'pending'
    check (status in ('pending','approved','rejected','cancelled')),
  requested_at timestamptz not null default now(),
  reviewed_by uuid references auth.users(id),
  reviewed_at timestamptz,
  unique (group_id, user_id)
);

create index if not exists group_join_requests_pending_idx
  on public.group_join_requests(group_id, requested_at)
  where status = 'pending';

create table if not exists public.group_audit_logs (
  id bigint generated always as identity primary key,
  group_id uuid not null references public.groups(id) on delete cascade,
  actor_id uuid references auth.users(id) on delete set null,
  action text not null check (length(action) between 1 and 64),
  target_user_id uuid references auth.users(id) on delete set null,
  details jsonb not null default '{}'::jsonb
    check (jsonb_typeof(details) = 'object'),
  created_at timestamptz not null default now()
);

create index if not exists group_audit_logs_group_created_idx
  on public.group_audit_logs(group_id, created_at desc);

alter table public.group_roles enable row level security;
alter table public.group_invites enable row level security;
alter table public.group_join_requests enable row level security;
alter table public.group_audit_logs enable row level security;

-- No direct table policies are intentionally added. Sensitive group-management
-- writes are performed through the narrowly scoped SECURITY DEFINER RPCs below.

create or replace function public.gaga_group_transfer_ownership(
  p_group_id uuid,
  p_new_owner_id uuid
) returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_actor uuid := auth.uid();
  v_old_owner uuid;
  v_admins text[];
begin
  if v_actor is null or not gaga_private.session_active() then
    raise exception 'Sign in required' using errcode = '42501';
  end if;
  if p_new_owner_id is null or p_new_owner_id = v_actor then
    raise exception 'Choose another group member' using errcode = '22023';
  end if;

  select g.created_by, coalesce(g.admins, '{}'::text[])
    into v_old_owner, v_admins
  from public.groups g
  where g.id = p_group_id
  for update;

  if v_old_owner is null then
    raise exception 'Group unavailable' using errcode = 'P0002';
  end if;
  if v_old_owner <> v_actor then
    raise exception 'Only the current owner can transfer ownership' using errcode = '42501';
  end if;
  if not exists (
    select 1 from public.group_members gm
    where gm.group_id = p_group_id and gm.user_id = p_new_owner_id
  ) then
    raise exception 'New owner must already be a group member' using errcode = '22023';
  end if;

  update public.group_members
    set role = 'admin'
    where group_id = p_group_id and user_id = v_old_owner;
  update public.group_members
    set role = 'owner', custom_role_key = null
    where group_id = p_group_id and user_id = p_new_owner_id;

  v_admins := array(
    select distinct x
    from unnest(v_admins || array[v_old_owner::text, p_new_owner_id::text]) x
    where x is not null
  );

  update public.groups
    set created_by = p_new_owner_id,
        admins = v_admins,
        updated_at = timezone('utc', now())
    where id = p_group_id;

  perform set_config('gaga.trusted_rpc', 'on', true);
  update public.chats
    set created_by = p_new_owner_id::text,
        admins = v_admins,
        updated_at = timezone('utc', now())
    where id = p_group_id::text and type = 'group';

  insert into public.group_audit_logs(group_id, actor_id, action, target_user_id, details)
    values (p_group_id, v_actor, 'ownership_transferred', p_new_owner_id,
      jsonb_build_object('previous_owner_id', v_old_owner));
end;
$$;

create or replace function public.gaga_group_create_invite(
  p_group_id uuid,
  p_expires_in_seconds integer default 604800,
  p_max_uses integer default null
) returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_actor uuid := auth.uid();
  v_token uuid;
begin
  if v_actor is null or not gaga_private.session_active() then
    raise exception 'Sign in required' using errcode = '42501';
  end if;
  if not exists (
    select 1 from public.groups g
    where g.id = p_group_id
      and (g.created_by = v_actor or v_actor::text = any(coalesce(g.admins, '{}'::text[])))
  ) then
    raise exception 'Not authorized to create invitations' using errcode = '42501';
  end if;
  if p_expires_in_seconds is not null and p_expires_in_seconds not between 300 and 2592000 then
    raise exception 'Invitation expiry must be between 5 minutes and 30 days' using errcode = '22023';
  end if;
  if p_max_uses is not null and p_max_uses not between 1 and 500 then
    raise exception 'Invitation use limit must be between 1 and 500' using errcode = '22023';
  end if;

  insert into public.group_invites(group_id, created_by, expires_at, max_uses)
    values (
      p_group_id, v_actor,
      case when p_expires_in_seconds is null then null
           else now() + make_interval(secs => p_expires_in_seconds) end,
      p_max_uses
    )
    returning token into v_token;

  insert into public.group_audit_logs(group_id, actor_id, action)
    values (p_group_id, v_actor, 'invite_created');

  return v_token;
end;
$$;

create or replace function public.gaga_group_revoke_invite(p_token uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_actor uuid := auth.uid();
  v_group_id uuid;
begin
  if v_actor is null or not gaga_private.session_active() then
    raise exception 'Sign in required' using errcode = '42501';
  end if;
  select i.group_id into v_group_id
  from public.group_invites i
  where i.token = p_token and i.revoked_at is null
  for update;

  if v_group_id is null then
    raise exception 'Invitation unavailable' using errcode = 'P0002';
  end if;
  if not exists (
    select 1 from public.groups g
    where g.id = v_group_id
      and (g.created_by = v_actor or v_actor::text = any(coalesce(g.admins, '{}'::text[])))
  ) then
    raise exception 'Not authorized to revoke this invitation' using errcode = '42501';
  end if;

  update public.group_invites set revoked_at = now()
  where token = p_token;
  insert into public.group_audit_logs(group_id, actor_id, action)
    values (v_group_id, v_actor, 'invite_revoked');
end;
$$;

create or replace function public.gaga_group_join_by_invite(p_token uuid)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_actor uuid := auth.uid();
  v_group_id uuid;
  v_use_count integer;
  v_max_uses integer;
  v_expires_at timestamptz;
  v_revoked_at timestamptz;
  v_group_name text;
begin
  if v_actor is null or not gaga_private.session_active() then
    raise exception 'Sign in required' using errcode = '42501';
  end if;

  select i.group_id, i.use_count, i.max_uses, i.expires_at, i.revoked_at, g.name
    into v_group_id, v_use_count, v_max_uses, v_expires_at, v_revoked_at, v_group_name
  from public.group_invites i
  join public.groups g on g.id = i.group_id
  where i.token = p_token
  for update of i;

  if v_group_id is null or v_revoked_at is not null
     or (v_expires_at is not null and v_expires_at <= now())
     or (v_max_uses is not null and v_use_count >= v_max_uses) then
    raise exception 'Invitation is invalid or expired' using errcode = '22023';
  end if;

  if exists (
    select 1 from public.group_members gm
    where gm.group_id = v_group_id and gm.user_id = v_actor
  ) then
    return v_group_id;
  end if;

  -- Serialize capacity checks for this group across different invite tokens.
  perform 1 from public.groups g where g.id = v_group_id for update;

  if (select count(*) from public.group_members gm where gm.group_id = v_group_id) >= 100 then
    raise exception 'Group has reached its member limit' using errcode = '22023';
  end if;

  insert into public.group_members(group_id, user_id, role)
    values (v_group_id, v_actor, 'member')
    on conflict (group_id, user_id) do nothing;

  update public.groups
    set participants = case
      when v_actor::text = any(coalesce(participants, '{}'::text[])) then participants
      else array_append(coalesce(participants, '{}'::text[]), v_actor::text)
    end,
    updated_at = timezone('utc', now())
    where id = v_group_id;

  perform set_config('gaga.trusted_rpc', 'on', true);
  update public.chats
    set participants = case
      when v_actor::text = any(coalesce(participants, '{}'::text[])) then participants
      else array_append(coalesce(participants, '{}'::text[]), v_actor::text)
    end,
    updated_at = timezone('utc', now())
    where id = v_group_id::text and type = 'group';

  update public.group_invites
    set use_count = use_count + 1
    where token = p_token;

  insert into public.group_audit_logs(group_id, actor_id, action)
    values (v_group_id, v_actor, 'member_joined_by_invite');

  return v_group_id;
end;
$$;

create or replace function public.gaga_group_request_to_join(p_group_id uuid)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_actor uuid := auth.uid();
  v_request_id uuid;
begin
  if v_actor is null or not gaga_private.session_active() then
    raise exception 'Sign in required' using errcode = '42501';
  end if;
  if not exists (select 1 from public.groups where id = p_group_id) then
    raise exception 'Group unavailable' using errcode = 'P0002';
  end if;
  if exists (select 1 from public.group_members where group_id = p_group_id and user_id = v_actor) then
    raise exception 'Already a group member' using errcode = '22023';
  end if;

  insert into public.group_join_requests(group_id, user_id)
    values (p_group_id, v_actor)
    on conflict (group_id, user_id) do update
      set status = 'pending', requested_at = now(), reviewed_by = null, reviewed_at = null
      where public.group_join_requests.status in ('rejected','cancelled')
    returning id into v_request_id;

  if v_request_id is null then
    select id into v_request_id from public.group_join_requests
    where group_id = p_group_id and user_id = v_actor and status = 'pending';
  end if;
  return v_request_id;
end;
$$;

create or replace function public.gaga_group_review_join_request(
  p_request_id uuid,
  p_approve boolean
) returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_actor uuid := auth.uid();
  v_group_id uuid;
  v_user_id uuid;
begin
  if v_actor is null or not gaga_private.session_active() then
    raise exception 'Sign in required' using errcode = '42501';
  end if;

  select r.group_id, r.user_id into v_group_id, v_user_id
  from public.group_join_requests r
  where r.id = p_request_id and r.status = 'pending'
  for update;

  if v_group_id is null then
    raise exception 'Pending request unavailable' using errcode = 'P0002';
  end if;
  if not exists (
    select 1 from public.groups g
    where g.id = v_group_id
      and (g.created_by = v_actor or v_actor::text = any(coalesce(g.admins, '{}'::text[])))
  ) then
    raise exception 'Not authorized to review requests' using errcode = '42501';
  end if;

  if p_approve then
    -- Serialize capacity checks for this group across different join requests.
    perform 1 from public.groups g where g.id = v_group_id for update;

    if (select count(*) from public.group_members gm where gm.group_id = v_group_id) >= 100 then
      raise exception 'Group has reached its member limit' using errcode = '22023';
    end if;
    insert into public.group_members(group_id, user_id, role)
      values (v_group_id, v_user_id, 'member')
      on conflict (group_id, user_id) do nothing;
    update public.groups
      set participants = case
        when v_user_id::text = any(coalesce(participants, '{}'::text[])) then participants
        else array_append(coalesce(participants, '{}'::text[]), v_user_id::text)
      end,
      updated_at = timezone('utc', now())
      where id = v_group_id;
    perform set_config('gaga.trusted_rpc', 'on', true);
    update public.chats
      set participants = case
        when v_user_id::text = any(coalesce(participants, '{}'::text[])) then participants
        else array_append(coalesce(participants, '{}'::text[]), v_user_id::text)
      end,
      updated_at = timezone('utc', now())
      where id = v_group_id::text and type = 'group';
  end if;

  update public.group_join_requests
    set status = case when p_approve then 'approved' else 'rejected' end,
        reviewed_by = v_actor, reviewed_at = now()
    where id = p_request_id;

  insert into public.group_audit_logs(group_id, actor_id, action, target_user_id)
    values (v_group_id, v_actor,
      case when p_approve then 'join_request_approved' else 'join_request_rejected' end,
      v_user_id);
end;
$$;

create or replace function public.gaga_group_create_custom_role(
  p_group_id uuid,
  p_role_key text,
  p_display_name text,
  p_permissions jsonb default '{}'::jsonb
) returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_actor uuid := auth.uid();
  v_role_id uuid;
begin
  if v_actor is null or not gaga_private.session_active() then
    raise exception 'Sign in required' using errcode = '42501';
  end if;
  if not exists (
    select 1 from public.groups g
    where g.id = p_group_id and g.created_by = v_actor
  ) then
    raise exception 'Only the group owner can define custom roles' using errcode = '42501';
  end if;
  if p_role_key is null or p_role_key !~ '^[a-z][a-z0-9_]{1,31}$'
     or p_role_key in ('owner','admin','member') then
    raise exception 'Invalid or reserved role key' using errcode = '22023';
  end if;
  if jsonb_typeof(coalesce(p_permissions, '{}'::jsonb)) <> 'object' then
    raise exception 'Permissions must be a JSON object' using errcode = '22023';
  end if;

  insert into public.group_roles(group_id, role_key, display_name, permissions, created_by)
    values (p_group_id, p_role_key, btrim(p_display_name), coalesce(p_permissions, '{}'::jsonb), v_actor)
    on conflict (group_id, role_key) do update
      set display_name = excluded.display_name,
          permissions = excluded.permissions,
          updated_at = now()
    returning id into v_role_id;

  insert into public.group_audit_logs(group_id, actor_id, action, details)
    values (p_group_id, v_actor, 'custom_role_saved',
      jsonb_build_object('role_key', p_role_key));
  return v_role_id;
end;
$$;

create or replace function public.gaga_group_assign_custom_role(
  p_group_id uuid,
  p_user_id uuid,
  p_role_key text
) returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_actor uuid := auth.uid();
begin
  if v_actor is null or not gaga_private.session_active() then
    raise exception 'Sign in required' using errcode = '42501';
  end if;
  if not exists (select 1 from public.groups g where g.id = p_group_id and g.created_by = v_actor) then
    raise exception 'Only the group owner can assign custom roles' using errcode = '42501';
  end if;
  if not exists (select 1 from public.group_members gm where gm.group_id = p_group_id and gm.user_id = p_user_id) then
    raise exception 'Target must be a group member' using errcode = '22023';
  end if;
  if not exists (select 1 from public.group_roles gr where gr.group_id = p_group_id and gr.role_key = p_role_key) then
    raise exception 'Custom role unavailable' using errcode = '22023';
  end if;

  update public.group_members set custom_role_key = p_role_key
  where group_id = p_group_id and user_id = p_user_id and role = 'member';

  if not found then
    raise exception 'Custom roles can only be assigned to regular members' using errcode = '22023';
  end if;

  insert into public.group_audit_logs(group_id, actor_id, action, target_user_id, details)
    values (p_group_id, v_actor, 'custom_role_assigned', p_user_id,
      jsonb_build_object('role_key', p_role_key));
end;
$$;

revoke all on function public.gaga_group_transfer_ownership(uuid,uuid) from public, anon;
revoke all on function public.gaga_group_create_invite(uuid,integer,integer) from public, anon;
revoke all on function public.gaga_group_revoke_invite(uuid) from public, anon;
revoke all on function public.gaga_group_join_by_invite(uuid) from public, anon;
revoke all on function public.gaga_group_request_to_join(uuid) from public, anon;
revoke all on function public.gaga_group_review_join_request(uuid,boolean) from public, anon;
revoke all on function public.gaga_group_create_custom_role(uuid,text,text,jsonb) from public, anon;
revoke all on function public.gaga_group_assign_custom_role(uuid,uuid,text) from public, anon;

grant execute on function public.gaga_group_transfer_ownership(uuid,uuid) to authenticated;
grant execute on function public.gaga_group_create_invite(uuid,integer,integer) to authenticated;
grant execute on function public.gaga_group_revoke_invite(uuid) to authenticated;
grant execute on function public.gaga_group_join_by_invite(uuid) to authenticated;
grant execute on function public.gaga_group_request_to_join(uuid) to authenticated;
grant execute on function public.gaga_group_review_join_request(uuid,boolean) to authenticated;
grant execute on function public.gaga_group_create_custom_role(uuid,text,text,jsonb) to authenticated;
grant execute on function public.gaga_group_assign_custom_role(uuid,uuid,text) to authenticated;

notify pgrst, 'reload schema';
