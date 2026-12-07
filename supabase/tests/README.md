# Supabase SQL regression suites

These files assert the database-level invariants the app depends on: row level
security on chats and messages, owner-only contact remarks, private storage
buckets, view-once photo consumption, wallet isolation, device registration and
account privacy. They are the only place where those invariants are checked
against a real PostgreSQL catalogue rather than against Kotlin code.

## Running them

```bash
supabase/tests/run.sh
```

That starts a local Supabase stack, resets it to the current migrations, runs
every suite and stops the stack again. Docker is required.

To run against a database you already provisioned (a disposable clone, never the
production project):

```bash
DATABASE_URL=postgres://postgres:postgres@127.0.0.1:54322/postgres supabase/tests/run.sh
```

`run.sh` sets `ON_ERROR_STOP=1`, so a raised assertion fails the run. A suite
that prints an error and exits 0 would be worse than not running at all.

## Rules for adding a suite

1. **Register it.** Add the filename to the `SUITES` array in `run.sh`.
   `android-native/ci/test_supabase_sql_suites.py` fails if a `.sql` file exists
   in this directory but is not listed, so a suite cannot be added and silently
   never executed.
2. **Make it self-cleaning.** Either wrap the whole file in `begin;` … `rollback;`
   or keep it strictly read-only and add it to `READ_ONLY_SUITES` in the Python
   gate. A mutating suite without a transaction leaves fixtures behind in
   whatever database it was pointed at.
3. **Never rely on `set local` outside a transaction.** `SET LOCAL role` is
   silently ignored outside a transaction block. The statements then run as the
   owning role, which bypasses row level security, so the suite passes while
   testing nothing. This is not hypothetical: `account_privacy.sql` shipped with
   exactly that bug, plus a `disable trigger` that persisted because there was
   no transaction to roll it back.
4. **`reset role` after every `set local role`.** Otherwise the role leaks into
   whatever runs next on the same connection.

## Why `chat_media_privacy.sql` exists

`20260925000100_backend_completion.sql` created a blanket permissive policy,
`gaga_media_public_read`, covering `chat-media` and `voice-messages`.
`20261007103107_enforce_private_chat_media_membership.sql` then added a
membership policy that looked like it restricted access. PostgreSQL ORs
permissive policies, so the blanket policy won and the membership check was dead
code: every chat photo, video and voice note was readable by anyone. The buckets
were also `public = true`, so the signed-URL exchange could be skipped entirely.

`20261018000000_media_upload_limits_and_privacy.sql` fixed both. Nothing
asserted the fix stayed fixed, because no suite mentioned `chat-media`. That
suite now does, and it was verified to fail against the pre-fix schema with the
message *"gaga_media_public_read still covers chat media … which ORs over the
membership check and makes it dead code"*.

## `wallet_ledger/`

`wallet_ledger/` is a self-contained harness with its own `run.sh` and README,
because it needs to emulate live-only schema objects. It is not part of
`run.sh` above; run it separately.
