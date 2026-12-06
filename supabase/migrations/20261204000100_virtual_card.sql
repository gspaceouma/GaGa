-- ============================================================================
-- Virtual debit card: schema, flags OFF, audit trail (WLT-01 / WLT-03)
-- ============================================================================
--
-- Scope of this migration
-- -----------------------
-- This ships the *storage and safety rails* for a virtual debit card. It does
-- NOT issue cards and it does NOT move money. Both feature flags are inserted
-- disabled, and every client-facing path fails closed while they are off.
--
-- Why a card exists at all: GaGa's wallet holds a server-authoritative coin
-- balance. A virtual card is the regulated bridge from that balance to card-rail
-- spending. That bridge is an issuer relationship, not a code change, so the
-- product must be able to say "not available yet" without pretending otherwise.
--
-- PCI / data-minimisation stance
-- ------------------------------
-- No PAN, CVV, expiry or cardholder name is stored in this database. The issuer
-- is the system of record for card data; GaGa stores only the issuer's opaque
-- card id plus display metadata (brand, last four, expiry). A full card number
-- must never reach Postgres, logs, or the client.
-- ============================================================================

-- ---------------------------------------------------------------------------
-- 1. Feature flags (both OFF; enabling is a deliberate, audited operation)
-- ---------------------------------------------------------------------------
insert into public.wallet_feature_flags (flag, enabled)
values
  ('virtual_card', false),
  ('virtual_card_funding', false)
on conflict (flag) do nothing;

-- ---------------------------------------------------------------------------
-- 2. Cards: display metadata only, never card data
-- ---------------------------------------------------------------------------
create table if not exists public.virtual_cards (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  -- Opaque identifier issued by the card issuer. Unique per issuer so a
  -- duplicated webhook cannot create two rows for one card.
  issuer_card_id text not null,
  issuer text not null,
  brand text,
  last4 text check (last4 is null or last4 ~ '^[0-9]{4}$'),
  exp_month smallint check (exp_month is null or exp_month between 1 and 12),
  exp_year smallint check (exp_year is null or exp_year between 2024 and 2100),
  status text not null default 'pending'
    check (status in ('pending', 'active', 'frozen', 'cancelled', 'failed')),
  currency text not null default 'usd',
  -- Per-card spending cap, enforced by the issuer. Stored so support can see
  -- the limit that was actually provisioned, not what the UI claimed.
  daily_limit numeric check (daily_limit is null or daily_limit >= 0),
  created_at timestamptz not null default timezone('utc', now()),
  updated_at timestamptz not null default timezone('utc', now()),
  unique (issuer, issuer_card_id)
);

create index if not exists virtual_cards_user_idx
  on public.virtual_cards (user_id, created_at desc);

alter table public.virtual_cards enable row level security;

drop policy if exists "virtual_cards_select_own" on public.virtual_cards;
create policy "virtual_cards_select_own" on public.virtual_cards
  for select to authenticated using (auth.uid() = user_id);

-- Read-only for clients. Cards are created and mutated exclusively by the
-- `virtual-card` Edge Function using the service role, so a compromised client
-- cannot mint a card or flip its status.
revoke all on public.virtual_cards from anon, authenticated;
grant select on public.virtual_cards to authenticated;

-- ---------------------------------------------------------------------------
-- 3. Webhook audit + replay protection
-- ---------------------------------------------------------------------------
create table if not exists public.virtual_card_events (
  id uuid primary key default gen_random_uuid(),
  issuer text not null,
  provider_event_id text not null,
  event_type text not null,
  -- The raw body is kept for dispute resolution. It is written by the Edge
  -- Function only after the signature has been verified, and it never contains
  -- card data because the issuer sends references, not PANs.
  payload jsonb not null default '{}'::jsonb,
  received_at timestamptz not null default timezone('utc', now()),
  processed_at timestamptz,
  processing_error text,
  unique (issuer, provider_event_id)
);

create index if not exists virtual_card_events_unprocessed_idx
  on public.virtual_card_events (received_at)
  where processed_at is null;

alter table public.virtual_card_events enable row level security;
-- No client policy at all: this table is service-role only.
revoke all on public.virtual_card_events from anon, authenticated;

-- ---------------------------------------------------------------------------
-- 4. Ledger types for card money movement (unused while flags are off)
-- ---------------------------------------------------------------------------
-- The ledger CHECK constraint predates card rails. Extend it now so that
-- enabling funding later does not require a second migration in the middle of a
-- money path. Nothing writes these types while `virtual_card_funding` is false.
alter table public.wallet_transactions drop constraint if exists wallet_transactions_type_check;
alter table public.wallet_transactions
  add constraint wallet_transactions_type_check
  check (type in (
    'earn', 'spend', 'transfer_in', 'transfer_out', 'topup', 'refund', 'adjust',
    'challenge', 'convert', 'card_funding', 'card_spend', 'card_refund'
  ));

-- ---------------------------------------------------------------------------
-- 5. Server-side gate helper
-- ---------------------------------------------------------------------------
-- Single place that answers "is the card product on?". Both the Edge Function
-- and any future SQL path call this instead of re-reading the flag table, so
-- there is exactly one definition of "enabled".
create or replace function public.virtual_card_enabled()
returns boolean
language sql
stable
security definer
set search_path = public, pg_catalog, pg_temp
as $$
  select coalesce(
    (select enabled from public.wallet_feature_flags where flag = 'virtual_card'),
    false
  );
$$;

revoke execute on function public.virtual_card_enabled() from public, anon;
grant execute on function public.virtual_card_enabled() to authenticated, service_role;

comment on table public.virtual_cards is
  'Issuer-backed virtual debit cards. Display metadata only: no PAN/CVV is ever stored.';
comment on table public.virtual_card_events is
  'Verified issuer webhooks, unique per (issuer, provider_event_id) to make replay a no-op.';
comment on function public.virtual_card_enabled() is
  'True only when the virtual_card feature flag is explicitly enabled.';
