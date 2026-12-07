-- Read-only post-migration guard for chat media privacy. Safe on production.
--
-- Why this exists
-- ---------------
-- `20260925000100_backend_completion.sql` created a blanket permissive policy
--
--     gaga_media_public_read ... for select to public
--     using (bucket_id = any(array['chat-media','media','voice-messages',...]))
--
-- and `20261007103107_enforce_private_chat_media_membership.sql` added a
-- membership policy, `gaga_objects_chat_read`, that looked like it locked
-- things down. PostgreSQL OR's permissive policies, so the blanket policy won:
-- every object in `chat-media` and `voice-messages` was readable by `anon` and
-- by any signed-in user regardless of chat membership. The membership check was
-- dead code, and the buckets were also `public = true`, so the signed-URL
-- exchange in MediaUrlResolver could be skipped entirely by anyone holding a
-- URL.
--
-- `20261018000000_media_upload_limits_and_privacy.sql` fixed it. Nothing
-- asserted that the fix stayed fixed, because no SQL suite mentioned
-- `chat-media` at all. This file is that assertion.
--
-- It only reads the catalogue, so it needs no transaction and no fixtures.

do $gaga$
declare
  b record;
  blanket text;
  membership text;
  membership_roles name[];
  session_guard text;
  missing text;
begin
  -- 1. Both chat buckets must exist and must be private.
  select string_agg(want, ', ') into missing
    from unnest(array['chat-media', 'voice-messages']) as want
   where not exists (select 1 from storage.buckets sb where sb.id = want);
  if missing is not null then
    raise exception 'chat media buckets missing: %', missing;
  end if;

  for b in
    select id, public, file_size_limit
      from storage.buckets
     where id in ('chat-media', 'voice-messages')
  loop
    if b.public then
      raise exception
        'bucket % is public; chat media must be served through signed URLs only', b.id;
    end if;
    if b.file_size_limit is null then
      raise exception 'bucket % has no file_size_limit; uploads are uncapped', b.id;
    end if;
  end loop;

  -- 2. The blanket public-read policy must not cover the chat buckets.
  select qual into blanket
    from pg_policies
   where schemaname = 'storage'
     and tablename = 'objects'
     and policyname = 'gaga_media_public_read';

  if blanket is null then
    raise exception 'gaga_media_public_read policy is missing';
  end if;
  if blanket ilike '%chat-media%' or blanket ilike '%voice-messages%' then
    raise exception
      'gaga_media_public_read still covers chat media (%), which ORs over the membership check and makes it dead code',
      blanket;
  end if;

  -- 3. The membership policy must exist, target authenticated only, and
  --    actually consult the membership function.
  select qual, roles into membership, membership_roles
    from pg_policies
   where schemaname = 'storage'
     and tablename = 'objects'
     and policyname = 'gaga_objects_chat_read';

  if membership is null then
    raise exception 'gaga_objects_chat_read membership policy is missing';
  end if;
  if membership not ilike '%can_read_chat_media%' then
    raise exception
      'gaga_objects_chat_read does not consult gaga_private.can_read_chat_media (%)',
      membership;
  end if;
  if membership ilike '%chat-media%' and not membership ilike '%voice-messages%' then
    raise exception 'gaga_objects_chat_read covers chat-media but not voice-messages';
  end if;
  if membership_roles is not null and 'public' = any(membership_roles::text[]) then
    raise exception 'gaga_objects_chat_read must not be granted to public';
  end if;

  -- 4. The session policy must be RESTRICTIVE, otherwise an active session
  --    alone grants every object and the bucket rules above are irrelevant.
  select permissive into session_guard
    from pg_policies
   where schemaname = 'storage'
     and tablename = 'objects'
     and policyname = 'gaga_storage_active_session';

  if session_guard is null then
    raise exception 'gaga_storage_active_session policy is missing';
  end if;
  if upper(session_guard) <> 'RESTRICTIVE' then
    raise exception
      'gaga_storage_active_session is %; it must be RESTRICTIVE or an active session bypasses every other storage policy',
      session_guard;
  end if;

  -- 5. Anonymous callers must not be able to read the private buckets.
  if exists (
    select 1
      from pg_policies
     where schemaname = 'storage'
       and tablename = 'objects'
       and cmd in ('SELECT', 'ALL')
       and permissive = 'PERMISSIVE'
       and 'anon' = any(roles::text[])
       and (qual ilike '%chat-media%' or qual ilike '%voice-messages%')
  ) then
    raise exception 'a permissive anon-readable storage policy still covers chat media';
  end if;

  -- 6. The view-once bucket must be private too.
  if exists (select 1 from storage.buckets where id = 'gaga-view-once' and public) then
    raise exception 'gaga-view-once bucket must be private';
  end if;
end
$gaga$;

select 'private buckets, scoped public-read, membership policy, restrictive session guard, no anon read: passed' as result;
