-- A budget is private: another user sees, changes and creates nothing in it.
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
insert into public.user_budgets (data) values ('{"salary":"1000"}');

select set_config('request.jwt.claims',
    '{"sub":"22222222-2222-2222-2222-222222222222","role":"authenticated"}', true);
do $$
declare
    n bigint;
begin
    select count(*) into n from public.user_budgets;
    if n <> 0 then raise exception 'FAIL: bob can read the budget'; end if;
    update public.user_budgets set data = '{}';
    get diagnostics n = row_count;
    if n <> 0 then raise exception 'FAIL: bob can change the budget'; end if;
    delete from public.user_budgets;
    get diagnostics n = row_count;
    if n <> 0 then raise exception 'FAIL: bob can delete the budget'; end if;
    begin
        insert into public.user_budgets (user_id, data)
        values ('11111111-1111-1111-1111-111111111111', '{}');
        raise exception 'FAIL: bob can write as alice';
    exception when insufficient_privilege or unique_violation then null;
    end;
end
$$;

set local role anon;
do $$
begin
    begin
        perform count(*) from public.user_budgets;
        raise exception 'FAIL: anon can read budgets';
    exception when insufficient_privilege then null;
    end;
end
$$;

select 'ALL BUDGET TESTS PASSED' as result;
rollback;
