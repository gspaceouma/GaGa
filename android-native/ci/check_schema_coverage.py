#!/usr/bin/env python3
"""Report tables that the migrations reference but never create.

WHY THIS EXISTS
---------------
`public.chats` and `public.messages` are the two most important tables in the
product, and neither is created by any file in `supabase/migrations/`. They were
created directly against the hosted project before migrations were adopted, so a
fresh environment replaying this repository gets a database where the chat
feature cannot work, and the schema that production actually runs is invisible
to review.

That is the real "schema drift" item in the Phase 1 roadmap. The fix is not to
invent a `create table` from memory -- a guessed column list would silently
diverge from production. The fix is to (a) make the gap visible and (b) stop it
growing, until the baseline is captured from the live database with

    supabase db dump --schema public -f supabase/schema/baseline.sql

This check therefore:
  * scans every migration for `create table` and for references to a table
    (`references`, `alter table`, `from`, `join`, `into`, `update`, `on`),
  * reports referenced-but-never-created tables,
  * in `--strict` mode, fails when a *new* unversioned table appears that is not
    listed in `supabase/schema-baseline.json`.

Exit codes: 0 = ok, 1 = new drift in strict mode.
"""
from __future__ import annotations

import argparse
import json
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]
MIGRATIONS = ROOT / "supabase" / "migrations"
BASELINE = ROOT / "supabase" / "schema-baseline.json"

CREATE_RE = re.compile(
    r"create\s+table\s+(?:if\s+not\s+exists\s+)?(?:public\.)?([a-z_][a-z0-9_]*)",
    re.IGNORECASE,
)
REFERENCE_PATTERNS = [
    # Only `public.`-qualified references are counted. Unqualified identifiers in
    # plpgsql bodies are overwhelmingly variables (`from p_chat_id`, `on conflict`),
    # so matching them produces mostly noise. Every migration in this repository
    # qualifies table names with `public.`, which makes this precise.
    re.compile(r"references\s+public\.([a-z_][a-z0-9_]*)", re.IGNORECASE),
    re.compile(r"alter\s+table\s+(?:if\s+exists\s+)?(?:only\s+)?public\.([a-z_][a-z0-9_]*)", re.IGNORECASE),
    re.compile(r"\bfrom\s+public\.([a-z_][a-z0-9_]*)", re.IGNORECASE),
    re.compile(r"\bjoin\s+public\.([a-z_][a-z0-9_]*)", re.IGNORECASE),
    re.compile(r"\binto\s+public\.([a-z_][a-z0-9_]*)", re.IGNORECASE),
    re.compile(r"\bupdate\s+public\.([a-z_][a-z0-9_]*)", re.IGNORECASE),
    re.compile(r"\bon\s+public\.([a-z_][a-z0-9_]*)", re.IGNORECASE),
    re.compile(r"\btruncate\s+(?:table\s+)?public\.([a-z_][a-z0-9_]*)", re.IGNORECASE),
]

NOISE = {
    "conflict", "delete", "select", "where", "set", "values", "table", "only",
    "function", "trigger", "constraint", "duplicate", "nothing", "update",
    "insert", "returning", "lateral", "unnest", "generate_series",
    "jsonb_array_elements", "jsonb_each", "jsonb_object_keys", "auth", "storage",
    "vault", "extensions", "pg_catalog", "information_schema", "public",
    "gaga_private", "gaga_internal", "row", "new", "old", "excluded",
    "conflict_target", "do", "each", "statement", "view", "materialized",
    "index", "schema", "policy", "role", "type", "domain", "sequence",
    "extension", "grant", "revoke", "comment", "alter", "create", "drop",
}


def scan() -> tuple[set[str], set[str]]:
    created: set[str] = set()
    referenced: set[str] = set()
    for path in sorted(MIGRATIONS.glob("*.sql")):
        text = path.read_text(encoding="utf-8", errors="replace")
        text = re.sub(r"--[^\n]*", "", text)
        created.update(m.group(1).lower() for m in CREATE_RE.finditer(text))
        for pattern in REFERENCE_PATTERNS:
            for match in pattern.finditer(text):
                name = match.group(1).lower()
                if name not in NOISE:
                    referenced.add(name)
    return created, referenced


def load_baseline() -> set[str]:
    if not BASELINE.exists():
        return set()
    data = json.loads(BASELINE.read_text(encoding="utf-8"))
    return {row["table"] for row in data.get("unversioned", [])}


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--strict", action="store_true", help="fail on new drift")
    parser.add_argument("--json", action="store_true", help="machine-readable output")
    args = parser.parse_args()

    created, referenced = scan()
    unversioned = sorted(referenced - created)
    baseline = load_baseline()
    new_drift = sorted(set(unversioned) - baseline)

    if args.json:
        print(json.dumps({
            "created": sorted(created),
            "unversioned": unversioned,
            "baseline": sorted(baseline),
            "new_drift": new_drift,
        }, indent=2))
        return 1 if (args.strict and new_drift) else 0
    else:
        print(f"tables created in migrations: {len(created)}")
        print(f"tables referenced but never created: {len(unversioned)}")
        for name in unversioned:
            marker = "NEW" if name in new_drift else "known"
            print(f"  [{marker}] public.{name}")
        if new_drift:
            print()
            print("New unversioned tables detected. Either add the create statement")
            print("to a migration, or record it in supabase/schema-baseline.json.")
        elif unversioned:
            print()
            print("All unversioned tables are in the recorded baseline.")

    if args.strict and new_drift:
        print(f"FAIL: {len(new_drift)} new unversioned table(s): {', '.join(new_drift)}", file=sys.stderr)
        return 1
    print("Schema coverage check passed.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
