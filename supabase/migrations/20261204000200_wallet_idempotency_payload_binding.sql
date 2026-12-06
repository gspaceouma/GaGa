-- ============================================================================
-- Wallet: bind idempotency keys to their payload (WLT-02)
-- ============================================================================
--
-- Problem
-- -------
-- `20261016000000_wallet_ledger_hardening.sql` made `wallet_transfer` and
-- `create_topup_intent` idempotent, but only on the *key*. Reusing the same key
-- with a different amount, currency, recipient or provider silently returned the
-- first result:
--
--   * `wallet_transfer` returns `true` as soon as any row with that
--     (user_id, idempotency_key) exists, so a client that reuses a key after a
--     user edits the amount gets a success response for a transfer that never
--     happened at the new amount.
--   * `create_topup_intent` did `on conflict ... do update set
--     idempotency_key = excluded.idempotency_key`, so a retry with a different
--     amount returned the *old* intent id and settlement later credited the old
--     amount.
--
-- Both are correctness bugs, not just hygiene: the UI can show "sent 50" while
-- the ledger recorded 5.
--
-- Fix
-- ---
-- Enforce payload binding at the storage layer with a trigger, so every current
-- and future writer inherits it without re-implementing the check. A reused key
-- whose payload differs is a hard error (22000), never a silent success.
-- Same-payload retries keep working exactly as before.
-- ============================================================================

-- ---------------------------------------------------------------------------
-- 1. Ledger: a reused key must describe the same movement
-- ---------------------------------------------------------------------------
create or replace function public.wallet_tx_enforce_idempotency_binding()
returns trigger
language plpgsql
security definer
set search_path = public, pg_catalog, pg_temp
as $$
declare
  v_existing public.wallet_transactions;
begin
  if new.idempotency_key is null or new.idempotency_key = '' then
    return new;
  end if;

  select * into v_existing
    from public.wallet_transactions
   where user_id = new.user_id
     and idempotency_key = new.idempotency_key
   limit 1;

  if not found then
    return new;
  end if;

  -- Same key, same movement: the caller is retrying, which is the supported
  -- case. The unique index already prevents a second row.
  if v_existing.amount = new.amount
     and v_existing.currency = new.currency
     and v_existing.type = new.type
     and v_existing.related_user_id is not distinct from new.related_user_id then
    return new;
  end if;

  raise exception 'idempotency_key_reused_with_different_payload'
    using errcode = '22000',
          detail = format(
            'key %s was first used for %s %s %s',
            new.idempotency_key, v_existing.type, v_existing.amount, v_existing.currency
          );
end;
$$;

drop trigger if exists wallet_tx_idempotency_binding on public.wallet_transactions;
create trigger wallet_tx_idempotency_binding
  before insert on public.wallet_transactions
  for each row execute function public.wallet_tx_enforce_idempotency_binding();

revoke execute on function public.wallet_tx_enforce_idempotency_binding() from public, anon, authenticated;

-- ---------------------------------------------------------------------------
-- 2. Top-up intents: a reused key must describe the same request
-- ---------------------------------------------------------------------------
create or replace function public.create_topup_intent(
  p_amount numeric,
  p_currency text default 'coins',
  p_provider text default null,
  p_idempotency_key text default null
)
returns uuid
language plpgsql
security definer
set search_path = public, pg_catalog, pg_temp
as $$
declare
  v_uid uuid := auth.uid();
  v_id uuid;
  v_currency text := lower(coalesce(p_currency, 'coins'));
  v_key text := coalesce(nullif(p_idempotency_key, ''), gen_random_uuid()::text);
  v_existing public.wallet_topup_intents;
begin
  if v_uid is null then
    raise exception 'Not authenticated' using errcode = '42501';
  end if;
  if p_amount is null or p_amount <= 0 then
    raise exception 'Amount must be positive';
  end if;

  -- Serialise concurrent retries on the same key before inspecting them, so two
  -- racing requests cannot both pass the "not found" branch.
  perform pg_advisory_xact_lock(hashtextextended(v_uid::text || ':' || v_key, 0));

  select * into v_existing
    from public.wallet_topup_intents
   where user_id = v_uid
     and idempotency_key = v_key
   limit 1;

  if found then
    if v_existing.amount <> p_amount
       or v_existing.currency <> v_currency
       or v_existing.provider is distinct from p_provider then
      raise exception 'idempotency_key_reused_with_different_payload'
        using errcode = '22000',
              detail = format(
                'intent %s was created for %s %s',
                v_existing.id, v_existing.amount, v_existing.currency
              );
    end if;
    -- A settled intent must not be re-settled by a retry.
    if v_existing.status <> 'pending' then
      raise exception 'topup_intent_not_pending'
        using errcode = '22000',
              detail = format('intent %s is %s', v_existing.id, v_existing.status);
    end if;
    return v_existing.id;
  end if;

  insert into public.wallet_topup_intents (user_id, amount, currency, provider, status, idempotency_key)
  values (v_uid, p_amount, v_currency, p_provider, 'pending', v_key)
  returning id into v_id;

  return v_id;
end;
$$;

revoke execute on function public.create_topup_intent(numeric, text, text, text) from public;
grant execute on function public.create_topup_intent(numeric, text, text, text) to authenticated;

-- ---------------------------------------------------------------------------
-- 3. Settlement: validate the provider transaction id, keep replay idempotent
-- ---------------------------------------------------------------------------
create or replace function public.credit_wallet_from_settlement(
  p_intent_id uuid,
  p_provider_txn_id text
)
returns boolean
language plpgsql
security definer
set search_path = public, pg_catalog, pg_temp
as $$
declare
  v_intent public.wallet_topup_intents;
  v_balance numeric;
  v_after numeric;
begin
  -- Defence in depth: even if the grant were misconfigured, refuse client roles.
  if coalesce(current_setting('request.jwt.claim.role', true), '') in ('anon', 'authenticated') then
    raise exception 'service_role_required' using errcode = '42501';
  end if;

  if p_provider_txn_id is null or length(trim(p_provider_txn_id)) = 0 then
    raise exception 'provider_txn_id_required' using errcode = '22000';
  end if;

  select * into v_intent
    from public.wallet_topup_intents
   where id = p_intent_id
   for update;

  if not found then
    raise exception 'Top-up intent not found';
  end if;
  -- A retried webhook for an already-settled intent is a successful no-op.
  if v_intent.status = 'settled' then
    return true;
  end if;
  if v_intent.status <> 'pending' then
    raise exception 'Intent is not pending';
  end if;

  insert into public.wallets (id, user_id, coins, usd_balance, bdt_balance, transactions)
  values (v_intent.user_id, v_intent.user_id, 0, 0, 0, '[]'::jsonb)
  on conflict (user_id) do nothing;

  select coins into v_balance from public.wallets where user_id = v_intent.user_id for update;
  v_after := coalesce(v_balance, 0) + v_intent.amount;

  update public.wallets
     set coins = coins + v_intent.amount,
         total_earned = coalesce(total_earned, 0) + v_intent.amount,
         updated_at = now()
   where user_id = v_intent.user_id;

  insert into public.wallet_transactions
    (user_id, type, amount, currency, description, metadata, idempotency_key, balance_after)
  values
    (v_intent.user_id, 'topup', v_intent.amount, v_intent.currency, 'Top-up settled',
     jsonb_build_object('provider', v_intent.provider, 'provider_txn_id', p_provider_txn_id, 'intent_id', p_intent_id),
     'topup:' || p_intent_id::text, v_after);

  update public.wallet_topup_intents
     set status = 'settled', provider_txn_id = p_provider_txn_id, settled_at = timezone('utc', now())
   where id = p_intent_id;

  return true;
end;
$$;

revoke execute on function public.credit_wallet_from_settlement(uuid, text) from public, anon, authenticated;
grant execute on function public.credit_wallet_from_settlement(uuid, text) to service_role;
