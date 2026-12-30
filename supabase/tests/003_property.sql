-- Another user cannot read or write a house's money or documents. Rolled back at the end.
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
insert into public.house_finance (house_id, purchase_price)
values ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 100);
insert into public.payments (house_id, paid_on, amount)
values ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', '2026-12-01', 10);
insert into public.comparables (house_id, description, price, area_m2, seen_on)
values ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 'Flat', 100, 10, '2026-12-01');
insert into public.house_documents (house_id, kind, storage_path, mime_type)
values ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 'contract',
        'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa/documents/x-a.pdf', 'application/pdf');

select set_config('request.jwt.claims',
    '{"sub":"22222222-2222-2222-2222-222222222222","role":"authenticated"}', true);
do $$
declare
    t text;
    n bigint;
begin
    foreach t in array array['house_finance', 'payments', 'comparables', 'house_documents']
    loop
        execute format('select count(*) from public.%I', t) into n;
        if n <> 0 then raise exception 'bob can read %', t; end if;
        execute format('delete from public.%I', t);
        get diagnostics n = row_count;
        if n <> 0 then raise exception 'bob can delete from %', t; end if;
    end loop;
    begin
        insert into public.payments (house_id, paid_on, amount)
        values ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', '2026-12-02', 1);
        raise exception 'bob can insert a payment';
    exception when insufficient_privilege then null;
    end;
end
$$;

rollback;
select 'ALL PROPERTY TESTS PASSED' as result;
