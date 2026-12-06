-- Reconcile the older text-code group_invites schema before the canonical
-- UUID-token foundation migration is applied.
-- Older schema: code text PK, uses integer, 10-character random code.
-- Canonical schema: id uuid PK, token uuid unique, use_count integer.

DO $$
DECLARE
  v_table_exists boolean := to_regclass('public.group_invites') is not null;
  v_code_exists boolean;
  v_uses_exists boolean;
BEGIN
  IF v_table_exists THEN
    SELECT exists (
      SELECT 1 FROM information_schema.columns
      WHERE table_schema='public' AND table_name='group_invites' AND column_name='code'
    ) INTO v_code_exists;
    SELECT exists (
      SELECT 1 FROM information_schema.columns
      WHERE table_schema='public' AND table_name='group_invites' AND column_name='uses'
    ) INTO v_uses_exists;

    IF v_code_exists IS NOT TRUE THEN
      RAISE EXCEPTION 'Cannot reconcile group_invites: legacy code column is missing';
    END IF;

    ALTER TABLE public.group_invites ADD COLUMN IF NOT EXISTS id uuid;
    ALTER TABLE public.group_invites ADD COLUMN IF NOT EXISTS token uuid;
    ALTER TABLE public.group_invites ADD COLUMN IF NOT EXISTS use_count integer;
    ALTER TABLE public.group_invites ADD COLUMN IF NOT EXISTS created_at timestamptz;

    UPDATE public.group_invites
      SET id = gen_random_uuid(),
          token = gen_random_uuid(),
          use_count = CASE WHEN v_uses_exists THEN coalesce(uses, 0) ELSE 0 END,
          created_at = coalesce(created_at, timezone('utc', now()))
      WHERE id is null OR token is null OR use_count is null;

    ALTER TABLE public.group_invites ALTER COLUMN id SET NOT NULL;
    ALTER TABLE public.group_invites ALTER COLUMN token SET NOT NULL;
    ALTER TABLE public.group_invites ALTER COLUMN use_count SET DEFAULT 0;
    ALTER TABLE public.group_invites ALTER COLUMN use_count SET NOT NULL;

    CREATE UNIQUE INDEX IF NOT EXISTS group_invites_token_legacy_compat_idx
      ON public.group_invites(token);

    -- Convert the legacy primary key to the canonical UUID primary key.
    -- Keep the text code as legacy_code so existing in-flight links remain
    -- auditable and can be migrated/reissued without deleting invite history.
    IF exists (
      SELECT 1 FROM pg_constraint
      WHERE conrelid='public.group_invites'::regclass
        AND contype='p'
    ) THEN
      ALTER TABLE public.group_invites DROP CONSTRAINT IF EXISTS group_invites_pkey;
    END IF;
    ALTER TABLE public.group_invites ADD COLUMN IF NOT EXISTS legacy_code text;
    UPDATE public.group_invites SET legacy_code = code WHERE legacy_code is null;
    ALTER TABLE public.group_invites ADD PRIMARY KEY (id);
  END IF;
END;
$$;

-- CREATE OR REPLACE cannot change these PostgreSQL function return types.
DROP FUNCTION IF EXISTS public.gaga_group_create_invite(uuid, integer, integer);
DROP FUNCTION IF EXISTS public.gaga_group_revoke_invite(text);
DROP FUNCTION IF EXISTS public.gaga_group_join_invite(text);

NOTIFY pgrst, 'reload schema';
