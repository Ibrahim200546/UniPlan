-- Firebase delivery is opt-in, private, asynchronous, and independent of chat sends.
begin;
create table uniplan_chat_private.push_devices (
    id uuid primary key default gen_random_uuid(),
    uid uuid not null references auth.users(id) on delete cascade,
    session_id uuid not null references auth.sessions(id) on delete cascade,
    installation_id uuid not null,
    token text not null unique check (char_length(token) between 20 and 4096),
    updated_at timestamptz not null default now(),
    unique (uid,installation_id)
);
create index push_device_sessions on uniplan_chat_private.push_devices(session_id);
create table uniplan_chat_private.push_outbox (
    id uuid primary key default gen_random_uuid(),
    message_sequence bigint not null references uniplan_chat_private.messages(sequence) on delete cascade,
    device_id uuid not null references uniplan_chat_private.push_devices(id) on delete cascade,
    expires_at timestamptz not null default (now()+interval '1 hour'),
    available_at timestamptz not null default now(),
    attempts integer not null default 0,
    lease_id uuid,
    unique (message_sequence,device_id)
);
create index push_ready on uniplan_chat_private.push_outbox(available_at);
create index push_expiry on uniplan_chat_private.push_outbox(expires_at);
create index push_outbox_device on uniplan_chat_private.push_outbox(device_id);
alter table uniplan_chat_private.push_devices enable row level security;
alter table uniplan_chat_private.push_outbox enable row level security;
revoke all on uniplan_chat_private.push_devices, uniplan_chat_private.push_outbox
    from public,anon,authenticated,service_role;

create function uniplan_chat_private.push_device(op text,input jsonb)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare
    actor uuid := auth.uid();
    claims jsonb := nullif(current_setting('request.jwt.claims',true),'')::jsonb;
    current_session uuid := (claims->>'session_id')::uuid;
    installation uuid;
    registration text;
    endpoint uuid;
begin
    if actor is null or not exists(select 1 from auth.users where id=actor)
       or coalesce(claims->>'is_anonymous','false')='true'
       or not exists(select 1 from auth.sessions s where s.id=current_session and s.user_id=actor
                     and (s.not_after is null or s.not_after>now()))
    then raise exception using errcode='42501',message='Authentication required'; end if;
    if input is null or jsonb_typeof(input)<>'object' or octet_length(input::text)>6400 then
        raise exception using errcode='22023',message='Invalid notification registration';
    end if;
    installation := (input->>'installationId')::uuid;
    if installation is null then raise exception using errcode='22023',message='Installation required'; end if;
    -- Low-frequency registration operations serialize ownership changes across accounts.
    perform pg_advisory_xact_lock(113208716, 8391);
    if op='push_unregister' then
        delete from uniplan_chat_private.push_devices where uid=actor and installation_id=installation and session_id=current_session;
        return jsonb_build_object('ok',true);
    elsif op<>'push_register' or op is null then
        raise exception using errcode='22023',message='Unknown notification operation';
    end if;
    registration := input->>'token';
    if registration is null or char_length(registration) not between 20 and 4096
       or registration !~ '^[!-~]+$' then
        raise exception using errcode='22023',message='Invalid notification registration';
    end if;
    -- An FCM token belongs to one active account/installation. A replacement or logout
    -- invalidates its opaque endpoint id and cascades old queued jobs.
    delete from uniplan_chat_private.push_devices d
      where (d.token=registration or (d.uid=actor and d.installation_id=installation))
        and (d.uid,d.session_id,d.installation_id,d.token) is distinct from (actor,current_session,installation,registration);
    insert into uniplan_chat_private.push_devices as d(uid,session_id,installation_id,token)
      values(actor,current_session,installation,registration)
      on conflict (uid,installation_id) do update set updated_at=now()
      returning d.id into endpoint;
    delete from uniplan_chat_private.push_devices
      where id in (select d.id from uniplan_chat_private.push_devices d where d.uid=actor and d.id<>endpoint
                   order by d.updated_at desc,d.id offset 4);
    return jsonb_build_object('ok',true,'endpointId',endpoint);
end;
$$;
revoke execute on function uniplan_chat_private.push_device(text,jsonb) from public,anon,authenticated;
grant execute on function uniplan_chat_private.push_device(text,jsonb) to authenticated;

create or replace function public.uniplan_chat(op text,input jsonb)
returns jsonb language sql security invoker set search_path = ''
as $$
    select case when op in ('push_register','push_unregister')
        then uniplan_chat_private.push_device(op,input)
        else uniplan_chat_private.dispatch(op,input) end
$$;
revoke execute on function public.uniplan_chat(text,jsonb) from public,anon,authenticated;
grant execute on function public.uniplan_chat(text,jsonb) to authenticated;

create function uniplan_chat_private.queue_push()
returns trigger language plpgsql security definer set search_path = '' as $$
begin
    -- Snapshot who was eligible at send time; re-evaluate at delivery time too.
    if new.sender_uid is not null then
        insert into uniplan_chat_private.push_outbox(message_sequence,device_id)
            select new.sequence,d.id from uniplan_chat_private.members m
            join uniplan_chat_private.push_devices d on d.uid=m.uid
            where m.room_id=new.room_id and m.uid<>new.sender_uid and
                  m.joined_after<new.sequence and d.updated_at>now()-interval '90 days'
            for key share of d;
    end if;
    return null;
end;
$$;
revoke execute on function uniplan_chat_private.queue_push() from public,anon,authenticated;
create trigger enqueue_chat_push after insert on uniplan_chat_private.messages
    for each row execute function uniplan_chat_private.queue_push();

create function uniplan_chat_private.push_claim()
returns table(id uuid,lease_id uuid) language plpgsql security definer set search_path = '' as $$
begin
    delete from uniplan_chat_private.push_outbox q where q.id in (
        select old.id from uniplan_chat_private.push_outbox old
        where old.expires_at<=now() or (old.attempts>=8 and old.available_at<=now())
        order by old.expires_at limit 500 for update skip locked);
    return query
    with candidates as (
        select j.id from uniplan_chat_private.push_outbox j
        where j.available_at<=now() and j.expires_at>now() and j.attempts<8
        order by j.available_at,j.id limit 25 for update skip locked
    )
    update uniplan_chat_private.push_outbox q
       set attempts=q.attempts+1,available_at=now()+interval '2 minutes',lease_id=gen_random_uuid()
       from candidates c where q.id=c.id
       returning q.id,q.lease_id;
end;
$$;

create function uniplan_chat_private.push_payload(job uuid,lease uuid)
returns table(token text,endpoint_id uuid) language sql security definer set search_path = '' as $$
    select d.token,d.id from uniplan_chat_private.push_outbox q
    join uniplan_chat_private.push_devices d on d.id=q.device_id
    join auth.sessions session_row on session_row.id=d.session_id and session_row.user_id=d.uid
    join uniplan_chat_private.messages msg on msg.sequence=q.message_sequence
    join uniplan_chat_private.members m on m.room_id=msg.room_id and m.uid=d.uid
    where q.id=job and q.lease_id=lease and q.available_at>now() and q.expires_at>now()
      and (session_row.not_after is null or session_row.not_after>now())
      and d.updated_at>now()-interval '90 days'
      and msg.sender_uid is not null and msg.sender_uid<>d.uid and m.joined_after<msg.sequence
$$;

create function uniplan_chat_private.push_settle(job uuid,lease uuid,result text,retry_seconds integer)
returns void language plpgsql security definer set search_path = '' as $$
declare
    entry uniplan_chat_private.push_outbox%rowtype;
    disabled_device uuid;
begin
    if result='unregistered' then
        select q.device_id into disabled_device from uniplan_chat_private.push_outbox q
           where q.id=job and q.lease_id=lease;
        if not found then return; end if;
        -- Same lock order as registration/unregistration: device, then queue.
        perform 1 from uniplan_chat_private.push_devices where id=disabled_device for update;
        if not found then return; end if;
    end if;
    select * into entry from uniplan_chat_private.push_outbox q
       where q.id=job and q.lease_id=lease for update;
    if not found then return; end if;
    if result='unregistered' then
        -- Only an explicit Firebase UNREGISTERED cancels this exact endpoint id.
        delete from uniplan_chat_private.push_devices where id=disabled_device;
    elsif result='retry' and entry.attempts<8 and entry.expires_at>now() then
        update uniplan_chat_private.push_outbox set lease_id=null,
           available_at=now()+make_interval(secs=>least(1800,greatest(coalesce(retry_seconds,0),30*power(2,entry.attempts-1))))
           where id=job;
    elsif result in ('sent','cancel','retry') then
        delete from uniplan_chat_private.push_outbox where id=job;
    else
        raise exception using errcode='22023',message='Invalid delivery result';
    end if;
end;
$$;

grant usage on schema uniplan_chat_private to service_role;
revoke execute on function uniplan_chat_private.push_claim(),
    uniplan_chat_private.push_payload(uuid,uuid),
    uniplan_chat_private.push_settle(uuid,uuid,text,integer) from public,anon,authenticated,service_role;
grant execute on function uniplan_chat_private.push_claim(),
    uniplan_chat_private.push_payload(uuid,uuid),
    uniplan_chat_private.push_settle(uuid,uuid,text,integer) to service_role;

create function public.uniplan_push_claim()
returns table(id uuid,lease_id uuid) language sql security invoker set search_path = ''
as $$ select * from uniplan_chat_private.push_claim() $$;
create function public.uniplan_push_payload(job uuid,lease uuid)
returns table(token text,endpoint_id uuid) language sql security invoker set search_path = ''
as $$ select * from uniplan_chat_private.push_payload(job,lease) $$;
create function public.uniplan_push_settle(job uuid,lease uuid,result text,retry_seconds integer)
returns void language sql security invoker set search_path = ''
as $$ select uniplan_chat_private.push_settle(job,lease,result,retry_seconds) $$;
revoke execute on function public.uniplan_push_claim(),
    public.uniplan_push_payload(uuid,uuid),public.uniplan_push_settle(uuid,uuid,text,integer)
    from public,anon,authenticated,service_role;
grant execute on function public.uniplan_push_claim(),
    public.uniplan_push_payload(uuid,uuid),public.uniplan_push_settle(uuid,uuid,text,integer) to service_role;
commit;
