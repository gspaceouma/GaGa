#!/usr/bin/env bash
# Reproducible verification harness for the duplicate-state consolidation.
#
# Spins up a throwaway PostgreSQL database, reconstructs only the objects the
# consolidation migration touches (see ./harness.sql), seeds the legacy rows a
# real pre-migration database would hold, applies
# supabase/migrations/20261206000100_consolidate_duplicate_state.sql, and then
# runs the assertions in ./test.sql.
#
# Why a custom harness instead of a suite in supabase/tests/*.sql
# ---------------------------------------------------------------
# The suites in the parent directory assume the full production schema already
# exists and each one runs in its own psql connection inside BEGIN/ROLLBACK.
# This migration has to *lift* data out of a legacy table into a canonical one
# and then replace the legacy table with a view, so the fixtures must be created
# BEFORE the migration runs, in the same session, and the result must be
# inspected AFTER it. That cannot be expressed as a single self-cleaning suite,
# so it follows the wallet_ledger/ precedent: a harness plus a runner.
#
# Requirements: a local PostgreSQL 15 cluster you can create databases on. The
# harness creates the anon / authenticated / service_role roles and an `auth`
# schema, so point it at a scratch cluster, never at a real Supabase database.
#
# Usage:
#   PGPORT=5433 ./run.sh
#
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../../.." && pwd)"
MIGRATION="$ROOT/supabase/migrations/20261206000100_consolidate_duplicate_state.sql"

PORT="${PGPORT:-5432}"
DB="${PGDATABASE:-gaga_dup_consolidation_test}"

[[ -f "$MIGRATION" ]] || { echo "error: migration not found: $MIGRATION" >&2; exit 2; }

echo "### rebuilding '$DB' on port $PORT"
dropdb   -p "$PORT" --if-exists "$DB"
createdb -p "$PORT" "$DB"

echo "### harness (only the objects the migration touches)"
psql -p "$PORT" -d "$DB" -v ON_ERROR_STOP=1 -q -f "$HERE/harness.sql"

echo "### fixtures + migration + assertions"
psql -p "$PORT" -d "$DB" -v ON_ERROR_STOP=1 -q \
  -v migration="$MIGRATION" \
  -f "$HERE/test.sql"

echo
echo "### done — every assertion above must have raised nothing."
