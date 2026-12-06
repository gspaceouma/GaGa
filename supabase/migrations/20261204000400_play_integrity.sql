-- ============================================================================
-- Play Integrity: single-use challenges + server-side verdict audit
-- ============================================================================
--
-- The Play Integrity API answers "is this token genuine, for our package, on a
-- device Play trusts?". It does NOT answer "have I seen this token before?".
-- That is our job, and it needs durable state:
--
--   * `play_integrity_challenges` — the nonce we handed the client, bound to a
--     user, with an expiry and a consumed timestamp. Verification is a
--     conditional UPDATE (`consumed_at is null`), so two concurrent requests
--     cannot both redeem the same nonce.
--
--   * `play_integrity_verdicts` — an append-only audit row per verification.
--     When a user says "the app says my device is unsupported", support needs
--     the actual reason codes and signals. This table is service-role only:
--     it contains certificate digests and device posture, which must never be
--     readable by a client.
--
-- Both tables are written exclusively by the `play-integrity` Edge Function
-- using the service role. No client role has any access.
-- ============================================================================

-- ---------------------------------------------------------------------------
-- 1. Challenges
-- ---------------------------------------------------------------------------
create table if not exists public.play_integrity_challenges (
  nonce text primary key,
  user_id uuid not null references auth.users (id) on delete cascade,
  created_at timestamptz not null default timezone('utc', now()),
  expires_at timestamptz not null,
  consumed_at timestamptz,
  constraint play_integrity_challenges_nonce_shape check (nonce ~ '^[A-Za-z0-9_-]{22,128}$'),
  constraint play_integrity_challenges_expiry_after_creation check (expires_at > created_at)
);

comment on table public.play_integrity_challenges is
  'Single-use nonces for Play Integrity standard requests. Consumed by a conditional UPDATE so a token cannot be replayed.';

create index if not exists play_integrity_challenges_user_idx
  on public.play_integrity_challenges (user_id, expires_at desc);

-- Supports the housekeeping sweep without scanning consumed history.
create index if not exists play_integrity_challenges_live_idx
  on public.play_integrity_challenges (expires_at)
  where consumed_at is null;

-- ---------------------------------------------------------------------------
-- 2. Verdict audit
-- ---------------------------------------------------------------------------
create table if not exists public.play_integrity_verdicts (
  id bigint generated always as identity primary key,
  user_id uuid not null references auth.users (id) on delete cascade,
  feature text not null default 'sign_in',
  allowed boolean not null,
  reasons jsonb not null default '[]'::jsonb,
  signals jsonb not null default '{}'::jsonb,
  created_at timestamptz not null default timezone('utc', now()),
  constraint play_integrity_verdicts_feature_shape check (feature ~ '^[a-z_]{3,40}$')
);

comment on table public.play_integrity_verdicts is
  'Append-only audit of Play Integrity verdicts. Service-role only: contains certificate digests and device posture.';

create index if not exists play_integrity_verdicts_user_idx
  on public.play_integrity_verdicts (user_id, created_at desc);

create index if not exists play_integrity_verdicts_denied_idx
  on public.play_integrity_verdicts (created_at desc)
  where allowed = false;

-- ---------------------------------------------------------------------------
-- 3. Lock both tables down to the service role
-- ---------------------------------------------------------------------------
alter table public.play_integrity_challenges enable row level security;
alter table public.play_integrity_verdicts enable row level security;

-- No policies at all: RLS with zero policies denies every non-owner role, and
-- the explicit revokes make the intent obvious to the next reader.
revoke all on public.play_integrity_challenges from anon, authenticated;
revoke all on public.play_integrity_verdicts from anon, authenticated;

-- ---------------------------------------------------------------------------
-- 4. Housekeeping
-- ---------------------------------------------------------------------------
create or replace function public.expire_play_integrity_challenges(
  p_older_than interval default interval '1 day',
  p_limit integer default 1000
)
returns integer
language plpgsql
security definer
set search_path = public, pg_catalog, pg_temp
as $$
declare
  v_deleted integer;
begin
  if coalesce(current_setting('request.jwt.claim.role', true), '') in ('anon', 'authenticated') then
    raise exception 'service_role_required' using errcode = '42501';
  end if;

  if p_older_than is null or p_older_than < interval '1 hour' then
    raise exception 'refusing to expire challenges younger than one hour';
  end if;

  with stale as (
    select nonce
      from public.play_integrity_challenges
     where expires_at < timezone('utc', now()) - p_older_than
     order by expires_at
     limit greatest(p_limit, 1)
     for update skip locked
  )
  delete from public.play_integrity_challenges c
   using stale
   where c.nonce = stale.nonce;

  get diagnostics v_deleted = row_count;
  return v_deleted;
end;
$$;

revoke all on function public.expire_play_integrity_challenges(interval, integer) from anon, authenticated;

comment on function public.expire_play_integrity_challenges(interval, integer) is
  'Service-role housekeeping: deletes long-expired Play Integrity challenges. Refuses windows under one hour.';
