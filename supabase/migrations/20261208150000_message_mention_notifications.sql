-- @-mention notification producer.
--
-- WHY THIS EXISTS
-- ---------------
-- The Android client classifies notifications into the "Mentions" tab with
-- `NotificationCategory.MENTIONS`, which matches a row whose `data` carries
-- `type = "mention"` (or `mention` / `is_mention` = "true"). Until now nothing
-- ever produced such a row: mentions were not parsed on send, so the tab could
-- only ever be empty. The client half now writes the resolved mentions into
-- `messages.metadata->'mentions'`, and this trigger turns those into inbox rows.
--
-- WHY THE INBOX AND NOT A PUSH
-- ----------------------------
-- `send-fcm-push` already understands an `is_mention` flag, and the payload
-- tests cover it. The function that calls it for ordinary messages,
-- `public.gaga_notify_message_push()`, predates migration control: it is part of
-- the hosted baseline (`supabase/schema-baseline.json` records the same gap for
-- tables) and its body is not in version control, so rewriting it here would be
-- guesswork that could silently drop every message push. Writing the inbox row
-- instead is additive, cannot break the existing push, and is the surface the
-- Mentions tab actually reads. When the baseline function is finally captured,
-- folding `is_mention` into its payload is a one-line change on top of this.
--
-- SEMANTICS
-- ---------
--   * One row per mentioned user, never for the sender.
--   * Only members of the chat are notified; a stale or forged mention entry
--     for an outsider is ignored rather than trusted.
--   * `type` stays 'message' so the existing enum-backed column and the
--     Android `NotificationType` mapping keep working; the mention-ness lives
--     in `data`, which is where the classifier looks.
--   * Each insert is isolated in its own subtransaction. A notification
--     problem must never roll back the message that triggered it.
--   * Re-running the trigger for the same message is a no-op: an existing row
--     for (user, message_id) is detected first.
--
-- Idempotent: safe to re-run.

-- ---------------------------------------------------------------------------
-- Producer
-- ---------------------------------------------------------------------------
create or replace function gaga_private.notify_message_mentions()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_mentions jsonb;
  v_entry jsonb;
  v_user_id text;
  v_sender_name text;
  v_chat_title text;
  v_preview text;
begin
  -- Nothing to do for the overwhelming majority of messages.
  v_mentions := new.metadata -> 'mentions';
  if v_mentions is null
     or jsonb_typeof(v_mentions) <> 'array'
     or jsonb_array_length(v_mentions) = 0 then
    return new;
  end if;

  -- Defaults matter: `select into` leaves the variable NULL when no row
  -- matches, and `NULL || ' mentioned you'` would produce a NULL title.
  v_sender_name := 'Someone';
  v_chat_title := 'this chat';

  select coalesce(nullif(p.display_name, ''), nullif(p.username, ''), 'Someone')
    into v_sender_name
    from public.profiles p
   where p.id::text = new.sender_id::text;

  -- The column is `name` on the chats table (the client DTO maps it to `title`).
  select coalesce(nullif(c.name, ''), 'this chat')
    into v_chat_title
    from public.chats c
   where c.id = new.chat_id;

  -- A short, already-truncated preview. The mention row is a pointer to the
  -- message, not a second copy of it, so this stays deliberately small.
  v_preview := left(coalesce(new.content, ''), 140);

  for v_entry in select * from jsonb_array_elements(v_mentions)
  loop
    v_user_id := v_entry ->> 'user_id';

    -- Skip malformed entries, self-mentions and anyone outside the chat.
    continue when v_user_id is null or v_user_id = '';
    continue when v_user_id = new.sender_id::text;
    continue when not exists (
      select 1 from public.chats c
       where c.id = new.chat_id
         and v_user_id = any (coalesce(c.participants, '{}'::text[]))
    );

    -- Idempotency: the trigger can fire again for a replayed insert.
    continue when exists (
      select 1 from public.notifications n
       where n.user_id::text = v_user_id
         and n.data ->> 'message_id' = new.id::text
         and n.data ->> 'type' = 'mention'
    );

    begin
      insert into public.notifications (
        user_id, type, title, body, from_id, data, created_at
      ) values (
        v_user_id::uuid,
        'message',
        v_sender_name || ' mentioned you',
        case when v_preview = '' then 'You were mentioned in ' || v_chat_title
             else v_preview end,
        new.sender_id,
        jsonb_build_object(
          'type', 'mention',
          'mention', 'true',
          'is_mention', 'true',
          'chat_id', new.chat_id,
          'message_id', new.id,
          'sender_id', new.sender_id
        ),
        timezone('utc', now())
      );
    exception when others then
      -- A notification failure must never lose the message.
      null;
    end;
  end loop;

  return new;
end $$;

comment on function gaga_private.notify_message_mentions() is
  'Fan-out for @-mentions: writes one inbox row per mentioned chat member so '
  'the Android Mentions tab has a producer. Never raises into the message insert.';

revoke all on function gaga_private.notify_message_mentions() from public, anon, authenticated;

drop trigger if exists trg_messages_mention_notifications on public.messages;
create trigger trg_messages_mention_notifications
  after insert on public.messages
  for each row execute function gaga_private.notify_message_mentions();

-- ---------------------------------------------------------------------------
-- Read helper
-- ---------------------------------------------------------------------------
-- The Android client reads the inbox through PostgREST, but a dedicated RPC
-- keeps the "mentions only" filter on the server and lets the tab page without
-- pulling the whole inbox. It is additive: the generic notifications feed is
-- untouched.
create or replace function public.gaga_mention_notifications(
  p_limit integer default 50
)
returns setof public.notifications
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  v_uid uuid := auth.uid();
begin
  if v_uid is null or not gaga_private.session_active() then
    raise exception 'Sign in required' using errcode = '42501';
  end if;

  return query
    select n.*
      from public.notifications n
     where n.user_id = v_uid
       and (
         n.data ->> 'type' in ('mention', 'chat_mention', 'circle_mention')
         or n.data ->> 'mention' = 'true'
         or n.data ->> 'is_mention' = 'true'
       )
     order by n.created_at desc
     limit least(greatest(coalesce(p_limit, 50), 1), 200);
end $$;

revoke all on function public.gaga_mention_notifications(integer) from public, anon;
grant execute on function public.gaga_mention_notifications(integer) to authenticated;

comment on function public.gaga_mention_notifications(integer) is
  'Returns the signed-in user''s mention notifications, newest first. Mirrors '
  'NotificationCategory.MENTIONS so the tab and the server agree.';
