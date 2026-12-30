-- Tenants of a house and their photos and papers.
begin;

create table public.tenants (
    id               uuid primary key default gen_random_uuid(),
    house_id         uuid not null references public.houses (id) on delete cascade,
    name             text not null check (btrim(name) <> '' and length(name) <= 120),
    start_date       date not null,
    end_date         date check (end_date >= start_date),
    rent             numeric(12,2) not null default 0 check (rent >= 0 and rent <> 'NaN'),
    deposit          numeric(12,2) not null default 0 check (deposit >= 0 and deposit <> 'NaN'),
    deposit_returned numeric(12,2) not null default 0
                     check (deposit_returned >= 0 and deposit_returned <> 'NaN'),
    monthly_costs    numeric(12,2) not null default 0
                     check (monthly_costs >= 0 and monthly_costs <> 'NaN'),
    unpaid_months    integer not null default 0 check (unpaid_months between 0 and 1200),
    repairs          numeric(12,2) not null default 0 check (repairs >= 0 and repairs <> 'NaN'),
    note             text not null default '' check (length(note) <= 500),
    unique (house_id, id)
);

create table public.tenant_files (
    id           uuid primary key default gen_random_uuid(),
    house_id     uuid not null references public.houses (id) on delete cascade,
    tenant_id    uuid not null,
    phase        text not null check (phase in ('before', 'after', 'deposit', 'contract')),
    name         text not null check (length(name) between 1 and 255),
    storage_path text not null unique
                 check (starts_with(storage_path, house_id::text || '/documents/')),
    -- The tenant must belong to the same house.
    foreign key (house_id, tenant_id) references public.tenants (house_id, id) on delete cascade
);
create index tenant_files_tenant_idx on public.tenant_files (house_id, tenant_id);

alter table public.tenants enable row level security;
alter table public.tenant_files enable row level security;
revoke all on public.tenants, public.tenant_files from anon, authenticated;
grant select, insert, delete on public.tenants, public.tenant_files to authenticated;
grant update (name, start_date, end_date, rent, deposit, deposit_returned, monthly_costs,
              unpaid_months, repairs, note) on public.tenants to authenticated;

do $$
declare
    t text;
begin
    foreach t in array array['tenants', 'tenant_files']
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
create policy tenants_update on public.tenants for update to authenticated
    using (house_id in (select private.writer_house_ids()))
    with check (house_id in (select private.writer_house_ids()));

commit;
