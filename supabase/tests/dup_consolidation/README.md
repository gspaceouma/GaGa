# Duplicate-state consolidation — verification harness

This directory contains a **self-contained, reproducible** harness for
[`supabase/migrations/20261206000100_consolidate_duplicate_state.sql`](../../migrations/20261206000100_consolidate_duplicate_state.sql),
the additive migration that removes the *genuine* backend duplication in GaGa's
chat state without deleting anything that is not a duplicate.

## What it proves

The migration is deliberately conservative. It must:

1. **Preserve every legacy row.** `per_chat_preferences` is renamed to
   `per_chat_preferences_legacy`, not dropped, and keys the canonical tables do
   not model (for example `customTheme`) survive untouched.
2. **Lift, not lose.** `pinned`, `muted` and `archived` are backfilled into
   `chat_user_settings`, which becomes the single source of truth.
3. **Keep the old name working.** `per_chat_preferences` becomes a view over the
   canonical table, so any client or edge function still reading it keeps
   working, and an `INSERT` through the view lands in the canonical table.
4. **Keep RLS intact.** A user sees only their own row through the view.
5. **Never drop a table** the app still depends on.

`test.sql` asserts each of those points (T1–T14). Any failed assertion raises,
and `run.sh` runs with `ON_ERROR_STOP=1`, so a regression fails the run instead
of printing a warning nobody reads.

## Why not a suite in `supabase/tests/*.sql`

Those suites assume the full production schema already exists and each runs in
its own connection inside `BEGIN/ROLLBACK`. This migration has to *lift* data
out of a legacy table and then replace that table with a view, so the fixtures
must exist **before** the migration runs and the result must be inspected
**after** it — in the same session. That cannot be expressed as a single
self-cleaning suite, so this follows the [`wallet_ledger/`](../wallet_ledger/)
precedent: a harness plus its own runner, kept out of the parent directory's
`*.sql` glob so `android-native/ci/test_supabase_sql_suites.py` does not demand
it be registered in `supabase/tests/run.sh`.

## Usage

```bash
PGPORT=5433 ./run.sh
```

The harness creates the `anon`, `authenticated` and `service_role` roles and an
`auth` schema, so point it at a **scratch** PostgreSQL 15 cluster, never at a
real Supabase database.
