#!/usr/bin/env bash
#
# Replays individual Supabase migrations against a throwaway local Postgres
# database and runs the behavioural assertions in this directory.
#
# The hosted project is not reachable from CI, so the migrations are exercised
# against a Supabase-shaped stub schema (00_stubs.sql) that provides the
# `auth` / `gaga_private` / `storage` schemas, the `anon` / `authenticated`
# roles and `auth.uid()` driven by `request.jwt.claim.sub`.
#
# Usage:
#   supabase/tests/local/run.sh                      # run every suite
#   supabase/tests/local/run.sh 20_call_add_participant
#
# Requires a running PostgreSQL server and a superuser role able to create
# databases and roles (CI uses the default `postgres` superuser).

set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
MIGRATIONS="$(cd "${HERE}/../../migrations" && pwd)"

PGHOST="${PGHOST:-/var/run/postgresql}"
PGPORT="${PGPORT:-5432}"
PGUSER="${PGUSER:-postgres}"
export PGHOST PGPORT PGUSER

# The default Debian/CI install authenticates the `postgres` superuser over the
# unix socket with `peer`, so commands have to run as that OS user. Set
# GAGA_TEST_NO_SUDO=1 to call psql directly (e.g. trust auth or a CI container
# that already runs as postgres).
if [[ "${GAGA_TEST_NO_SUDO:-0}" != "1" && "$(id -un)" != "${PGUSER}" ]] && command -v sudo >/dev/null; then
  as_pg() { sudo -u "${PGUSER}" "$@"; }
else
  as_pg() { "$@"; }
fi

# suite name -> migration file
declare -A SUITES=(
  [10_group_events_test]="20261215120000_group_events.sql"
  [20_call_add_participant_test]="20261215130000_call_add_participant.sql"
)

if [[ $# -gt 0 ]]; then
  SELECTED=("$@")
else
  SELECTED=("${!SUITES[@]}")
fi

failures=0

for suite in "${SELECTED[@]}"; do
  migration="${SUITES[$suite]:-}"
  if [[ -z "${migration}" ]]; then
    echo "!! unknown suite: ${suite}" >&2
    exit 2
  fi

  db="gaga_test_${suite%%_*}"
  echo "==> ${suite}  (migration: ${migration})"

  as_pg dropdb --if-exists "${db}" >/dev/null 2>&1 || true
  as_pg createdb "${db}"

  if as_pg psql -v ON_ERROR_STOP=1 -q -d "${db}" \
        -f "${HERE}/00_stubs.sql" \
        -f "${MIGRATIONS}/${migration}" \
        -f "${HERE}/${suite}.sql" >"/tmp/${suite}.log" 2>&1; then
    echo "    PASS"
    grep -E '^(ok|PASS|-- )' "/tmp/${suite}.log" | sed 's/^/    /' || true
  else
    echo "    FAIL"
    sed 's/^/    /' "/tmp/${suite}.log"
    failures=$((failures + 1))
  fi

  as_pg dropdb --if-exists "${db}" >/dev/null 2>&1 || true
done

if [[ ${failures} -ne 0 ]]; then
  echo "${failures} suite(s) failed" >&2
  exit 1
fi

echo "all suites passed"
