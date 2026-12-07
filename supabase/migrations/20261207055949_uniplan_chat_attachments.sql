-- Attachments are immutable chat messages. Binaries live in a private bucket;
-- structured imports contain only the agreed timetable fields.
begin;

insert into storage.buckets(id,name,public,file_size_limit,allowed_mime_types)
values ('uniplan-chat-attachments','uniplan-chat-attachments',false,20971520,array['application/octet-stream']);

create table uniplan_chat_private.file_reservations (
    path text primary key,
    room_id uuid not null,
    sender_uid uuid not null,
    name text not null,
    size_bytes integer not null check (size_bytes between 1 and 20971520),
    created_at timestamptz not null default now(),
    attached_at timestamptz
);
create index uniplan_file_reservations_sender on uniplan_chat_private.file_reservations(sender_uid);

create table uniplan_chat_private.attachments (
    sequence bigint primary key references uniplan_chat_private.messages on delete cascade,
    kind text not null,
    path text unique references uniplan_chat_private.file_reservations(path),
    rows jsonb,
    check ((kind='file' and path is not null and rows is null)
        or (kind in ('schedule','exams') and path is null and rows is not null))
);
alter table uniplan_chat_private.file_reservations enable row level security;
alter table uniplan_chat_private.attachments enable row level security;
revoke all on uniplan_chat_private.file_reservations,uniplan_chat_private.attachments from public,anon,authenticated;

-- Storage authorization is evaluated for each request using the live room
-- membership and its history floor. Even participants cannot mint signed URLs.
create function uniplan_chat_private.attachment_storage_allowed(object_path text, access_type text)
returns boolean language plpgsql security definer set search_path = '' as $$
declare
    actor uuid := auth.uid();
    f uniplan_chat_private.file_reservations%rowtype;
begin
    if actor is null then return false; end if;
    if access_type in ('upload','remove') then
        select * into f from uniplan_chat_private.file_reservations r
          where r.path=object_path and r.sender_uid=actor and r.attached_at is null for share;
        if not found then return false; end if;
        if access_type='remove' then return true; end if;
        return f.created_at>now()-interval '1 hour'
          and exists (select 1 from uniplan_chat_private.members m where m.room_id=f.room_id and m.uid=actor);
    elsif access_type='read' then
        return exists (
            select 1 from uniplan_chat_private.attachments a
            join uniplan_chat_private.messages msg on msg.sequence=a.sequence
            join uniplan_chat_private.members m
              on m.room_id=msg.room_id and m.uid=actor and msg.sequence>m.joined_after
            where a.path=object_path
        );
    end if;
    return false;
end;
$$;
revoke all on function uniplan_chat_private.attachment_storage_allowed(text,text) from public,anon,authenticated;
grant execute on function uniplan_chat_private.attachment_storage_allowed(text,text) to authenticated;

create policy uniplan_chat_upload_reserved on storage.objects for insert to authenticated
with check (bucket_id='uniplan-chat-attachments'
    and storage.allow_only_operation('storage.object.upload')
    and uniplan_chat_private.attachment_storage_allowed(name,'upload'));
create policy uniplan_chat_read_sent on storage.objects for select to authenticated
using (bucket_id='uniplan-chat-attachments'
    and storage.allow_any_operation(array['storage.object.get_authenticated','object.get_authenticated_info','object.head_authenticated_info'])
    and uniplan_chat_private.attachment_storage_allowed(name,'read'));
create policy uniplan_chat_select_unsent_for_delete on storage.objects for select to authenticated
using (bucket_id='uniplan-chat-attachments'
    and storage.allow_only_operation('storage.object.delete')
    and uniplan_chat_private.attachment_storage_allowed(name,'remove'));
create policy uniplan_chat_delete_unsent on storage.objects for delete to authenticated
using (bucket_id='uniplan-chat-attachments'
    and storage.allow_only_operation('storage.object.delete')
    and uniplan_chat_private.attachment_storage_allowed(name,'remove'));

create function uniplan_chat_private.validate_attachment_rows(k text, data_rows jsonb)
returns boolean language plpgsql immutable set search_path = '' as $$
declare item jsonb; field text; limit_chars integer;
begin
    if jsonb_typeof(data_rows) is distinct from 'array' or octet_length(data_rows::text)>184320 then return false; end if;
    if jsonb_array_length(data_rows) not between 1 and 250 then return false; end if;
    for item in select value from jsonb_array_elements(data_rows) loop
        if jsonb_typeof(item)<>'object' then return false; end if;
        if k='schedule' then
            if not (item ?& array['day','number','start','end','subject','type','teacher','room'])
                  or (item - array['day','number','start','end','subject','type','teacher','room'])<>'{}'::jsonb then return false; end if;
            foreach field in array array['day','number','start','end'] loop
                if jsonb_typeof(item->field)<>'number' or (item->>field) !~ '^[0-9]{1,4}$' then return false; end if;
            end loop;
            if (item->>'day')::integer not between 1 and 7 or (item->>'number')::integer not between 0 and 99
                or (item->>'start')::integer not between 0 and 1439 or (item->>'end')::integer not between 1 and 1440
                or (item->>'end')::integer<=(item->>'start')::integer then return false; end if;
        elsif k='exams' then
            if not (item ?& array['start','title','room']) or (item - array['start','title','room'])<>'{}'::jsonb
                or jsonb_typeof(item->'start')<>'number' or (item->>'start') !~ '^[0-9]{1,10}$' then return false; end if;
            -- Android's exam editor only accepts ordinary civil dates.
            if (item->>'start')::bigint not between 946684800 and 4133980799 then return false; end if;
        else return false;
        end if;
        foreach field in array (case when k='schedule' then array['subject','type','teacher','room'] else array['title','room'] end) loop
            limit_chars := case when field='type' then 70 else 180 end;
            if jsonb_typeof(item->field)<>'string' or char_length(item->>field)>limit_chars or (item->>field) ~ '[[:cntrl:]]'
                or (field in ('title','subject') and btrim(item->>field)='') then return false; end if;
        end loop;
    end loop;
    return true;
end;
$$;
revoke all on function uniplan_chat_private.validate_attachment_rows(text,jsonb) from public,anon,authenticated;

create function uniplan_chat_private.share_dispatch(op text, input jsonb)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare
    actor uuid := auth.uid();
    room_key uuid;
    recent_cutoff bigint;
    k text;
    filename text;
    nbytes integer;
    data_rows jsonb;
    obj_path text;
    seq bigint;
    material jsonb;
    f uniplan_chat_private.file_reservations%rowtype;
begin
    if actor is null or not exists(select 1 from auth.users where id=actor) then
        raise exception using errcode='42501', message='Authentication required';
    end if;
    if jsonb_typeof(input) is distinct from 'object' or octet_length(input::text)>185344
       or op is null or op not in ('messages','send_data','get_data','reserve_file','send_file','cancel_file') then
        raise exception using errcode='22023', message='Invalid attachment request';
    end if;
    room_key := (input->>'id')::uuid;
    if op in ('send_data','send_file','reserve_file','cancel_file') then
        perform 1 from uniplan_chat_private.rooms r where r.id=room_key for update;
    else
        perform 1 from uniplan_chat_private.rooms r where r.id=room_key for share;
    end if;
    select m.joined_after into recent_cutoff from uniplan_chat_private.members m where m.room_id=room_key and m.uid=actor;
    if not found then raise exception using errcode='42501', message='Conversation unavailable'; end if;

    if op='messages' then
        -- Delegate pagination, cutoffs and compatibility fields to the existing chat implementation.
        material := uniplan_chat_private.dispatch('messages',jsonb_build_object('id',room_key,'before',input->>'before'));
        select coalesce(jsonb_agg(
            case when a.kind='file' then msg.value || jsonb_build_object('attachment',
                jsonb_build_object('kind','file','path',a.path,'name',r.name,'size',r.size_bytes))
            when a.kind is not null then msg.value || jsonb_build_object('attachment',jsonb_build_object('kind',a.kind))
            else msg.value end order by msg.ordinality),'[]'::jsonb) into material
        from jsonb_array_elements(material->'messages') with ordinality msg
        left join uniplan_chat_private.attachments a on a.sequence=(msg.value->>'sequence')::bigint
        left join uniplan_chat_private.file_reservations r on r.path=a.path;
        return jsonb_build_object('ok',true,'messages',material);
    elsif op='get_data' then
        seq := (input->>'sequence')::bigint;
        select a.kind,a.rows into k,data_rows from uniplan_chat_private.attachments a
        join uniplan_chat_private.messages msg on msg.sequence=a.sequence
        where a.sequence=seq and msg.room_id=room_key and msg.sequence>recent_cutoff and a.kind in ('schedule','exams');
        if not found then raise exception using errcode='42501', message='Attachment unavailable'; end if;
        return jsonb_build_object('ok',true,'kind',k,'rows',data_rows);
    end if;

    -- Same per-sender serialization as ordinary messages, even across rooms.
    perform 1 from uniplan_chat_private.profiles p where p.uid=actor for update;
    if op='reserve_file' then
        filename := btrim(input->>'name');
        if jsonb_typeof(input->'name') is distinct from 'string' or char_length(filename) not between 1 and 180
           or filename in ('.','..') or filename ~ '[[:cntrl:]]' or strpos(filename,'/')>0 or strpos(filename,chr(92))>0
           or jsonb_typeof(input->'size') is distinct from 'number' or (input->>'size') !~ '^[0-9]{1,8}$' then
            raise exception using errcode='22023', message='Invalid file';
        end if;
        nbytes := (input->>'size')::integer;
        if nbytes not between 1 and 20971520 then raise exception using errcode='22023', message='File size limit reached'; end if;
        -- Reap only stale rows with no Storage object. Never delete object metadata via SQL.
        delete from uniplan_chat_private.file_reservations r
          where r.sender_uid=actor and r.attached_at is null and r.created_at<=now()-interval '1 hour'
            and not exists (select 1 from storage.objects o where o.bucket_id='uniplan-chat-attachments' and o.name=r.path);
        if (select count(*) from uniplan_chat_private.file_reservations r where r.sender_uid=actor and r.created_at>now()-interval '1 minute')>=5
            or (select count(*) from uniplan_chat_private.file_reservations r where r.sender_uid=actor)>=500
            or (select coalesce(sum(case when r.attached_at is null then 20971520 else r.size_bytes end),0)
                from uniplan_chat_private.file_reservations r where r.sender_uid=actor)+20971520>209715200 then
            raise exception using errcode='22023', message='Attachment quota reached';
        end if;
        obj_path := room_key::text||'/'||gen_random_uuid()::text||'/'||gen_random_uuid()::text;
        insert into uniplan_chat_private.file_reservations(path,room_id,sender_uid,name,size_bytes)
        values(obj_path,room_key,actor,filename,nbytes);
        return jsonb_build_object('ok',true,'path',obj_path);
    elsif op in ('send_file','cancel_file') then
        obj_path := input->>'path';
        select * into f from uniplan_chat_private.file_reservations r
            where r.path=obj_path and r.room_id=room_key and r.sender_uid=actor for update;
        if not found then raise exception using errcode='42501', message='Attachment unavailable'; end if;
        if op='cancel_file' then
            delete from uniplan_chat_private.file_reservations r where r.path=obj_path and r.attached_at is null
              and not exists (select 1 from storage.objects o where o.bucket_id='uniplan-chat-attachments' and o.name=r.path);
            return jsonb_build_object('ok',true);
        end if;
        if f.attached_at is not null then return jsonb_build_object('ok',true); end if;
        if f.created_at<=now()-interval '1 hour' or not exists (
            select 1 from storage.objects o where o.bucket_id='uniplan-chat-attachments' and o.name=obj_path
              and o.owner_id=actor::text and o.metadata->>'size'=f.size_bytes::text
              and o.metadata->>'mimetype'='application/octet-stream'
        ) then raise exception using errcode='22023', message='Upload incomplete'; end if;
        k := 'file';
    else
        k := input->>'kind';
        data_rows := input->'rows';
        if k is null or not uniplan_chat_private.validate_attachment_rows(k,data_rows) then
            raise exception using errcode='22023', message='Invalid shared data';
        end if;
    end if;

    if (select count(*) from uniplan_chat_private.messages msg where msg.sender_uid=actor and msg.created_at>now()-interval '1 minute')>=30
       or (select count(*) from uniplan_chat_private.messages msg join uniplan_chat_private.attachments a on a.sequence=msg.sequence
           where msg.sender_uid=actor and msg.created_at>now()-interval '1 day')>=60 then
        raise exception using errcode='22023', message='Attachment limit reached';
    end if;
    insert into uniplan_chat_private.messages(room_id,sender_uid,body) values(room_key,actor,
        case k when 'file' then '📎 '||f.name when 'schedule' then '📎 Расписание / Кесте' else '📎 Экзамены / Емтихандар' end)
        returning sequence into seq;
    insert into uniplan_chat_private.attachments(sequence,kind,path,rows) values (seq,k,obj_path,data_rows);
    if k='file' then update uniplan_chat_private.file_reservations r set attached_at=now() where r.path=obj_path; end if;
    update uniplan_chat_private.rooms r set touched_at=now() where r.id=room_key;
    return jsonb_build_object('ok',true);
end;
$$;
revoke all on function uniplan_chat_private.share_dispatch(text,jsonb) from public,anon,authenticated;
grant execute on function uniplan_chat_private.share_dispatch(text,jsonb) to authenticated;

create function public.uniplan_chat_share(op text,input jsonb)
returns jsonb language sql security invoker set search_path = ''
as $$ select uniplan_chat_private.share_dispatch(op,input) $$;
revoke all on function public.uniplan_chat_share(text,jsonb) from public,anon,authenticated;
grant execute on function public.uniplan_chat_share(text,jsonb) to authenticated;
commit;
