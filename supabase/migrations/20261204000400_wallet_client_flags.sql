-- ============================================================================
-- Wallet client flags, virtual-card waitlist, display-only card projection
-- ============================================================================
-- Why this migration exists
-- -------------------------
-- Before this file the Android client had to *guess* which wallet features were
-- live, because `wallet_feature_flags` is deliberately unreadable by clients
-- (`revoke all ... from anon, authenticated` in
-- `20261016000000_wallet_ledger_hardening.sql`). The only honest options were a
-- hardcoded constant in the app, which drifts, or reading a table the client is
-- not allowed to read.
--
-- `wallet_client_flags()` replaces the guess with a server answer. It is
-- SECURITY DEFINER so it can read the flag table, and it returns **four
-- booleans and nothing else**. That shape is the security property: a future
-- column added to `wallet_feature_flags` (a kill-switch reason, an internal
-- owner, a rollout percentage) cannot leak through this function, because the
-- return type is fixed at creation time and contains no such column.
--
-- Nothing here issues a card and nothing here moves money. Both card flags stay
-- off, and the waitlist is a request, not an entitlement.
-- ============================================================================

-- ---------------------------------------------------------------------------
-- 1. `coin_top_up` becomes an explicit, off-by-default flag
-- ---------------------------------------------------------------------------
-- The Android mirror (`WalletFeatureFlags.COIN_TOP_UP`) already existed as a
-- constant. Inserting the row means the server answer and the client constant
-- are describing the same thing instead of one of them being absent.
insert into public.wallet_feature_flags (flag, enabled)
values ('coin_top_up', false)
on conflict (flag) do nothing;

-- ---------------------------------------------------------------------------
-- 2. Client-readable flags: four booleans, fixed shape
-- ---------------------------------------------------------------------------
create or replace function public.wallet_client_flags()
returns table (
  virtual_card boolean,
  virtual_card_funding boolean,
  coin_top_up boolean,
  real_money_p2p boolean
)
language sql
stable
security definer
set search_path = public, pg_catalog, pg_temp
as $$
  select
    coalesce((select enabled from public.wallet_feature_flags where flag = 'virtual_card'), false),
    coalesce((select enabled from public.wallet_feature_flags where flag = 'virtual_card_funding'), false),
    coalesce((select enabled from public.wallet_feature_flags where flag = 'coin_top_up'), false),
    coalesce((select enabled from public.wallet_feature_flags where flag = 'real_money_p2p'), false);
$$;

revoke execute on function public.wallet_client_flags() from public, anon;
grant execute on function public.wallet_client_flags() to authenticated, service_role;

comment on function public.wallet_client_flags() is
  'The only client-readable view of wallet feature flags: four booleans, no other columns.';

-- ---------------------------------------------------------------------------
-- 3. Display-only card projection
-- ---------------------------------------------------------------------------
-- The client could read `virtual_cards` directly (the RLS policy allows a user
-- to select their own row), but a table read returns *every* column. If a
-- sensitive column is ever added to that table — even by accident, even in a
-- future migration — a direct table read would start shipping it to the app
-- with no code change and no review.
--
-- This function pins the projection instead. The column list below is the
-- contract; adding a column to the table cannot widen it.
create or replace function public.virtual_cards_for_me()
returns table (
  id uuid,
  brand text,
  last4 text,
  exp_month smallint,
  exp_year smallint,
  status text,
  currency text,
  daily_limit numeric,
  created_at timestamptz
)
language sql
stable
security definer
set search_path = public, pg_catalog, pg_temp
as $$
  select
    c.id,
    c.brand,
    c.last4,
    c.exp_month,
    c.exp_year,
    c.status,
    c.currency,
    c.daily_limit,
    c.created_at
  from public.virtual_cards c
  where c.user_id = auth.uid()
  order by c.created_at desc;
$$;

revoke execute on function public.virtual_cards_for_me() from public, anon;
grant execute on function public.virtual_cards_for_me() to authenticated, service_role;

comment on function public.virtual_cards_for_me() is
  'Display metadata for the caller''s cards. Fixed projection: no PAN, CVV or issuer identifiers.';

-- ---------------------------------------------------------------------------
-- 4. Virtual-card waitlist
-- ---------------------------------------------------------------------------
-- A "notify me" button that stores nothing is a lie. This table makes the
-- request real and auditable, and it is the list support will work from when a
-- card programme opens.
--
-- One row per user: pressing the button twice is idempotent, not a second
-- request. `status` is written by the server (invited / declined / converted);
-- a client may only ever insert itself as `waiting`.
create table if not exists public.virtual_card_interest (
  user_id uuid primary key references auth.users(id) on delete cascade,
  -- Optional context ("I want to pay for groceries"). Bounded so the table
  -- cannot be used as free storage.
  note text check (note is null or char_length(note) <= 280),
  status text not null default 'waiting'
    check (status in ('waiting', 'invited', 'declined', 'converted')),
  created_at timestamptz not null default timezone('utc', now()),
  updated_at timestamptz not null default timezone('utc', now())
);

alter table public.virtual_card_interest enable row level security;

drop policy if exists "virtual_card_interest_select_own" on public.virtual_card_interest;
create policy "virtual_card_interest_select_own" on public.virtual_card_interest
  for select to authenticated using (auth.uid() = user_id);

-- Insert-only, and only as `waiting`. A client cannot add itself to the list
-- already marked `invited`, and cannot write another user's row.
drop policy if exists "virtual_card_interest_insert_own" on public.virtual_card_interest;
create policy "virtual_card_interest_insert_own" on public.virtual_card_interest
  for insert to authenticated
  with check (auth.uid() = user_id and status = 'waiting');

-- No update or delete policy: once on the list, only the service role moves a
-- row between statuses. Removing yourself is a support action, not a client one.
revoke all on public.virtual_card_interest from anon, authenticated;
grant select, insert on public.virtual_card_interest to authenticated;

comment on table public.virtual_card_interest is
  'Users who asked to be told when virtual cards open. One row per user; clients may only insert themselves as waiting.';

-- ---------------------------------------------------------------------------
-- 5. Keep the waitlist honest about time
-- ---------------------------------------------------------------------------
create or replace function public.virtual_card_interest_touch()
returns trigger
language plpgsql
security definer
set search_path = public, pg_catalog, pg_temp
as $$
begin
  new.updated_at := timezone('utc', now());
  return new;
end;
$$;

drop trigger if exists virtual_card_interest_touch on public.virtual_card_interest;
create trigger virtual_card_interest_touch
  before update on public.virtual_card_interest
  for each row execute function public.virtual_card_interest_touch();

revoke execute on function public.virtual_card_interest_touch() from public, anon, authenticated;
