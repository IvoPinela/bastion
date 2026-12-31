-- Reminders of a house are invisible and untouchable to people outside it.
-- Rolled back at the end.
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
insert into public.houses (id, name) values ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 'A');
insert into public.reminders (house_id, title, due)
values ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 'Insurance', '2027-01-01');

select set_config('request.jwt.claims',
    '{"sub":"22222222-2222-2222-2222-222222222222","role":"authenticated"}', true);
do $$
declare
    n bigint;
begin
    select count(*) into n from public.reminders;
    if n <> 0 then raise exception 'FAIL: bob can read the reminders'; end if;
    update public.reminders set title = 'x';
    get diagnostics n = row_count;
    if n <> 0 then raise exception 'FAIL: bob can change a reminder'; end if;
    delete from public.reminders;
    get diagnostics n = row_count;
    if n <> 0 then raise exception 'FAIL: bob can delete a reminder'; end if;
    begin
        insert into public.reminders (house_id, title, due)
        values ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 'x', '2027-01-01');
        raise exception 'FAIL: bob can add to the house';
    exception when insufficient_privilege then null;
    end;
end
$$;

set local role anon;
do $$
begin
    begin
        perform count(*) from public.reminders;
        raise exception 'FAIL: anon can read reminders';
    exception when insufficient_privilege then null;
    end;
end
$$;

select 'ALL REMINDER TESTS PASSED' as result;
rollback;
