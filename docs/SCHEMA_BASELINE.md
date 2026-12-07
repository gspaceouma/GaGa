# Schema baseline and unversioned tables

## The problem

`supabase/migrations/` contains 78 files and creates 57 tables. It does **not**
create `public.chats` or `public.messages` — the two tables the product cannot
run without — nor 25 other tables that migrations read, join, alter and
reference through foreign keys.

Those tables were created directly against the hosted project
(`fcjgbbmfqdkucfpqjxae`) before migrations were adopted. The consequences:

1. **A fresh environment cannot work.** Replaying this repository into an empty
   Postgres produces a database where every chat RPC fails on a missing
   relation. There is no reproducible path from an empty database to a working
   GaGa backend.
2. **Production schema is invisible to review.** The columns that actually exist
   on `messages` can only be inferred from the migrations that `alter` it. A
   reviewer cannot tell whether a column is missing, or whether it exists and is
   simply not in version control.
3. **Drift is silent.** Nothing detected that a new table was added to the
   hosted project without a migration, so the gap could grow indefinitely.

## Why this document does not contain a `create table`

Writing a `create table public.chats (...)` from memory would be worse than the
current state. A guessed column list would not match production, and once
committed it becomes an authoritative-looking lie: a fresh environment would
build a *different* schema from the one production runs, and every subsequent
migration would be written against the wrong shape.

The baseline must be **captured**, not invented.

## Capturing the real baseline

With the Supabase CLI authenticated against the project:

```bash
supabase link --project-ref fcjgbbmfqdkucfpqjxae
supabase db dump --schema public -f supabase/schema/baseline.sql
```

The dump contains `create table` statements for every table in `public`,
including the 27 unversioned ones. Once it is committed, the tables stop being
unversioned: the guard's scanner sees their `create table` statements and they
drop out of the report automatically. The `schema-baseline.json` entries for
those tables can then be deleted.

Do this before writing any migration that depends on a column of `chats` or
`messages` that is not already established by an existing `alter table`.

## The guard

`android-native/ci/check_schema_coverage.py` scans every migration, collects
tables that are created and tables that are referenced, and reports the
difference.

```bash
# human-readable report, always exits 0
python3 android-native/ci/check_schema_coverage.py

# machine-readable
python3 android-native/ci/check_schema_coverage.py --json

# fail if a table is referenced but neither created nor in the baseline
python3 android-native/ci/check_schema_coverage.py --strict
```

Reference detection is deliberately restricted to `public.`-qualified names.
Unqualified identifiers inside plpgsql bodies are overwhelmingly variables
(`from p_chat_id`, `on conflict do nothing`), and matching them produced 128
false positives against 27 real ones.

## The baseline file

`supabase/schema-baseline.json` records the 27 currently-unversioned tables with
a note explaining what each one is. `--strict` fails only when a table appears
that is **not** in this file, so the existing gap is tracked without breaking
the build, and any *new* drift fails immediately.

The baseline is not a permanent excuse. It is a debt register. Every entry
should disappear when `supabase/schema/baseline.sql` is captured.

## Current unversioned tables

| Table | What it is |
| --- | --- |
| `chats` | Core conversation table, joined by nearly every chat RPC |
| `messages` | Core message table; only ever `alter`ed by migrations |
| `profiles` | Public profile projection used by discovery and RLS |
| `public_profiles` | Discovery-safe projection over `profiles` |
| `users` | Legacy account table predating `auth.users` adoption |
| `groups` | Group chat container |
| `group_members` | Group membership and roles |
| `friendships` | Accepted friend graph |
| `friend_requests` | Pending friend requests |
| `blocked_users` | Block list enforced by RLS |
| `notifications` | In-app notification inbox |
| `device_tokens` | FCM registration tokens |
| `call_history` | Call log rows |
| `call_signaling` | WebRTC signalling envelopes |
| `presence` | Online / last-seen presence |
| `typing` | Ephemeral typing indicators (realtime) |
| `reports` | Abuse report records |
| `user_reports` | Per-user report aggregate |
| `saved_messages` | Starred / saved messages |
| `qr_sessions` | QR add-contact sessions |
| `subscriptions` | Premium subscription state |
| `wallets` | Wallet balance rows |
| `live_streams` | Live stream registry |
| `live_stream_signals` | Live stream signalling |
| `voice_rooms` | Voice room registry |
| `voice_room_signals` | Voice room signalling |
| `per_chat_preferences_legacy` | Superseded by `chat_user_settings` |

## CI wiring

The guard is a plain script, so it needs no dependencies beyond Python 3.12.
Add `.github/workflows/schema-coverage.yml`:

```yaml
name: GaGa schema coverage

on:
  pull_request:
    paths:
      - 'supabase/migrations/**'
      - 'supabase/schema-baseline.json'
      - 'android-native/ci/check_schema_coverage.py'
      - 'android-native/ci/test_check_schema_coverage.py'
  push:
    branches: [main]
    paths:
      - 'supabase/migrations/**'
      - 'supabase/schema-baseline.json'
      - 'android-native/ci/check_schema_coverage.py'
      - 'android-native/ci/test_check_schema_coverage.py'
  workflow_dispatch:

permissions:
  contents: read

jobs:
  schema-coverage:
    name: Unversioned table guard
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-python@v5
        with:
          python-version: '3.12'
      - name: Run guard tests
        run: python3 -m unittest discover -s android-native/ci -p 'test_check_schema_coverage.py' -v
      - name: Fail on new schema drift
        run: python3 android-native/ci/check_schema_coverage.py --strict
      - name: Settings truth guard
        run: |
          python3 android-native/ci/check_settings_truth.py
          python3 -m unittest discover -s android-native/ci -p 'test_settings_truth.py' -v
```

The workflow file is not part of the commit that introduced the guard because
the automation token used for that push has no `workflows` permission. It must
be added by a maintainer or a token with workflow scope.
