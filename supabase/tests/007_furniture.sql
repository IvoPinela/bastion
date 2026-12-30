-- Furniture and room colours: another user sees and changes nothing, a viewer only
-- reads, and a piece cannot stand in another house's room. Rolled back at the end.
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
insert into public.plan_furniture (house_id, room_id, kind, x, y, width, depth, height, color)
values ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 'a1111111-1111-1111-1111-111111111111',
        'sofa', 0.5, 0.5, 200, 90, 80, '#607D8B');
update public.plan_rooms set wall_color = '#FAF3E0', width_cm = 400;
do $$
begin
    begin
        update public.plan_furniture set color = 'red';
        raise exception 'FAIL: a bad colour is stored';
    exception when check_violation then null;
    end;
    begin
        update public.plan_furniture set house_id = house_id;
        raise exception 'FAIL: a piece can move to another house';
    exception when insufficient_privilege then null;
    end;
end
$$;

select set_config('request.jwt.claims',
    '{"sub":"22222222-2222-2222-2222-222222222222","role":"authenticated"}', true);
insert into public.houses (id, name) values ('bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb', 'Bob');
do $$
declare
    n bigint;
begin
    select count(*) into n from public.plan_furniture;
    if n <> 0 then raise exception 'FAIL: bob can read the furniture'; end if;
    update public.plan_furniture set color = '#000000';
    get diagnostics n = row_count;
    if n <> 0 then raise exception 'FAIL: bob can change furniture'; end if;
    update public.plan_rooms set wall_color = '#000000';
    get diagnostics n = row_count;
    if n <> 0 then raise exception 'FAIL: bob can paint a room'; end if;
    delete from public.plan_furniture;
    get diagnostics n = row_count;
    if n <> 0 then raise exception 'FAIL: bob can delete furniture'; end if;
    begin
        insert into public.plan_furniture
            (house_id, room_id, kind, x, y, width, depth, height, color)
        values ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 'a1111111-1111-1111-1111-111111111111',
                'bed', 0.5, 0.5, 150, 200, 90, '#000000');
        raise exception 'FAIL: bob can furnish alice''s room';
    exception when insufficient_privilege then null;
    end;
    -- Bob's own house, alice's room.
    begin
        insert into public.plan_furniture
            (house_id, room_id, kind, x, y, width, depth, height, color)
        values ('bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb', 'a1111111-1111-1111-1111-111111111111',
                'bed', 0.5, 0.5, 150, 200, 90, '#000000');
        raise exception 'FAIL: a piece can use another house''s room';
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
    select count(*) into n from public.plan_furniture;
    if n <> 1 then raise exception 'FAIL: a viewer cannot read the furniture'; end if;
    update public.plan_furniture set color = '#000000';
    get diagnostics n = row_count;
    if n <> 0 then raise exception 'FAIL: a viewer can change furniture'; end if;
    delete from public.plan_furniture;
    get diagnostics n = row_count;
    if n <> 0 then raise exception 'FAIL: a viewer can delete furniture'; end if;
end
$$;

-- Deleting a room takes its furniture with it.
select set_config('request.jwt.claims',
    '{"sub":"11111111-1111-1111-1111-111111111111","role":"authenticated"}', true);
delete from public.plan_rooms where id = 'a1111111-1111-1111-1111-111111111111';
do $$
begin
    if exists (select 1 from public.plan_furniture) then
        raise exception 'FAIL: furniture outlives its room';
    end if;
end
$$;

rollback;
select 'ALL FURNITURE TESTS PASSED' as result;
