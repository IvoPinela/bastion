-- The renting scenario of a house, typed by the user.
begin;

-- One row per house.
create table public.house_invest (
    house_id          uuid primary key references public.houses (id) on delete cascade,
    purchase_date     date,
    rent              numeric(12,2) not null default 0 check (rent >= 0 and rent <> 'NaN'),
    empty_months      numeric(5,3) not null default 0 check (empty_months between 0 and 12),
    rent_growth       numeric(6,3) not null default 0 check (rent_growth between -50 and 50),
    condominium       numeric(12,2) not null default 0
                      check (condominium >= 0 and condominium <> 'NaN'),
    imi               numeric(12,2) not null default 0 check (imi >= 0 and imi <> 'NaN'),
    insurance         numeric(12,2) not null default 0
                      check (insurance >= 0 and insurance <> 'NaN'),
    maintenance       numeric(12,2) not null default 0
                      check (maintenance >= 0 and maintenance <> 'NaN'),
    management_rate   numeric(6,3) not null default 0 check (management_rate between 0 and 100),
    contract          text not null default 'standard'
                      check (contract in ('standard', 'years5', 'years10', 'years20', 'moderate')),
    tax_rate          numeric(6,3) not null check (tax_rate between 0 and 100),
    appreciation_low  numeric(6,3) not null check (appreciation_low between -50 and 50),
    appreciation_base numeric(6,3) not null check (appreciation_base between -50 and 50),
    appreciation_high numeric(6,3) not null check (appreciation_high between -50 and 50),
    years             integer not null check (years between 1 and 40),
    sale_tax_rate     numeric(6,3) not null check (sale_tax_rate between 0 and 100),
    other_return      numeric(6,3) not null check (other_return between -50 and 50)
);

alter table public.house_invest enable row level security;

revoke all on public.house_invest from anon, authenticated;
grant select, insert, delete on public.house_invest to authenticated;
grant update (purchase_date, rent, empty_months, rent_growth, condominium, imi, insurance,
              maintenance, management_rate, contract, tax_rate, appreciation_low,
              appreciation_base, appreciation_high, years, sale_tax_rate, other_return)
    on public.house_invest to authenticated;

-- Members read, owners and editors write.
create policy house_invest_select on public.house_invest for select to authenticated
    using (house_id in (select private.member_house_ids()));
create policy house_invest_insert on public.house_invest for insert to authenticated
    with check (house_id in (select private.writer_house_ids()));
create policy house_invest_delete on public.house_invest for delete to authenticated
    using (house_id in (select private.writer_house_ids()));
create policy house_invest_update on public.house_invest for update to authenticated
    using (house_id in (select private.writer_house_ids()))
    with check (house_id in (select private.writer_house_ids()));

commit;
