"""Tests for the schema-coverage guard.

The guard exists because `public.chats` and `public.messages` are referenced by
dozens of migrations but created by none of them. These tests pin the two
behaviours that matter: the scanner finds a referenced-but-uncreated table, and
strict mode fails only on drift that is *not* in the recorded baseline.
"""
from __future__ import annotations

import importlib.util
import json
import pathlib
import tempfile
import unittest

CI = pathlib.Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location("check_schema_coverage", CI / "check_schema_coverage.py")
guard = importlib.util.module_from_spec(spec)
assert spec.loader is not None
spec.loader.exec_module(guard)


class SchemaCoverageTest(unittest.TestCase):
    def test_created_tables_are_not_reported(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            migrations = pathlib.Path(tmp)
            (migrations / "001.sql").write_text(
                "create table public.alpha (id uuid primary key);\n"
                "alter table public.alpha add column name text;\n",
                encoding="utf-8",
            )
            original = guard.MIGRATIONS
            guard.MIGRATIONS = migrations
            try:
                created, referenced = guard.scan()
            finally:
                guard.MIGRATIONS = original
        self.assertIn("alpha", created)
        self.assertEqual(set(), referenced - created)

    def test_referenced_but_uncreated_table_is_reported(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            migrations = pathlib.Path(tmp)
            (migrations / "001.sql").write_text(
                "create or replace function public.f() returns void language sql as $$\n"
                "  select 1 from public.chats where id = 'x';\n"
                "$$;\n",
                encoding="utf-8",
            )
            original = guard.MIGRATIONS
            guard.MIGRATIONS = migrations
            try:
                created, referenced = guard.scan()
            finally:
                guard.MIGRATIONS = original
        self.assertNotIn("chats", created)
        self.assertIn("chats", referenced - created)

    def test_comments_are_ignored(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            migrations = pathlib.Path(tmp)
            (migrations / "001.sql").write_text(
                "-- create table public.ghost (id uuid);\n"
                "select 1;\n",
                encoding="utf-8",
            )
            original = guard.MIGRATIONS
            guard.MIGRATIONS = migrations
            try:
                created, _ = guard.scan()
            finally:
                guard.MIGRATIONS = original
        self.assertNotIn("ghost", created)

    def test_unqualified_plpgsql_variables_are_not_tables(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            migrations = pathlib.Path(tmp)
            (migrations / "001.sql").write_text(
                "create or replace function public.f(p_chat_id text) returns void language plpgsql as $$\n"
                "begin\n"
                "  select 1 from p_chat_id;\n"
                "  insert into t values (1) on conflict do nothing;\n"
                "end $$;\n",
                encoding="utf-8",
            )
            original = guard.MIGRATIONS
            guard.MIGRATIONS = migrations
            try:
                _, referenced = guard.scan()
            finally:
                guard.MIGRATIONS = original
        self.assertEqual(set(), referenced)

    def test_repository_baseline_covers_current_drift(self) -> None:
        """The checked-in baseline must match reality, or strict mode is a lie."""
        created, referenced = guard.scan()
        unversioned = set(referenced - created)
        baseline = guard.load_baseline()
        self.assertEqual(
            set(), unversioned - baseline,
            "new unversioned table(s) appeared; add a migration or update "
            "supabase/schema-baseline.json",
        )

    def test_baseline_entries_are_documented(self) -> None:
        data = json.loads(guard.BASELINE.read_text(encoding="utf-8"))
        for row in data["unversioned"]:
            with self.subTest(table=row["table"]):
                self.assertTrue(row.get("note"), "each baseline table needs a note")


if __name__ == "__main__":
    unittest.main()
