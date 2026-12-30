-- House profile, fixed costs and the energy certificate document (specs/007-property).

create table public.house_profile (
    house_id        uuid primary key references public.houses (id) on delete cascade,
    property_type   text not null default '' check (property_type in ('', 'apartment', 'house', 'land', 'other')),
    typology        text not null default '' check (length(typology) <= 20),
    build_year      integer not null default 0 check (build_year = 0 or build_year between 1500 and 2200),
    condition       text not null default '' check (condition in ('', 'new', 'good', 'needs_work', 'renovating', 'ruin')),
    energy_class    text not null default '' check (energy_class in ('', 'A+', 'A', 'B', 'B-', 'C', 'D', 'E', 'F')),
    energy_year     integer not null default 0 check (energy_year = 0 or energy_year between 2000 and 2200),
    address         text not null default '' check (length(address) <= 300),
    postal_code     text not null default '' check (postal_code = '' or postal_code ~ '^[0-9]{4}-[0-9]{3}$'),
    city            text not null default '' check (length(city) <= 200),
    municipality    text not null default '' check (length(municipality) <= 200),
    district        text not null default '' check (length(district) <= 200),
    appraisal_value numeric(12,2) not null default 0 check (appraisal_value >= 0 and appraisal_value <> 'NaN'),
    appraisal_date  date
);

create table public.fixed_costs (
    id          uuid primary key default gen_random_uuid(),
    house_id    uuid not null references public.houses (id) on delete cascade,
    kind        text not null check (kind in ('condominium', 'home_insurance', 'life_insurance',
                    'mortgage', 'property_tax', 'water', 'electricity', 'gas', 'internet', 'other')),
    amount      numeric(12,2) not null check (amount > 0 and amount <> 'NaN'),
    frequency   text not null check (frequency in ('monthly', 'quarterly', 'yearly')),
    note        text not null default ''
);
create index fixed_costs_house_idx on public.fixed_costs (house_id);

alter table public.house_documents drop constraint house_documents_kind_check;
alter table public.house_documents add constraint house_documents_kind_check
    check (kind in ('contract', 'deed', 'floor_plan', 'energy_certificate', 'insurance', 'other'));

alter table public.house_profile enable row level security;
alter table public.fixed_costs   enable row level security;

revoke all on public.house_profile, public.fixed_costs from anon, authenticated;
grant select, insert, delete on public.house_profile, public.fixed_costs to authenticated;
grant update (property_type, typology, build_year, condition, energy_class, energy_year, address,
              postal_code, city, municipality, district, appraisal_value, appraisal_date)
    on public.house_profile to authenticated;

do $$
declare
    t text;
begin
    foreach t in array array['house_profile', 'fixed_costs']
    loop
        execute format(
            'create policy %I on public.%I for select to authenticated
                 using (house_id in (select private.member_house_ids()))',
            t || '_select', t);
        execute format(
            'create policy %I on public.%I for insert to authenticated
                 with check (house_id in (select private.writer_house_ids()))',
            t || '_insert', t);
        execute format(
            'create policy %I on public.%I for delete to authenticated
                 using (house_id in (select private.writer_house_ids()))',
            t || '_delete', t);
    end loop;
end
$$;
create policy house_profile_update on public.house_profile for update to authenticated
    using (house_id in (select private.writer_house_ids()))
    with check (house_id in (select private.writer_house_ids()));
