-- Factors of the property (land, price per m²) and condominium works.
begin;

create table public.house_factors (
    house_id        uuid primary key references public.houses (id) on delete cascade,
    land_m2         numeric(12,2) not null default 0 check (land_m2 >= 0 and land_m2 <> 'NaN'),
    land_price_m2   numeric(12,2) not null default 0
                    check (land_price_m2 >= 0 and land_price_m2 <> 'NaN'),
    median_price_m2 numeric(12,2) not null default 0
                    check (median_price_m2 >= 0 and median_price_m2 <> 'NaN'),
    median_source   text not null default '' check (length(median_source) <= 200),
    adjustment      numeric(6,2) not null default 0 check (adjustment between -90 and 200)
);

create table public.condo_works (
    id          uuid primary key default gen_random_uuid(),
    house_id    uuid not null references public.houses (id) on delete cascade,
    title       text not null check (btrim(title) <> '' and length(title) <= 120),
    year        integer not null check (year between 1900 and 2200),
    done        boolean not null default false,
    total_cost  numeric(12,2) not null check (total_cost >= 0 and total_cost <> 'NaN'),
    share_rate  numeric(7,4) not null check (share_rate between 0 and 100)
);
create index condo_works_house_idx on public.condo_works (house_id);

alter table public.house_factors enable row level security;
alter table public.condo_works enable row level security;
revoke all on public.house_factors, public.condo_works from anon, authenticated;
grant select, insert, delete on public.house_factors, public.condo_works to authenticated;
grant update (land_m2, land_price_m2, median_price_m2, median_source, adjustment)
    on public.house_factors to authenticated;

do $$
declare
    t text;
begin
    foreach t in array array['house_factors', 'condo_works']
    loop
        execute format('create policy %I on public.%I for select to authenticated
                 using (house_id in (select private.member_house_ids()))', t || '_select', t);
        execute format('create policy %I on public.%I for insert to authenticated
                 with check (house_id in (select private.writer_house_ids()))', t || '_insert', t);
        execute format('create policy %I on public.%I for delete to authenticated
                 using (house_id in (select private.writer_house_ids()))', t || '_delete', t);
    end loop;
end
$$;
create policy house_factors_update on public.house_factors for update to authenticated
    using (house_id in (select private.writer_house_ids()))
    with check (house_id in (select private.writer_house_ids()));

commit;
