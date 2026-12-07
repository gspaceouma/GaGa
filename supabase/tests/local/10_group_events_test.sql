-- =============================================================================
-- Behavioural tests for 20261215120000_group_events.sql
-- =============================================================================
-- Run after 00_stubs.sql and the migration. Every assertion raises on failure,
-- so psql's ON_ERROR_STOP turns a broken policy into a non-zero exit code.
-- =============================================================================

-- ---------------------------------------------------------------------------
-- Fixtures
-- ---------------------------------------------------------------------------
-- alice: group admin.  bob: member.  carol: outsider.
insert into auth.users (id) values
  ('11111111-1111-1111-1111-111111111111'),
  ('22222222-2222-2222-2222-222222222222'),
  ('33333333-3333-3333-3333-333333333333')
on conflict do nothing;

insert into public.users (id, display_name) values
  ('11111111-1111-1111-1111-111111111111', 'Alice'),
  ('22222222-2222-2222-2222-222222222222', 'Bob'),
  ('33333333-3333-3333-3333-333333333333', 'Carol')
on conflict do nothing;

insert into public.groups (id, name, participants, admins) values (
  'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa',
  'Study circle',
  array['11111111-1111-1111-1111-111111111111', '22222222-2222-2222-2222-222222222222'],
  array['11111111-1111-1111-1111-111111111111']
) on conflict do nothing;

-- ---------------------------------------------------------------------------
-- 1. A member can create an event; the row is returned and audited.
-- ---------------------------------------------------------------------------
select set_config('request.jwt.claim.sub', '22222222-2222-2222-2222-222222222222', false);
set role authenticated;

create temp table created_event as
  select * from public.gaga_group_event_create(
    'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa',
    '  Sprint review  ',
    now() + interval '2 days',
    now() + interval '2 days 1 hour',
    '  Bring notes  ',
    '  Room 4  '
  );

reset role;

select public.test_assert(
  (select count(*) from created_event) = 1,
  'member create returns exactly one row'
);
select public.test_assert(
  (select title from created_event) = 'Sprint review',
  'title is trimmed'
);
select public.test_assert(
  (select description from created_event) = 'Bring notes',
  'description is trimmed'
);
select public.test_assert(
  (select location from created_event) = 'Room 4',
  'location is trimmed'
);
select public.test_assert(
  (select created_by from created_event) = '22222222-2222-2222-2222-222222222222'::uuid,
  'creator is the caller, not a client-supplied id'
);
select public.test_assert(
  (select count(*) from public.group_audit_logs where action = 'event_created') = 1,
  'create writes an audit row'
);

-- ---------------------------------------------------------------------------
-- 2. A non-member cannot read the calendar.
-- ---------------------------------------------------------------------------
select set_config('request.jwt.claim.sub', '33333333-3333-3333-3333-333333333333', false);
set role authenticated;

do $$
begin
  begin
    perform * from public.gaga_group_events('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa');
    raise exception 'ASSERTION FAILED: outsider read the calendar';
  exception
    when insufficient_privilege then null;  -- expected (42501)
  end;
end $$;

reset role;

-- ---------------------------------------------------------------------------
-- 3. A member can read it back.
-- ---------------------------------------------------------------------------
select set_config('request.jwt.claim.sub', '11111111-1111-1111-1111-111111111111', false);
set role authenticated;

create temp table listed_events as
  select * from public.gaga_group_events('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa');

reset role;

select public.test_assert(
  (select count(*) from listed_events) = 1,
  'member sees the event'
);

-- ---------------------------------------------------------------------------
-- 4. Validation: empty title, over-long title, end before start.
-- ---------------------------------------------------------------------------
select set_config('request.jwt.claim.sub', '11111111-1111-1111-1111-111111111111', false);
set role authenticated;

do $$
begin
  begin
    perform public.gaga_group_event_create(
      'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', '   ', now() + interval '1 day');
    raise exception 'ASSERTION FAILED: blank title accepted';
  exception when invalid_parameter_value then null;
  end;

  begin
    perform public.gaga_group_event_create(
      'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', repeat('x', 121), now() + interval '1 day');
    raise exception 'ASSERTION FAILED: 121-char title accepted';
  exception when invalid_parameter_value then null;
  end;

  begin
    perform public.gaga_group_event_create(
      'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 'Backwards',
      now() + interval '2 days', now() + interval '1 day');
    raise exception 'ASSERTION FAILED: end-before-start accepted';
  exception when invalid_parameter_value then null;
  end;

  begin
    perform public.gaga_group_event_create(
      'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 'No start', null);
    raise exception 'ASSERTION FAILED: null start accepted';
  exception when invalid_parameter_value then null;
  end;
end $$;

reset role;

-- ---------------------------------------------------------------------------
-- 5. RSVP merges into the jsonb map and rejects unknown statuses.
-- ---------------------------------------------------------------------------
select set_config('request.jwt.claim.sub', '22222222-2222-2222-2222-222222222222', false);
set role authenticated;

create temp table rsvp_result as
  select public.gaga_group_event_rsvp((select id from created_event), 'GOING') as rsvps;

do $$
begin
  begin
    perform public.gaga_group_event_rsvp((select id from created_event), 'perhaps');
    raise exception 'ASSERTION FAILED: unknown RSVP status accepted';
  exception when invalid_parameter_value then null;
  end;
end $$;

reset role;

select public.test_assert(
  (select rsvps ->> '22222222-2222-2222-2222-222222222222' from rsvp_result) = 'going',
  'rsvp stores the lowercased status under the caller id'
);

-- A second member answering must not erase the first answer.
select set_config('request.jwt.claim.sub', '11111111-1111-1111-1111-111111111111', false);
set role authenticated;
select public.gaga_group_event_rsvp((select id from created_event), 'maybe');
reset role;

select public.test_assert(
  (select rsvps from public.group_events where id = (select id from created_event))
    @> '{"22222222-2222-2222-2222-222222222222": "going", "11111111-1111-1111-1111-111111111111": "maybe"}'::jsonb,
  'rsvps accumulate instead of overwriting'
);

-- ---------------------------------------------------------------------------
-- 6. Delete: creator yes, plain member no, admin yes.
-- ---------------------------------------------------------------------------
select set_config('request.jwt.claim.sub', '22222222-2222-2222-2222-222222222222', false);
set role authenticated;
create temp table delete_by_creator as
  select public.gaga_group_event_delete((select id from created_event)) as ok;
reset role;

select public.test_assert((select ok from delete_by_creator), 'creator may delete');

-- Re-create so the remaining cases have a target.
select set_config('request.jwt.claim.sub', '11111111-1111-1111-1111-111111111111', false);
set role authenticated;
create temp table second_event as
  select * from public.gaga_group_event_create(
    'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 'Retro', now() + interval '3 days');
reset role;

-- Bob is a member but neither creator nor admin. The RPC refuses with
-- insufficient_privilege (42501) rather than returning false, so the caller
-- learns *why* nothing happened.
select set_config('request.jwt.claim.sub', '22222222-2222-2222-2222-222222222222', false);
set role authenticated;
create temp table delete_by_member (ok boolean, denied boolean);
do $$
begin
  begin
    perform public.gaga_group_event_delete((select id from second_event));
    insert into delete_by_member values (true, false);
  exception when insufficient_privilege then
    insert into delete_by_member values (false, true);
  end;
end $$;
reset role;

select public.test_assert((select denied from delete_by_member), 'plain member delete raises insufficient_privilege');
select public.test_assert(not (select ok from delete_by_member), 'plain member may not delete');
select public.test_assert(
  exists (select 1 from public.group_events where id = (select id from second_event)),
  'refused delete leaves the row in place'
);

select set_config('request.jwt.claim.sub', '11111111-1111-1111-1111-111111111111', false);
set role authenticated;
create temp table delete_by_admin as
  select public.gaga_group_event_delete((select id from second_event)) as ok;
reset role;

select public.test_assert((select ok from delete_by_admin), 'group admin may delete');

-- Deleting something that is already gone is a no-op, not an error.
select set_config('request.jwt.claim.sub', '11111111-1111-1111-1111-111111111111', false);
set role authenticated;
create temp table delete_missing as
  select public.gaga_group_event_delete(gen_random_uuid()) as ok;
reset role;

select public.test_assert(not (select ok from delete_missing), 'missing event returns false');

-- ---------------------------------------------------------------------------
-- 7. Inactive session is rejected even for a valid member.
-- ---------------------------------------------------------------------------
update gaga_private.test_flags set session_active = false;

select set_config('request.jwt.claim.sub', '11111111-1111-1111-1111-111111111111', false);
set role authenticated;

do $$
begin
  begin
    perform * from public.gaga_group_events('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa');
    raise exception 'ASSERTION FAILED: inactive session could read the calendar';
  exception when insufficient_privilege then null;
  end;
end $$;

reset role;
update gaga_private.test_flags set session_active = true;

-- ---------------------------------------------------------------------------
-- 8. anon cannot execute any of the RPCs.
-- ---------------------------------------------------------------------------
select public.test_assert(
  not has_function_privilege('anon', 'public.gaga_group_events(uuid)', 'execute'),
  'anon must not execute gaga_group_events'
);
select public.test_assert(
  not has_function_privilege('anon', 'public.gaga_group_event_create(uuid,text,timestamptz,timestamptz,text,text)', 'execute'),
  'anon must not execute gaga_group_event_create'
);
select public.test_assert(
  not has_function_privilege('anon', 'public.gaga_group_event_rsvp(uuid,text)', 'execute'),
  'anon must not execute gaga_group_event_rsvp'
);
select public.test_assert(
  not has_function_privilege('anon', 'public.gaga_group_event_delete(uuid)', 'execute'),
  'anon must not execute gaga_group_event_delete'
);
select public.test_assert(
  has_function_privilege('authenticated', 'public.gaga_group_events(uuid)', 'execute'),
  'authenticated may execute gaga_group_events'
);

-- ---------------------------------------------------------------------------
-- 9. RLS is on and there is no table policy, so PostgREST cannot bypass the RPC.
-- ---------------------------------------------------------------------------
select public.test_assert(
  (select relrowsecurity from pg_class where oid = 'public.group_events'::regclass),
  'RLS is enabled on group_events'
);
select public.test_assert(
  (select count(*) from pg_policies where schemaname = 'public' and tablename = 'group_events') = 0,
  'group_events has no table policies'
);

select 'group_events: all assertions passed' as result;
