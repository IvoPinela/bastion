-- Another user cannot read or write a house's loan. Rolled back at the end.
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
insert into public.house_loan (house_id, capital, rate_type, rate, spread, months)
values ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 100000, 'variable', 2.150, 0.900, 360);

select set_config('request.jwt.claims',
    '{"sub":"22222222-2222-2222-2222-222222222222","role":"authenticated"}', true);
do $$
declare
    n bigint;
begin
    select count(*) into n from public.house_loan;
    if n <> 0 then raise exception 'bob can read the loan'; end if;
    update public.house_loan set capital = 1;
    get diagnostics n = row_count;
    if n <> 0 then raise exception 'bob can update the loan'; end if;
    delete from public.house_loan;
    get diagnostics n = row_count;
    if n <> 0 then raise exception 'bob can delete the loan'; end if;
    begin
        insert into public.house_loan (house_id, capital, rate_type, rate, months)
        values ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 1, 'fixed', 3, 1);
        raise exception 'bob can insert a loan';
    exception when insufficient_privilege then null;
    end;
end
$$;

select set_config('request.jwt.claims',
    '{"sub":"11111111-1111-1111-1111-111111111111","role":"authenticated"}', true);
do $$
begin
    if (select capital from public.house_loan) <> 100000 then
        raise exception 'the loan changed';
    end if;
end
$$;

rollback;
select 'ALL LOAN TESTS PASSED' as result;
