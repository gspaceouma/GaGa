-- Functional + security test for
-- 20261206000100_consolidate_duplicate_state.sql
--
-- Runs against ./harness.sql, which reconstructs only the objects the migration
-- touches. Fixtures are written BEFORE the migration is applied (that is the
-- whole point: the migration must lift legacy rows), so this file is driven by
-- ./run.sh rather than by supabase/tests/run.sh. Any failed assertion raises and
-- aborts because run.sh sets ON_ERROR_STOP=1.

\set ON_ERROR_STOP on

-- ============================ FIXTURES ============================
insert into auth.users(id) values
  ('11111111-1111-1111-1111-111111111111'),
  ('22222222-2222-2222-2222-222222222222');

insert into public.chats(id, participants) values
  ('chat-a', array['11111111-1111-1111-1111-111111111111','22222222-2222-2222-2222-222222222222']);

-- Legacy row written before the migration, with an extra key the canonical
-- table does not model. It must be lifted AND preserved in *_legacy.
insert into public.per_chat_preferences(chat_id, user_id, prefs) values
  ('chat-a','11111111-1111-1111-1111-111111111111',
   '{"pinned":true,"muted":true,"archived":false,"customTheme":"midnight"}'::jsonb);

-- ============================ MIGRATION ============================
\i :migration

-- ============================ ASSERTIONS ============================
\echo '--- T1: legacy table preserved with its extra key'
select prefs->>'customTheme' as preserved_custom_theme
  from public.per_chat_preferences_legacy;

\echo '--- T2: backfill lifted pinned/muted into canonical table'
select pinned, muted, archived from public.chat_user_settings
 where chat_id='chat-a' and user_id='11111111-1111-1111-1111-111111111111';

\echo '--- T3: legacy name is now a VIEW'
select table_name, table_type from information_schema.tables
 where table_schema='public' and table_name in ('per_chat_preferences','per_chat_preferences_legacy')
 order by table_name;

\echo '--- T4: read scoping — user 1 sees own row, user 2 sees none'
set request.jwt.claim.sub = '11111111-1111-1111-1111-111111111111';
select count(*) as visible_to_user1 from public.per_chat_preferences;
set request.jwt.claim.sub = '22222222-2222-2222-2222-222222222222';
select count(*) as visible_to_user2 from public.per_chat_preferences;

\echo '--- T5: legacy INSERT through the view lands in canonical table'
set request.jwt.claim.sub = '22222222-2222-2222-2222-222222222222';
insert into public.per_chat_preferences(chat_id, user_id, prefs)
values ('chat-a','22222222-2222-2222-2222-222222222222','{"pinned":true}'::jsonb);
select pinned, muted from public.chat_user_settings
 where chat_id='chat-a' and user_id='22222222-2222-2222-2222-222222222222';

\echo '--- T6: legacy UPDATE through the view mutates canonical table'
update public.per_chat_preferences set prefs = '{"muted":true}'::jsonb
 where chat_id='chat-a' and user_id='22222222-2222-2222-2222-222222222222';
select pinned, muted from public.chat_user_settings
 where chat_id='chat-a' and user_id='22222222-2222-2222-2222-222222222222';

\echo '--- T7: writing another user row is rejected'
do $$
begin
  begin
    insert into public.per_chat_preferences(chat_id, user_id, prefs)
    values ('chat-a','11111111-1111-1111-1111-111111111111','{}'::jsonb);
    raise exception 'FAIL: cross-user write was allowed';
  exception when insufficient_privilege then
    raise notice 'PASS: cross-user write rejected';
  end;
end $$;

\echo '--- T8: chat_reads cursor derives per-message read_at'
insert into public.messages(id, chat_id, sender_id, created_at) values
  ('m1','chat-a','22222222-2222-2222-2222-222222222222', now() - interval '10 min'),
  ('m2','chat-a','22222222-2222-2222-2222-222222222222', now() - interval '5 min');
insert into public.chat_reads(chat_id, user_id, last_read_at)
values ('chat-a','11111111-1111-1111-1111-111111111111', now());
select id, (read_at is not null) as read_receipt_set from public.messages order by id;

\echo '--- T9: global disappearingDefault stamps expires_at (7 days)'
insert into public.chat_preferences(owner_id, defaults)
values ('11111111-1111-1111-1111-111111111111','{"disappearingDefault":"7 days"}'::jsonb);
insert into public.messages(id, chat_id, sender_id, created_at) values
  ('m3','chat-a','11111111-1111-1111-1111-111111111111', now());
select id,
       round(extract(epoch from (expires_at - created_at))/86400) as ttl_days
  from public.messages where id='m3';

\echo '--- T10: explicit expires_at is never overwritten'
insert into public.messages(id, chat_id, sender_id, created_at, expires_at) values
  ('m4','chat-a','11111111-1111-1111-1111-111111111111', now(), now() + interval '1 hour');
select id,
       round(extract(epoch from (expires_at - created_at))/3600) as ttl_hours
  from public.messages where id='m4';

\echo '--- T11: cleanup soft-deletes only expired rows'
update public.messages set expires_at = now() - interval '1 minute' where id='m3';
select public.gaga_cleanup_expired_messages() as soft_deleted;
select id, destroyed from public.messages order by id;

\echo '--- T12: contact argument order — match_contacts(emails, phones)'
select email, phone from public.match_contacts(
  p_emails => array['a@example.com'],
  p_phones => array['+15550001']
);

\echo '--- T13: contact argument order — discover_contacts(phones, emails)'
select email_hash, phone_hash from public.discover_contacts(
  p_phone_hashes => array['HASH_PHONE'],
  p_email_hashes => array['HASH_EMAIL']
);

\echo '--- T14: no table was dropped'
select count(*) as remaining_tables from information_schema.tables
 where table_schema='public'
   and table_name in ('chat_user_settings','per_chat_preferences_legacy','chat_preferences',
                      'chat_reads','messages','chat_pinned_messages','call_history');
