-- Minimal harness reproducing the objects the consolidation migration touches.
-- Not a full schema clone: only what is needed to execute and assert the
-- migration's behaviour.

-- Roles are cluster-wide, so creating them must be idempotent: the harness is
-- routinely re-run against the same scratch cluster.
do $$
begin
  if not exists (select 1 from pg_roles where rolname = 'anon') then
    create role anon nologin;
  end if;
  if not exists (select 1 from pg_roles where rolname = 'authenticated') then
    create role authenticated nologin;
  end if;
  if not exists (select 1 from pg_roles where rolname = 'service_role') then
    create role service_role nologin;
  end if;
end
$$;

create schema if not exists auth;
create schema if not exists gaga_private;

create table auth.users (id uuid primary key);

create or replace function auth.uid() returns uuid
language sql stable as $$
  select nullif(current_setting('request.jwt.claim.sub', true), '')::uuid
$$;

create or replace function gaga_private.session_active() returns boolean
language sql stable as $$ select true $$;

-- Contact lookup stub: echoes which slot each identifier arrived in, so the
-- match_contacts / discover_contacts argument order can be asserted.
create or replace function gaga_private.contact_profiles(
  p_emails text[], p_phones text[], p_hashed boolean
) returns jsonb
language sql stable as $$
  select jsonb_build_array(jsonb_build_object(
    'id', gen_random_uuid(),
    'name', 'probe',
    'display_name', 'probe',
    'username', 'probe',
    'avatar', null,
    'bio', null,
    'is_verified', false,
    'is_premium', false,
    'phone',  coalesce(p_phones[1], ''),
    'email',  coalesce(p_emails[1], ''),
    'phone_hash', coalesce(p_phones[1], ''),
    'email_hash', coalesce(p_emails[1], '')
  ))
$$;

create table public.chats (
  id text primary key,
  participants text[] not null default '{}',
  updated_at timestamptz not null default now()
);

create table public.messages (
  id text primary key,
  chat_id text not null,
  sender_id uuid not null,
  created_at timestamptz not null default now(),
  destroyed boolean not null default false,
  destroyed_at timestamptz,
  status text not null default 'SENT'
);

-- Real DDL, copied from 20261007110357_per_user_chat_settings.sql
create table public.chat_user_settings (
  chat_id text not null references public.chats(id) on delete cascade,
  user_id uuid not null references auth.users(id) on delete cascade,
  pinned boolean not null default false,
  muted boolean not null default false,
  archived boolean not null default false,
  updated_at timestamptz not null default timezone('utc', now()),
  primary key (chat_id, user_id)
);

-- Real DDL, copied from 20261009090000_settings_center.sql
create table public.per_chat_preferences (
  chat_id text not null references public.chats(id) on delete cascade,
  user_id uuid not null references auth.users(id) on delete cascade,
  prefs jsonb not null default '{}'::jsonb,
  updated_at timestamptz not null default timezone('utc', now()),
  primary key (chat_id, user_id)
);

create table public.chat_preferences (
  owner_id uuid primary key references auth.users(id) on delete cascade,
  defaults jsonb not null default '{}'::jsonb,
  updated_at timestamptz not null default timezone('utc', now())
);

create table public.chat_reads (
  chat_id text not null references public.chats(id) on delete cascade,
  user_id uuid not null references auth.users(id) on delete cascade,
  last_read_message_id text,
  last_read_at timestamptz not null default timezone('utc', now()),
  primary key (chat_id, user_id)
);

create table public.chat_pinned_messages (
  chat_id text not null,
  message_id text not null,
  pinned_by uuid,
  pinned_at timestamptz not null default now(),
  primary key (chat_id, message_id)
);

create table public.call_history (id uuid primary key, chat_id text);
