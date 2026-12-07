-- =============================================================================
-- Minimal Supabase-shaped stubs for local migration testing.
-- =============================================================================
-- The hosted project has a set of tables that predate migrations (see
-- supabase/schema-baseline.json). Replaying all 80+ migrations from an empty
-- database is therefore impossible without them, so this file creates only the
-- objects the migrations under test actually touch.
--
-- This is a TEST harness. It is never applied to a real project.
-- =============================================================================

create extension if not exists pgcrypto;

create schema if not exists auth;
create schema if not exists gaga_private;
create schema if not exists storage;

-- Supabase's three request roles. Migrations `revoke ... from anon` and
-- `grant ... to authenticated`, so the roles must exist or those statements
-- fail with "role does not exist".
do $$
begin
  if not exists (select 1 from pg_roles where rolname = 'anon') then
    create role anon nologin noinherit;
  end if;
  if not exists (select 1 from pg_roles where rolname = 'authenticated') then
    create role authenticated nologin noinherit;
  end if;
  if not exists (select 1 from pg_roles where rolname = 'service_role') then
    create role service_role nologin noinherit bypassrls;
  end if;
end $$;

-- ---------------------------------------------------------------------------
-- auth
-- ---------------------------------------------------------------------------
create table if not exists auth.users (
  id uuid primary key default gen_random_uuid(),
  email text,
  raw_user_meta_data jsonb default '{}'::jsonb,
  created_at timestamptz not null default now()
);

-- Supabase reads the caller from the JWT claim GUC. Tests set it with
-- `set local request.jwt.claim.sub = '<uuid>'`.
create or replace function auth.uid() returns uuid
language sql stable
as $$
  select nullif(current_setting('request.jwt.claim.sub', true), '')::uuid
$$;

create or replace function auth.role() returns text
language sql stable
as $$
  select coalesce(nullif(current_setting('request.jwt.claim.role', true), ''), 'authenticated')
$$;

create or replace function auth.jwt() returns jsonb
language sql stable
as $$
  select coalesce(nullif(current_setting('request.jwt.claims', true), '')::jsonb, '{}'::jsonb)
$$;

-- ---------------------------------------------------------------------------
-- public: the unversioned tables the migrations under test depend on
-- ---------------------------------------------------------------------------
create table if not exists public.users (
  id uuid primary key references auth.users(id) on delete cascade,
  display_name text
);

create table if not exists public.chats (
  id uuid primary key default gen_random_uuid(),
  type text not null default 'direct',
  participants text[] not null default '{}',
  name text,
  created_at timestamptz not null default now()
);

create table if not exists public.groups (
  id uuid primary key default gen_random_uuid(),
  name text not null default 'Group',
  participants text[] not null default '{}',
  admins text[] not null default '{}',
  created_at timestamptz not null default now()
);

create table if not exists public.call_history (
  id uuid primary key default gen_random_uuid(),
  chat_id uuid,
  caller_id uuid,
  callee_id uuid,
  participant_ids text[] not null default '{}',
  room_id text,
  type text default 'voice',
  status text not null default 'ringing',
  started_at timestamptz,
  ended_at timestamptz,
  last_heartbeat_at timestamptz,
  created_at timestamptz not null default now()
);

create table if not exists public.blocked_users (
  blocker_id uuid not null,
  blocked_id uuid not null,
  created_at timestamptz not null default now(),
  primary key (blocker_id, blocked_id)
);

-- Created for real by 20261127000100_group_foundation_upgrade.sql; stubbed here
-- so the group-events migration can be applied on its own.
create table if not exists public.group_audit_logs (
  id uuid primary key default gen_random_uuid(),
  group_id uuid not null,
  actor_id uuid not null,
  action text not null,
  target_user_id uuid,
  details jsonb,
  created_at timestamptz not null default now()
);

-- ---------------------------------------------------------------------------
-- gaga_private helpers
-- ---------------------------------------------------------------------------
-- The real implementation checks a live session row. Tests flip the flag to
-- exercise the SESSION_INACTIVE branch.
create table if not exists gaga_private.test_flags (
  id boolean primary key default true,
  session_active boolean not null default true,
  constraint test_flags_single_row check (id)
);
insert into gaga_private.test_flags (id) values (true) on conflict do nothing;

create or replace function gaga_private.session_active() returns boolean
language sql stable
as $$
  select coalesce((select session_active from gaga_private.test_flags where id), true)
$$;

create or replace function gaga_private.is_group_admin(p_group_id uuid, p_user uuid)
returns boolean
language sql stable
as $$
  select exists (
    select 1 from public.groups g
     where g.id = p_group_id
       and p_user::text = any (coalesce(g.admins, '{}'::text[]))
  )
$$;

-- ---------------------------------------------------------------------------
-- Grants: mirror what Supabase gives the request roles by default
-- ---------------------------------------------------------------------------
grant usage on schema public, auth, gaga_private, storage to anon, authenticated, service_role;
grant select, insert, update, delete on all tables in schema public to authenticated;
grant execute on function auth.uid() to anon, authenticated, service_role;
grant execute on function auth.role() to anon, authenticated, service_role;
grant execute on function auth.jwt() to anon, authenticated, service_role;
grant execute on function gaga_private.session_active() to anon, authenticated, service_role;
grant execute on function gaga_private.is_group_admin(uuid, uuid) to anon, authenticated, service_role;

-- ---------------------------------------------------------------------------
-- Assertion helper shared by every suite. Raises on failure so psql's
-- ON_ERROR_STOP turns a broken policy into a non-zero exit code.
-- ---------------------------------------------------------------------------
create or replace function public.test_assert(condition boolean, message text)
returns void language plpgsql as $$
begin
  if condition is not true then
    raise exception 'ASSERTION FAILED: %', message;
  end if;
end $$;
