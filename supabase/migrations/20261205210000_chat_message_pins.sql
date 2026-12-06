-- Shared, conversation-level message pins. This is distinct from:
-- 1) chat_user_settings.pinned (per-user inbox ordering), and
-- 2) saved_messages (per-user bookmarks).
--
-- All reads and writes go through narrow authenticated RPCs. Direct table
-- privileges are revoked so clients cannot forge pin actors or cross-chat links.

create table if not exists public.chat_pinned_messages (
  chat_id text not null references public.chats(id) on delete cascade,
  message_id uuid not null references public.messages(id) on delete cascade,
  pinned_by uuid not null references auth.users(id) on delete cascade,
  pinned_at timestamptz not null default timezone('utc', now()),
  primary key (chat_id, message_id)
);

create index if not exists idx_chat_pinned_messages_chat_time
  on public.chat_pinned_messages(chat_id, pinned_at desc);

alter table public.chat_pinned_messages enable row level security;
revoke all on table public.chat_pinned_messages from public, anon, authenticated;

create or replace function public.gaga_pin_message(p_chat_id text, p_message_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_user uuid := auth.uid();
begin
  if v_user is null or not gaga_private.session_active() then
    raise exception 'Active session required' using errcode='42501';
  end if;

  if not exists (
    select 1 from public.chats c
    where c.id = p_chat_id
      and v_user::text = any(coalesce(c.participants, '{}'::text[]))
  ) then
    raise exception 'Chat unavailable' using errcode='42501';
  end if;

  if not exists (
    select 1 from public.messages m
    where m.id = p_message_id
      and m.chat_id = p_chat_id
      and coalesce(m.destroyed, false) = false
  ) then
    raise exception 'Message unavailable' using errcode='22023';
  end if;

  insert into public.chat_pinned_messages(chat_id, message_id, pinned_by)
  values (p_chat_id, p_message_id, v_user)
  on conflict (chat_id, message_id) do nothing;
end
$$;

create or replace function public.gaga_unpin_message(p_chat_id text, p_message_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_user uuid := auth.uid();
begin
  if v_user is null or not gaga_private.session_active() then
    raise exception 'Active session required' using errcode='42501';
  end if;

  if not exists (
    select 1 from public.chats c
    where c.id = p_chat_id
      and v_user::text = any(coalesce(c.participants, '{}'::text[]))
  ) then
    raise exception 'Chat unavailable' using errcode='42501';
  end if;

  delete from public.chat_pinned_messages
  where chat_id = p_chat_id and message_id = p_message_id;
end
$$;

create or replace function public.gaga_list_pinned_messages(p_chat_id text)
returns table(message_id uuid, pinned_by uuid, pinned_at timestamptz)
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  v_user uuid := auth.uid();
begin
  if v_user is null or not gaga_private.session_active() then
    raise exception 'Active session required' using errcode='42501';
  end if;

  if not exists (
    select 1 from public.chats c
    where c.id = p_chat_id
      and v_user::text = any(coalesce(c.participants, '{}'::text[]))
  ) then
    raise exception 'Chat unavailable' using errcode='42501';
  end if;

  return query
  select p.message_id, p.pinned_by, p.pinned_at
  from public.chat_pinned_messages p
  join public.messages m on m.id = p.message_id and m.chat_id = p.chat_id
  where p.chat_id = p_chat_id
    and coalesce(m.destroyed, false) = false
  order by p.pinned_at desc, p.message_id;
end
$$;

revoke all on function public.gaga_pin_message(text, uuid) from public, anon;
revoke all on function public.gaga_unpin_message(text, uuid) from public, anon;
revoke all on function public.gaga_list_pinned_messages(text) from public, anon;
grant execute on function public.gaga_pin_message(text, uuid) to authenticated;
grant execute on function public.gaga_unpin_message(text, uuid) to authenticated;
grant execute on function public.gaga_list_pinned_messages(text) to authenticated;

-- Keep destroyed/expired message pins from reappearing if the message is later
-- restored by an administrative repair. Physical deletes cascade via the FK.
create or replace function gaga_private.remove_destroyed_message_pin()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  if coalesce(new.destroyed, false) = true then
    delete from public.chat_pinned_messages where message_id = new.id;
  end if;
  return new;
end
$$;

drop trigger if exists gaga_remove_destroyed_message_pin on public.messages;
create trigger gaga_remove_destroyed_message_pin
after update of destroyed on public.messages
for each row
when (new.destroyed is true)
execute function gaga_private.remove_destroyed_message_pin();
