-- Durable retry record for cross-provider account deletion.
--
-- delete-account-secure removes the authoritative Supabase account last. If the
-- mirrored Firebase identity (Auth / RTDB presence / Firestore typing) cannot
-- be removed in the same request, the user id is recorded here so a
-- service-role invocation can finish the cleanup later. The table is private:
-- no client role may read or write it.

create table if not exists gaga_private.deletion_tombstones (
  user_id uuid primary key,
  firebase_uid text not null,
  status text not null default 'pending' check (status in ('pending', 'complete')),
  attempts integer not null default 0,
  last_error text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

revoke all on gaga_private.deletion_tombstones from public, anon, authenticated;
grant all on gaga_private.deletion_tombstones to service_role;

-- Records (or refreshes) a pending tombstone. Idempotent: a retry increments
-- attempts and updates the error instead of inserting a duplicate row.
create or replace function gaga_private.deletion_tombstone_record(
  p_user_id uuid,
  p_firebase_uid text,
  p_error text
) returns void
language plpgsql
security definer
set search_path = ''
as $$
begin
  if p_user_id is null or coalesce(p_firebase_uid, '') = '' then
    raise exception 'user id and firebase uid are required';
  end if;
  insert into gaga_private.deletion_tombstones (user_id, firebase_uid, status, attempts, last_error)
  values (p_user_id, p_firebase_uid, 'pending', 1, p_error)
  on conflict (user_id) do update
    set firebase_uid = excluded.firebase_uid,
        status = 'pending',
        attempts = gaga_private.deletion_tombstones.attempts + 1,
        last_error = excluded.last_error,
        updated_at = now();
end;
$$;

-- Clears a tombstone once cleanup has fully succeeded.
create or replace function gaga_private.deletion_tombstone_clear(p_user_id uuid)
returns void
language sql
security definer
set search_path = ''
as $$ delete from gaga_private.deletion_tombstones where user_id = p_user_id $$;

-- Lists tombstones that still need cleanup, oldest first.
create or replace function gaga_private.deletion_tombstone_pending()
returns table (user_id uuid, firebase_uid text, attempts integer, last_error text)
language sql
stable
security definer
set search_path = ''
as $$
  select user_id, firebase_uid, attempts, last_error
  from gaga_private.deletion_tombstones
  where status = 'pending'
  order by created_at
  limit 100
$$;

revoke all on function
  gaga_private.deletion_tombstone_record(uuid, text, text),
  gaga_private.deletion_tombstone_clear(uuid),
  gaga_private.deletion_tombstone_pending()
from public, anon, authenticated;

grant execute on function
  gaga_private.deletion_tombstone_record(uuid, text, text),
  gaga_private.deletion_tombstone_clear(uuid),
  gaga_private.deletion_tombstone_pending()
to service_role;

-- Public wrappers invoked by the Edge Function over PostgREST with the service
-- role key. They remain unavailable to client roles.
create or replace function public.gaga_deletion_tombstone_record(
  p_user_id uuid,
  p_firebase_uid text,
  p_error text
) returns void
language sql
security invoker
set search_path = ''
as $$ select gaga_private.deletion_tombstone_record(p_user_id, p_firebase_uid, p_error) $$;

create or replace function public.gaga_deletion_tombstone_clear(p_user_id uuid)
returns void
language sql
security invoker
set search_path = ''
as $$ select gaga_private.deletion_tombstone_clear(p_user_id) $$;

create or replace function public.gaga_deletion_tombstone_pending()
returns table (user_id uuid, firebase_uid text, attempts integer, last_error text)
language sql
security invoker
set search_path = ''
as $$ select * from gaga_private.deletion_tombstone_pending() $$;

revoke all on function
  public.gaga_deletion_tombstone_record(uuid, text, text),
  public.gaga_deletion_tombstone_clear(uuid),
  public.gaga_deletion_tombstone_pending()
from public, anon, authenticated;

grant execute on function
  public.gaga_deletion_tombstone_record(uuid, text, text),
  public.gaga_deletion_tombstone_clear(uuid),
  public.gaga_deletion_tombstone_pending()
to service_role;
