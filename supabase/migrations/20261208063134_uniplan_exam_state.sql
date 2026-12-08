-- Exams are an independent snapshot; older UniPlan clients cannot replace it.
create table public.uniplan_exam_state (
    user_id uuid primary key references auth.users(id) on delete cascade,
    revision bigint not null check (revision between 1 and 9007199254740991),
    exams jsonb not null,
    constraint uniplan_exams_shape check (
        case when jsonb_typeof(exams) = 'array'
            then jsonb_array_length(exams) <= 200 and octet_length(exams::text) <= 1048576
              and jsonb_array_length(exams) = jsonb_array_length(jsonb_path_query_array(exams,
                  'strict $[*] ? (@.type() == "object" && @.start.type() == "number" && @.title.type() == "string" && @.room.type() == "string")'))
            else false end
    )
);
alter table public.uniplan_exam_state enable row level security;
revoke all on public.uniplan_exam_state from public, anon, authenticated;
grant select, insert, update on public.uniplan_exam_state to authenticated;
create policy uniplan_exam_read_own on public.uniplan_exam_state for select to authenticated
    using ((select auth.uid()) = user_id);
create policy uniplan_exam_insert_own on public.uniplan_exam_state for insert to authenticated
    with check ((select auth.uid()) = user_id);
create policy uniplan_exam_update_own on public.uniplan_exam_state for update to authenticated
    using ((select auth.uid()) = user_id) with check ((select auth.uid()) = user_id);

create function public.save_uniplan_exams(expected_revision bigint, data jsonb)
returns jsonb language plpgsql security invoker set search_path = '' as $$
declare
    current_owner uuid := auth.uid();
    saved_revision bigint;
begin
    if current_owner is null then
        raise exception 'Authentication required' using errcode = '42501';
    end if;
    if expected_revision is null or expected_revision < 0 or expected_revision >= 9007199254740991 then
        raise exception 'Invalid expected revision' using errcode = '22023';
    end if;
    if expected_revision = 0 then
        insert into public.uniplan_exam_state(user_id, revision, exams)
        values(current_owner, 1, data)
        on conflict(user_id) do nothing returning revision into saved_revision;
    else
        update public.uniplan_exam_state set exams = data, revision = revision + 1
        where user_id = current_owner and revision = expected_revision returning revision into saved_revision;
    end if;
    if saved_revision is not null then
        return jsonb_build_object('ok', true, 'revision', saved_revision);
    end if;
    return jsonb_build_object('ok', false, 'conflict', true);
end;
$$;
revoke all on function public.save_uniplan_exams(bigint,jsonb) from public, anon;
grant execute on function public.save_uniplan_exams(bigint,jsonb) to authenticated;
notify pgrst, 'reload schema';
