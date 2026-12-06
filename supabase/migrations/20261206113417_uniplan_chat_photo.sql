-- Profile photos are private to the owner and current members of a shared
-- direct conversation where the owner has sent a message. Never exposed in directory search, URLs or push.
begin;

create table uniplan_chat_private.avatars (
    uid uuid primary key references uniplan_chat_private.profiles(uid) on delete cascade,
    jpeg bytea not null check (octet_length(jpeg) between 4 and 24576),
    changed_at timestamptz not null default now()
);
alter table uniplan_chat_private.avatars enable row level security;
revoke all on uniplan_chat_private.avatars from public, anon, authenticated;
create index messages_by_room_and_sender on uniplan_chat_private.messages(room_id,sender_uid)
    where sender_uid is not null;

create function uniplan_chat_private.photo_dispatch(photo_op text, room_id uuid, image text)
returns jsonb
language plpgsql security definer set search_path = ''
as $$
declare
    actor uuid := auth.uid();
    target uuid := actor;
    photo bytea;
begin
    if actor is null or not exists (select 1 from auth.users where id=actor) then
        raise exception using errcode='42501', message='Authentication required';
    end if;
    if photo_op='peer' and room_id is not null and image is null then
        -- The same room lock serializes this check with membership mutations.
        select case when r.first_uid=actor then r.second_uid else r.first_uid end into target
          from uniplan_chat_private.rooms r
         where r.id=room_id and r.owner_uid is null
           and actor in (r.first_uid,r.second_uid)
         for share;
        if not found or not exists (
            select 1 from uniplan_chat_private.members m
             where m.room_id=photo_dispatch.room_id and m.uid=actor
        ) or not exists (
            select 1 from uniplan_chat_private.members m
             where m.room_id=photo_dispatch.room_id and m.uid=target
        ) or not exists (
            -- Creating a direct conversation with a listed profile alone must not reveal its photo.
            select 1 from uniplan_chat_private.messages m
             where m.room_id=photo_dispatch.room_id and m.sender_uid=target
        ) then
            -- No distinguishable existence information for other rooms.
            return jsonb_build_object('ok',true,'image',null);
        end if;
    elsif photo_op='set' and room_id is null then
        perform 1 from uniplan_chat_private.profiles p where p.uid=actor for update;
        if not found then raise exception using errcode='42501', message='Create a chat profile first'; end if;
        if image is null then
            delete from uniplan_chat_private.avatars a where a.uid=actor;
            return jsonb_build_object('ok',true);
        end if;
        if octet_length(image) not between 8 and 32768 or length(image) % 4 <> 0
           or image !~ '^[A-Za-z0-9+/]+={0,2}$' then
            raise exception using errcode='22023', message='Invalid avatar';
        end if;
        photo := decode(image,'base64');
        if octet_length(photo) not between 4 and 24576
           or substring(photo from 1 for 2) <> decode('ffd8','hex')
           or substring(photo from octet_length(photo)-1 for 2) <> decode('ffd9','hex') then
            raise exception using errcode='22023', message='Invalid avatar';
        end if;
        if exists (select 1 from uniplan_chat_private.avatars a
                   where a.uid=actor and a.changed_at>now()-interval '2 seconds') then
            raise exception using errcode='22023', message='Wait before replacing avatar';
        end if;
        insert into uniplan_chat_private.avatars(uid,jpeg) values (actor,photo)
        on conflict (uid) do update set jpeg=excluded.jpeg, changed_at=now();
        return jsonb_build_object('ok',true);
    elsif photo_op is distinct from 'self' or room_id is not null or image is not null then
        raise exception using errcode='22023', message='Invalid photo request';
    end if;
    select a.jpeg into photo from uniplan_chat_private.avatars a where a.uid=target;
    return jsonb_build_object('ok',true,'image',replace(encode(photo,'base64'), E'\n', ''));
end;
$$;

revoke all on function uniplan_chat_private.photo_dispatch(text,uuid,text) from public, anon, authenticated;
grant execute on function uniplan_chat_private.photo_dispatch(text,uuid,text) to authenticated;
create function public.uniplan_chat_photo(photo_op text, room_id uuid default null, image text default null)
returns jsonb language sql security invoker set search_path = ''
as $$ select uniplan_chat_private.photo_dispatch(photo_op,room_id,image) $$;
revoke all on function public.uniplan_chat_photo(text,uuid,text) from public, anon, authenticated;
grant execute on function public.uniplan_chat_photo(text,uuid,text) to authenticated;
commit;
