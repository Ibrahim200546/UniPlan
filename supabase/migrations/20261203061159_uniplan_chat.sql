-- Chat tables are never exposed via the Data API. The single authenticated
-- invoker endpoint delegates to a private, explicitly authorized operation.
begin;
create schema uniplan_chat_private;
revoke all on schema uniplan_chat_private from public, anon, authenticated;
grant usage on schema uniplan_chat_private to authenticated;

create table uniplan_chat_private.profiles (
    uid uuid primary key references auth.users on delete cascade,
    public_id uuid unique not null default gen_random_uuid(),
    display_name text not null check (char_length(display_name) between 1 and 80),
    study_group text not null default '' check (char_length(study_group)<=60),
    listed boolean not null default false
);
create table uniplan_chat_private.rooms (
    id uuid primary key default gen_random_uuid(),
    owner_uid uuid references uniplan_chat_private.profiles(uid) on delete cascade,
    first_uid uuid references uniplan_chat_private.profiles(uid) on delete cascade,
    second_uid uuid references uniplan_chat_private.profiles(uid) on delete cascade,
    name text check (char_length(name) between 1 and 80),
    listed boolean not null default false,
    touched_at timestamptz not null default now(),
    constraint room_kind check (
        (owner_uid is not null and first_uid is null and second_uid is null and name is not null)
        or (owner_uid is null and first_uid is not null and second_uid is not null and first_uid < second_uid and name is null and not listed)
    ),
    unique(first_uid, second_uid)
);
create table uniplan_chat_private.members (
    room_id uuid not null references uniplan_chat_private.rooms on delete cascade,
    uid uuid not null references uniplan_chat_private.profiles on delete cascade,
    joined_after bigint not null default 0,
    primary key(room_id,uid)
);
create table uniplan_chat_private.removed_members (
    room_id uuid not null references uniplan_chat_private.rooms on delete cascade,
    uid uuid not null references uniplan_chat_private.profiles on delete cascade,
    primary key(room_id,uid)
);
create index members_for_user on uniplan_chat_private.members(uid,room_id);
create table uniplan_chat_private.messages (
    sequence bigint generated always as identity primary key,
    room_id uuid not null references uniplan_chat_private.rooms on delete cascade,
    sender_uid uuid references uniplan_chat_private.profiles on delete set null,
    body text not null check (char_length(body) between 1 and 2000),
    created_at timestamptz not null default now()
);
create index messages_by_room on uniplan_chat_private.messages(room_id,sequence desc);
create index messages_for_sender on uniplan_chat_private.messages(sender_uid,created_at desc);
alter table uniplan_chat_private.profiles enable row level security;
alter table uniplan_chat_private.rooms enable row level security;
alter table uniplan_chat_private.members enable row level security;
alter table uniplan_chat_private.messages enable row level security;
alter table uniplan_chat_private.removed_members enable row level security;
revoke all on all tables in schema uniplan_chat_private from public, anon, authenticated;
revoke all on all sequences in schema uniplan_chat_private from public, anon, authenticated;

create function uniplan_chat_private.dispatch(op text, input jsonb)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare
    actor uuid := auth.uid();
    room_key uuid;
    person_key uuid;
    peer uuid;
    room_row uniplan_chat_private.rooms%rowtype;
    named text;
    study_group_name text;
    query_text text;
    message_text text;
    listed_flag boolean;
    recent_cutoff bigint;
    prior_to bigint;
    material jsonb;
    self_profile jsonb;
begin
    if actor is null or not exists(select 1 from auth.users where id=actor) then
        raise exception using errcode='42501', message='Authentication required';
    end if;
    if input is null or jsonb_typeof(input)<>'object' or octet_length(input::text)>16384 then
        raise exception using errcode='22023', message='Invalid chat request';
    end if;
    if op='profile' then
        named := btrim(input->>'name', E' \n\r\t');
        listed_flag := (input->>'listed')::boolean;
        study_group_name := coalesce(btrim(input->>'studyGroup', E' \n\r\t'),'');
        if named is null or char_length(named) not between 1 and 80 or listed_flag is null
           or named ~ '[[:cntrl:]]' or study_group_name ~ '[[:cntrl:]]' or char_length(study_group_name)>60 then
            raise exception using errcode='22023', message='Invalid chat profile';
        end if;
        insert into uniplan_chat_private.profiles(uid,display_name,listed,study_group) values(actor,named,listed_flag,study_group_name)
        on conflict(uid) do update set display_name=excluded.display_name, listed=excluded.listed, study_group=excluded.study_group;
        return jsonb_build_object('ok',true);
    elsif op='list' then
        select jsonb_build_object('name',p.display_name,'id',p.public_id,'listed',p.listed,'studyGroup',p.study_group)
          into self_profile from uniplan_chat_private.profiles p where p.uid=actor;
        select coalesce(jsonb_agg(jsonb_build_object('id',found.id,'name',found.title) order by found.modified desc,found.id),'[]'::jsonb)
        into material from (
            select r.id,coalesce(r.name,p.display_name) as title,r.touched_at as modified
              from uniplan_chat_private.rooms r join uniplan_chat_private.members m on m.room_id=r.id and m.uid=actor
              left join uniplan_chat_private.profiles p on p.uid=case when r.first_uid=actor then r.second_uid else r.first_uid end
              order by r.touched_at desc,r.id limit 100
        ) found;
        return jsonb_build_object('ok',true,'profile',self_profile,'rooms',material);
    end if;

    if op='search' then
        query_text := lower(btrim(input->>'query'));
        if query_text is null or char_length(query_text) not between 2 and 80 then
            raise exception using errcode='22023', message='Search query is too short or too long';
        end if;
        select coalesce(jsonb_agg(jsonb_build_object('id',found.id,'name',found.name,'type',found.kind,'studyGroup',found.study_group)
            order by found.exact_match desc,found.name,found.id),'[]'::jsonb) into material from (
            select p.public_id as id,p.display_name as name,'person' as kind,p.public_id::text=query_text as exact_match,p.study_group
            from uniplan_chat_private.profiles p where p.uid<>actor and p.listed
                and (p.public_id::text=query_text or strpos(lower(p.display_name),query_text)>0 or strpos(lower(p.study_group),query_text)>0)
            union all
            select r.id,r.name,'group',r.id::text=query_text,''::text from uniplan_chat_private.rooms r where r.owner_uid is not null and r.listed
                and (r.id::text=query_text or strpos(lower(r.name),query_text)>0)
            order by exact_match desc,name,id limit 30
        ) found;
        return jsonb_build_object('ok',true,'results',material);
    end if;
    if not exists(select 1 from uniplan_chat_private.profiles where uid=actor) then
        raise exception using errcode='42501', message='Create a chat profile first';
    end if;

    if op='group' then
        named := btrim(input->>'name', E' \n\r\t');
        listed_flag := (input->>'listed')::boolean;
        if named is null or char_length(named) not between 1 and 80 or listed_flag is null
           or named ~ '[[:cntrl:]]' then raise exception using errcode='22023', message='Invalid group'; end if;
        perform 1 from uniplan_chat_private.profiles where uid=actor for update;
        if (select count(*) from uniplan_chat_private.rooms where owner_uid=actor)>=30 then
            raise exception using errcode='22023', message='Group limit reached';
        end if;
        insert into uniplan_chat_private.rooms(owner_uid,name,listed) values(actor,named,listed_flag) returning id into room_key;
        insert into uniplan_chat_private.members(room_id,uid) values(room_key,actor);
        return jsonb_build_object('ok',true,'id',room_key);
    elsif op='direct' then
        person_key := (input->>'id')::uuid;
        select uid into peer from uniplan_chat_private.profiles where public_id=person_key and uid<>actor and listed;
        if peer is null then raise exception using errcode='42501', message='Contact unavailable'; end if;
        insert into uniplan_chat_private.rooms(first_uid,second_uid) values(least(actor,peer),greatest(actor,peer))
        on conflict(first_uid,second_uid) do nothing returning id into room_key;
        if room_key is null then
            select id into room_key from uniplan_chat_private.rooms where first_uid=least(actor,peer) and second_uid=greatest(actor,peer);
        end if;
        insert into uniplan_chat_private.members(room_id,uid) values(room_key,actor),(room_key,peer) on conflict do nothing;
        return jsonb_build_object('ok',true,'id',room_key);
    end if;

    room_key := (input->>'id')::uuid;
    -- Mutations of a room serialize with messages and membership changes.
    if op in ('join','invite','remove','leave','send') then
        select * into room_row from uniplan_chat_private.rooms where id=room_key for update;
    else
        select * into room_row from uniplan_chat_private.rooms where id=room_key for share;
    end if;
    if room_row.id is null then raise exception using errcode='42501', message='Conversation unavailable'; end if;
    if op='join' then
        if not room_row.listed or room_row.owner_uid is null
           or exists(select 1 from uniplan_chat_private.removed_members where room_id=room_key and uid=actor) then
            raise exception using errcode='42501', message='Conversation unavailable';
        end if;
        if (select count(*) from uniplan_chat_private.members where room_id=room_key)>=100 then
            raise exception using errcode='22023', message='Group is full';
        end if;
        select coalesce(max(sequence),0) into recent_cutoff from uniplan_chat_private.messages where room_id=room_key;
        insert into uniplan_chat_private.members(room_id,uid,joined_after) values(room_key,actor,recent_cutoff) on conflict do nothing;
        return jsonb_build_object('ok',true);
    end if;
    select joined_after into recent_cutoff from uniplan_chat_private.members where room_id=room_key and uid=actor;
    if not found then raise exception using errcode='42501', message='Conversation unavailable'; end if;

    case op
    when 'room' then
        if room_row.owner_uid=actor then
            select coalesce(jsonb_agg(jsonb_build_object('id',p.public_id,'name',p.display_name) order by p.display_name,p.public_id),'[]'::jsonb)
            into material from uniplan_chat_private.members m join uniplan_chat_private.profiles p on p.uid=m.uid
              where m.room_id=room_key and m.uid<>actor;
        else material:='[]'::jsonb;
        end if;
        return jsonb_build_object('ok',true,'group',room_row.owner_uid is not null,'owner',coalesce(room_row.owner_uid=actor,false),'members',material);
    when 'invite','remove' then
        if room_row.owner_uid is distinct from actor then
            raise exception using errcode='42501', message='Only the group owner can manage members';
        end if;
        person_key := (input->>'person')::uuid;
        select uid into peer from uniplan_chat_private.profiles
          where public_id=person_key and uid<>actor and (op='remove' or listed);
        if peer is null then raise exception using errcode='42501', message='Contact unavailable'; end if;
        if op='remove' then
            delete from uniplan_chat_private.members where room_id=room_key and uid=peer;
            if not found then raise exception using errcode='42501', message='Member unavailable'; end if;
            insert into uniplan_chat_private.removed_members(room_id,uid) values(room_key,peer) on conflict do nothing;
        else
            delete from uniplan_chat_private.removed_members where room_id=room_key and uid=peer;
            if (select count(*) from uniplan_chat_private.members where room_id=room_key)>=100 then
                raise exception using errcode='22023', message='Group is full';
            end if;
            select coalesce(max(sequence),0) into recent_cutoff from uniplan_chat_private.messages where room_id=room_key;
            insert into uniplan_chat_private.members(room_id,uid,joined_after) values(room_key,peer,recent_cutoff) on conflict do nothing;
        end if;
        return jsonb_build_object('ok',true);
    when 'leave' then
        if room_row.owner_uid is null or room_row.owner_uid=actor then
            raise exception using errcode='42501', message='Conversation cannot be left';
        end if;
        delete from uniplan_chat_private.members where room_id=room_key and uid=actor;
        return jsonb_build_object('ok',true);
    when 'send' then
        message_text := btrim(input->>'text', E' \n\r\t');
        if message_text is null or char_length(message_text) not between 1 and 2000 then
            raise exception using errcode='22023', message='Invalid message';
        end if;
        perform 1 from uniplan_chat_private.profiles where uid=actor for update;
        if (select count(*) from uniplan_chat_private.messages
              where sender_uid=actor and created_at>now()-interval '1 minute')>=30 then
            raise exception using errcode='22023', message='Message limit reached';
        end if;
        insert into uniplan_chat_private.messages(room_id,sender_uid,body) values(room_key,actor,message_text);
        update uniplan_chat_private.rooms set touched_at=now() where id=room_key;
        return jsonb_build_object('ok',true);
    when 'messages' then
        prior_to := coalesce((input->>'before')::bigint,0);
        select coalesce(jsonb_agg(jsonb_build_object('sequence',found.sequence,'text',found.body,'mine',coalesce(found.sender_uid=actor,false),
                      'sender',found.sender,'sentAt',found.created_at) order by found.sequence),'[]'::jsonb)
          into material from (
            select m.sequence,m.body,m.sender_uid,m.created_at,p.display_name as sender from uniplan_chat_private.messages m
            left join uniplan_chat_private.profiles p on p.uid=m.sender_uid
            where m.room_id=room_key and m.sequence>recent_cutoff and (prior_to=0 or m.sequence<prior_to)
            order by m.sequence desc limit 40
          ) found;
        return jsonb_build_object('ok',true,'messages',material);
    else
        raise exception using errcode='22023', message='Unknown chat operation';
    end case;
end;
$$;
revoke execute on function uniplan_chat_private.dispatch(text,jsonb) from public, anon, authenticated;
grant execute on function uniplan_chat_private.dispatch(text,jsonb) to authenticated;

create function public.uniplan_chat(op text, input jsonb)
returns jsonb language sql security invoker set search_path = ''
as $$ select uniplan_chat_private.dispatch(op,input) $$;
revoke execute on function public.uniplan_chat(text,jsonb) from public, anon, authenticated;
grant execute on function public.uniplan_chat(text,jsonb) to authenticated;
commit;
