-- Floor plan rooms and records: another user sees nothing, a viewer only reads, and a
-- record cannot point at another house's room. Rolled back at the end.
begin;

insert into auth.users (id, instance_id, aud, role, email)
values
    ('11111111-1111-1111-1111-111111111111', '00000000-0000-0000-0000-000000000000',
     'authenticated', 'authenticated', 'alice@example.test'),
    ('22222222-2222-2222-2222-222222222222', '00000000-0000-0000-0000-000000000000',
     'authenticated', 'authenticated', 'bob@example.test');

set local role authenticated;
select set_config('request.jwt.claims',
    '{"sub":"11111111-1111-1111-1111-111111111111","role":"authenticated"}', true);
insert into public.houses (id, name) values ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 'Alice');
insert into public.plan_rooms (id, house_id, name, x, y, w, h)
values ('a1111111-1111-1111-1111-111111111111', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa',
        'Kitchen', 0, 0, 0.5, 0.5);
insert into public.plan_items (house_id, room_id, kind)
values ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 'a1111111-1111-1111-1111-111111111111', 'paint');

select set_config('request.jwt.claims',
    '{"sub":"22222222-2222-2222-2222-222222222222","role":"authenticated"}', true);
insert into public.houses (id, name) values ('bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb', 'Bob');
do $$
declare
    t text;
    n bigint;
begin
    foreach t in array array['plan_rooms', 'plan_items']
    loop
        execute format('select count(*) from public.%I', t) into n;
        if n <> 0 then raise exception 'FAIL: bob can read %', t; end if;
        execute format('update public.%I set house_id = house_id', t);
    end loop;
exception when insufficient_privilege then null;  -- house_id is not updatable
end
$$;
do $$
declare
    n bigint;
begin
    update public.plan_rooms set name = 'Mine';
    get diagnostics n = row_count;
    if n <> 0 then raise exception 'FAIL: bob can change a room'; end if;
    delete from public.plan_items;
    get diagnostics n = row_count;
    if n <> 0 then raise exception 'FAIL: bob can delete a record'; end if;
    delete from public.plan_rooms;
    get diagnostics n = row_count;
    if n <> 0 then raise exception 'FAIL: bob can delete a room'; end if;
    begin
        insert into public.plan_rooms (house_id, name, x, y, w, h)
        values ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 'Spy', 0, 0, 0.1, 0.1);
        raise exception 'FAIL: bob can add a room to alice';
    exception when insufficient_privilege then null;
    end;
    -- Bob's own house, alice's room.
    begin
        insert into public.plan_items (house_id, room_id, kind)
        values ('bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb',
                'a1111111-1111-1111-1111-111111111111', 'paint');
        raise exception 'FAIL: a record can use another house''s room';
    exception when foreign_key_violation then null;
    end;
end
$$;

-- As a viewer of alice's house, bob reads but does not write.
reset role;
insert into public.house_members (house_id, user_id, role)
values ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', '22222222-2222-2222-2222-222222222222',
        'viewer');
set local role authenticated;
do $$
declare
    n bigint;
begin
    select count(*) into n from public.plan_rooms;
    if n <> 1 then raise exception 'FAIL: a viewer cannot read the plan'; end if;
    update public.plan_rooms set name = 'Mine';
    get diagnostics n = row_count;
    if n <> 0 then raise exception 'FAIL: a viewer can change a room'; end if;
    begin
        insert into public.plan_items (house_id, kind)
        values ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 'roof');
        raise exception 'FAIL: a viewer can add a record';
    exception when insufficient_privilege then null;
    end;
end
$$;

-- Deleting a room takes its records with it.
select set_config('request.jwt.claims',
    '{"sub":"11111111-1111-1111-1111-111111111111","role":"authenticated"}', true);
delete from public.plan_rooms where id = 'a1111111-1111-1111-1111-111111111111';
do $$
begin
    if exists (select 1 from public.plan_items) then
        raise exception 'FAIL: records outlive their room';
    end if;
end
$$;

rollback;
select 'ALL PLAN TESTS PASSED' as result;
