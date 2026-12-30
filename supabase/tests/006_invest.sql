-- Another user cannot read or write a house's renting figures. Rolled back at the end.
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
insert into public.house_invest (house_id, rent, tax_rate, appreciation_low, appreciation_base,
    appreciation_high, years, sale_tax_rate, other_return)
values ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 750, 25, 2, 10.2, 15.2, 10, 35, 2);

select set_config('request.jwt.claims',
    '{"sub":"22222222-2222-2222-2222-222222222222","role":"authenticated"}', true);
do $$
declare
    n bigint;
begin
    select count(*) into n from public.house_invest;
    if n <> 0 then raise exception 'bob can read the figures'; end if;
    update public.house_invest set rent = 1;
    get diagnostics n = row_count;
    if n <> 0 then raise exception 'bob can update the figures'; end if;
    delete from public.house_invest;
    get diagnostics n = row_count;
    if n <> 0 then raise exception 'bob can delete the figures'; end if;
    begin
        insert into public.house_invest (house_id, tax_rate, appreciation_low, appreciation_base,
            appreciation_high, years, sale_tax_rate, other_return)
        values ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 25, 0, 0, 0, 1, 0, 0);
        raise exception 'bob can insert figures';
    exception when insufficient_privilege then null;
    end;
end
$$;

select set_config('request.jwt.claims',
    '{"sub":"11111111-1111-1111-1111-111111111111","role":"authenticated"}', true);
do $$
begin
    if (select rent from public.house_invest) <> 750 then
        raise exception 'the figures changed';
    end if;
end
$$;

rollback;
select 'ALL INVEST TESTS PASSED' as result;
