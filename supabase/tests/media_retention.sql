-- Read-only contract for the expired-media cleanup migration.
--
-- The cleanup RPC must remove the private thumbnail URL from message metadata
-- before it returns the message row to normal reads. The queue migration
-- captures that URL before scrub, so the worker can still delete the object.

\set ON_ERROR_STOP on

do $gaga$
declare
  definition text;
begin
  select pg_get_functiondef('public.gaga_cleanup_expired_messages()'::regprocedure)
    into definition;

  if definition is null then
    raise exception 'public.gaga_cleanup_expired_messages() is missing';
  end if;

  if definition !~* 'metadata\s*=\s*coalesce\s*\(\s*metadata\s*,\s*''\{\}''::jsonb\s*\)\s*-\s*''thumbnail''' then
    raise exception 'expired-message cleanup does not scrub metadata.thumbnail';
  end if;
end
$gaga$;

select 'expired-media metadata scrub: passed' as result;
