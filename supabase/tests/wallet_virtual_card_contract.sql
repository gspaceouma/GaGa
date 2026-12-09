-- ============================================================================
-- Contract assertions for `20261204000400_wallet_client_flags.sql`
-- ============================================================================
-- This suite is READ-ONLY. It reads pg_catalog and information_schema only, so
-- it needs no transaction and leaves nothing behind. It is listed in
-- READ_ONLY_SUITES in android-native/ci/test_supabase_sql_suites.py.
--
-- What it protects:
--   * `wallet_client_flags()` stays SECURITY DEFINER and keeps returning
--     exactly four booleans. Widening the return type is how a flag table's
--     internal columns would start leaking to every client.
--   * `virtual_cards_for_me()` keeps its fixed, display-only projection. If
--     somebody adds `issuer_card_id` or a PAN-shaped column to the projection,
--     this fails at review time instead of shipping.
--   * `virtual_card_interest` keeps RLS on, keeps exactly two policies (select
--     own, insert own as `waiting`), and never gains a client write/delete
--     policy.
-- ============================================================================

do $$
declare
  v_shape text;
  v_count integer;
  v_flags text;
begin
  -- -------------------------------------------------------------------------
  -- 1. wallet_client_flags(): SECURITY DEFINER, four booleans, nothing else
  -- -------------------------------------------------------------------------
  select count(*) into v_count
  from pg_proc p
  join pg_namespace n on n.oid = p.pronamespace
  where n.nspname = 'public'
    and p.proname = 'wallet_client_flags'
    and p.prosecdef;
  if v_count <> 1 then
    raise exception 'wallet_client_flags() is missing or is not SECURITY DEFINER';
  end if;

  select string_agg(a.attname || ':' || format_type(a.atttypid, a.atttypmod), ',' order by a.attnum)
    into v_shape
  from pg_proc p
  join pg_namespace n on n.oid = p.pronamespace
  join pg_type t on t.oid = p.prorettype
  join pg_attribute a on a.attrelid = t.typrelid and a.attnum > 0 and not a.attisdropped
  where n.nspname = 'public' and p.proname = 'wallet_client_flags';

  if v_shape is distinct from
     'virtual_card:boolean,virtual_card_funding:boolean,coin_top_up:boolean,real_money_p2p:boolean' then
    raise exception 'wallet_client_flags() return shape changed (got %); it must stay four booleans', v_shape;
  end if;

  if not has_function_privilege('authenticated', 'public.wallet_client_flags()', 'execute') then
    raise exception 'authenticated cannot execute wallet_client_flags()';
  end if;
  if has_function_privilege('anon', 'public.wallet_client_flags()', 'execute') then
    raise exception 'anon can execute wallet_client_flags(); it must be authenticated-only';
  end if;

  -- -------------------------------------------------------------------------
  -- 2. virtual_cards_for_me(): fixed display-only projection
  -- -------------------------------------------------------------------------
  select count(*) into v_count
  from pg_proc p
  join pg_namespace n on n.oid = p.pronamespace
  where n.nspname = 'public'
    and p.proname = 'virtual_cards_for_me'
    and p.prosecdef;
  if v_count <> 1 then
    raise exception 'virtual_cards_for_me() is missing or is not SECURITY DEFINER';
  end if;

  select string_agg(a.attname, ',' order by a.attnum)
    into v_shape
  from pg_proc p
  join pg_namespace n on n.oid = p.pronamespace
  join pg_type t on t.oid = p.prorettype
  join pg_attribute a on a.attrelid = t.typrelid and a.attnum > 0 and not a.attisdropped
  where n.nspname = 'public' and p.proname = 'virtual_cards_for_me';

  if v_shape is distinct from 'id,brand,last4,exp_month,exp_year,status,currency,daily_limit,created_at' then
    raise exception 'virtual_cards_for_me() projection changed (got %); it must stay display-only', v_shape;
  end if;

  if exists (
    select 1
    from pg_proc p
    join pg_namespace n on n.oid = p.pronamespace
    join pg_type t on t.oid = p.prorettype
    join pg_attribute a on a.attrelid = t.typrelid and a.attnum > 0 and not a.attisdropped
    where n.nspname = 'public'
      and p.proname = 'virtual_cards_for_me'
      and a.attname in ('pan', 'cvv', 'cvc', 'card_number', 'issuer_card_id', 'issuer', 'user_id')
  ) then
    raise exception 'virtual_cards_for_me() exposes a sensitive column';
  end if;

  if not has_function_privilege('authenticated', 'public.virtual_cards_for_me()', 'execute') then
    raise exception 'authenticated cannot execute virtual_cards_for_me()';
  end if;

  -- -------------------------------------------------------------------------
  -- 3. virtual_card_interest: RLS on, two policies, no client writes
  -- -------------------------------------------------------------------------
  select count(*) into v_count
  from pg_class c
  join pg_namespace n on n.oid = c.relnamespace
  where n.nspname = 'public' and c.relname = 'virtual_card_interest' and c.relrowsecurity;
  if v_count <> 1 then
    raise exception 'virtual_card_interest is missing or has row level security disabled';
  end if;

  -- Exactly one row per user: the primary key is the user id itself.
  select count(*) into v_count
  from pg_index i
  join pg_class c on c.oid = i.indrelid
  join pg_namespace n on n.oid = c.relnamespace
  where n.nspname = 'public'
    and c.relname = 'virtual_card_interest'
    and i.indisprimary;
  if v_count <> 1 then
    raise exception 'virtual_card_interest must have exactly one primary key';
  end if;

  select string_agg(a.attname, ',' order by a.attnum)
    into v_shape
  from pg_index i
  join pg_class c on c.oid = i.indrelid
  join pg_namespace n on n.oid = c.relnamespace
  join pg_attribute a on a.attrelid = c.oid and a.attnum = any (i.indkey)
  where n.nspname = 'public' and c.relname = 'virtual_card_interest' and i.indisprimary;
  if v_shape is distinct from 'user_id' then
    raise exception 'virtual_card_interest primary key must be (user_id) only, got (%)', v_shape;
  end if;

  -- Two policies: one read-own, one insert-own. Nothing else.
  select count(*) into v_count
  from pg_policies
  where schemaname = 'public' and tablename = 'virtual_card_interest';
  if v_count <> 2 then
    raise exception 'virtual_card_interest must have exactly 2 policies, found %', v_count;
  end if;

  select string_agg(distinct cmd, ',' order by cmd) into v_flags
  from pg_policies
  where schemaname = 'public' and tablename = 'virtual_card_interest';
  if v_flags is distinct from 'INSERT,SELECT' then
    raise exception 'virtual_card_interest policy commands changed (got %); clients may only select and insert', v_flags;
  end if;

  if exists (
    select 1 from pg_policies
    where schemaname = 'public'
      and tablename = 'virtual_card_interest'
      and cmd = 'INSERT'
      and coalesce(with_check, '') not like '%waiting%'
  ) then
    raise exception 'virtual_card_interest insert policy must pin status to waiting';
  end if;

  -- The status column is constrained, so a client cannot invent a status that
  -- the support workflow does not understand.
  if not exists (
    select 1
    from pg_constraint con
    join pg_class c on c.oid = con.conrelid
    join pg_namespace n on n.oid = c.relnamespace
    where n.nspname = 'public'
      and c.relname = 'virtual_card_interest'
      and con.contype = 'c'
      and pg_get_constraintdef(con.oid) like '%invited%'
  ) then
    raise exception 'virtual_card_interest is missing its status check constraint';
  end if;

  -- -------------------------------------------------------------------------
  -- 4. The flag table itself stays unreadable by clients
  -- -------------------------------------------------------------------------
  if has_table_privilege('authenticated', 'public.wallet_feature_flags', 'select') then
    raise exception 'authenticated can read wallet_feature_flags directly; wallet_client_flags() must be the only path';
  end if;
end
$$;
