-- Attic and outdoor areas; month and number of payers of condominium works.
begin;

alter table public.house_factors
    add column attic_m2 numeric(12,2) not null default 0
        check (attic_m2 >= 0 and attic_m2 <> 'NaN'),
    add column attic_price_m2 numeric(12,2) not null default 0
        check (attic_price_m2 >= 0 and attic_price_m2 <> 'NaN'),
    add column outdoor_m2 numeric(12,2) not null default 0
        check (outdoor_m2 >= 0 and outdoor_m2 <> 'NaN'),
    add column outdoor_price_m2 numeric(12,2) not null default 0
        check (outdoor_price_m2 >= 0 and outdoor_price_m2 <> 'NaN');

alter table public.condo_works
    add column month smallint not null default 0 check (month between 0 and 12),
    add column payers integer not null default 0 check (payers between 0 and 10000);

-- Row level security and the policies of migration 13 already cover the new columns.
grant update (attic_m2, attic_price_m2, outdoor_m2, outdoor_price_m2)
    on public.house_factors to authenticated;

commit;
