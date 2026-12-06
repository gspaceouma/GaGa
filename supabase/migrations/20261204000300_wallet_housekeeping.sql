-- ============================================================================
-- Wallet housekeeping (WLT-04)
-- ============================================================================
--
-- Pending top-up intents never expire today. A user who opens the top-up sheet
-- and abandons it leaves a `pending` row forever, which:
--   * makes "pending top-ups" counts meaningless in support tooling;
--   * blocks the idempotency key forever, because a retry now raises
--     `topup_intent_not_pending` instead of creating a fresh intent;
--   * keeps an intent that a late provider webhook could still settle.
--
-- This migration adds a service-role-only housekeeping function that expires
-- stale pending intents, plus the indexes the activity feed and support queries
-- need. It is safe to run repeatedly.
-- ============================================================================

-- ---------------------------------------------------------------------------
-- 1. Expire abandoned pending intents
-- ---------------------------------------------------------------------------
create or replace function public.expire_stale_topup_intents(
  p_older_than interval default interval '24 hours',
  p_limit integer default 500
)
returns integer
language plpgsql
security definer
set search_path = public, pg_catalog, pg_temp
as $$
declare
  v_expired integer;
begin
  -- Service-role only: this mutates payment state, so no client role may call it.
  if coalesce(current_setting('request.jwt.claim.role', true), '') in ('anon', 'authenticated') then
    raise exception 'service_role_required' using errcode = '42501';
  end if;

  if p_older_than is null or p_older_than < interval '1 hour' then
    raise exception 'refusing to expire intents younger than one hour';
  end if;

  with stale as (
    select id
      from public.wallet_topup_intents
     where status = 'pending'
       and created_at < timezone('utc', now()) - p_older_than
     order by created_at
     limit greatest(coalesce(p_limit, 500), 1)
     for update skip locked
  )
  update public.wallet_topup_intents i
     set status = 'failed'
    from stale
   where i.id = stale.id;

  get diagnostics v_expired = row_count;
  return v_expired;
end;
$$;

revoke execute on function public.expire_stale_topup_intents(interval, integer) from public, anon, authenticated;
grant execute on function public.expire_stale_topup_intents(interval, integer) to service_role;

-- ---------------------------------------------------------------------------
-- 2. Indexes for the activity feed and support lookups
-- ---------------------------------------------------------------------------
create index if not exists wallet_topup_intents_user_created_idx
  on public.wallet_topup_intents (user_id, created_at desc);

create index if not exists wallet_topup_intents_pending_idx
  on public.wallet_topup_intents (created_at)
  where status = 'pending';

-- The ledger feed pages by created_at desc per user; the existing index covers
-- it, but the type filter used by the activity tabs benefits from a covering
-- variant.
create index if not exists wallet_transactions_user_type_created_idx
  on public.wallet_transactions (user_id, type, created_at desc);

-- ---------------------------------------------------------------------------
-- 3. Documentation
-- ---------------------------------------------------------------------------
comment on function public.expire_stale_topup_intents(interval, integer) is
  'Marks abandoned pending top-up intents as failed. Service role only; intended for a scheduled job.';
