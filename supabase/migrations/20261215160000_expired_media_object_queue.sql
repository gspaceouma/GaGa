-- Durable queue for physical deletion of expired private chat media.
-- The message row is scrubbed immediately; object URLs remain only in this
-- private service-role queue until the retention worker confirms deletion.

create table if not exists gaga_private.expired_media_object_queue (
  id uuid primary key default gen_random_uuid(),
  message_id uuid not null,
  storage_url text not null,
  created_at timestamptz not null default now(),
  attempts integer not null default 0 check (attempts >= 0),
  last_error text,
  deleted_at timestamptz,
  unique(message_id, storage_url)
);

create index if not exists idx_expired_media_queue_pending
  on gaga_private.expired_media_object_queue(created_at)
  where deleted_at is null;

alter table gaga_private.expired_media_object_queue enable row level security;
revoke all on table gaga_private.expired_media_object_queue from public, anon, authenticated;
grant all on table gaga_private.expired_media_object_queue to service_role;

create or replace function public.gaga_cleanup_expired_messages()
returns integer
language plpgsql
security definer
set search_path=''
as $$
declare n integer;
begin
  -- Capture every supported private Storage URL before clearing message fields.
  insert into gaga_private.expired_media_object_queue(message_id, storage_url)
  select m.id, u.storage_url
  from public.messages m
  cross join lateral unnest(
    array_remove(
      array[m.media_url, m.metadata->>'thumbnail'] || coalesce(m.media_urls, '{}'::text[]),
      null
    )
  ) as u(storage_url)
  where coalesce(m.destroyed,false)=false
    and m.expires_at is not null
    and m.expires_at<=now()
    and u.storage_url ~ '/storage/v1/object/(public|sign|authenticated)/(chat-media|voice-messages)/'
  on conflict(message_id,storage_url) do nothing;

  update public.messages
  set destroyed=true,content='',media_url=null,media_urls='{}',
      poll_data=null,transfer_data=null,contact_card=null,updated_at=now()
  where coalesce(destroyed,false)=false
    and expires_at is not null
    and expires_at<=now();

  get diagnostics n=row_count;
  return n;
end;
$$;

revoke all on function public.gaga_cleanup_expired_messages() from public,anon,authenticated;
grant execute on function public.gaga_cleanup_expired_messages() to service_role;
