-- People who live with a tenant, and what happened in detail.
begin;

create table public.tenant_people (
    id          uuid primary key default gen_random_uuid(),
    house_id    uuid not null references public.houses (id) on delete cascade,
    tenant_id   uuid not null,
    name        text not null check (btrim(name) <> '' and length(name) <= 120),
    birth_year  integer not null default 0 check (birth_year = 0 or birth_year between 1900 and 2200),
    relation    text not null default '' check (length(relation) <= 60),
    phone       text not null default '' check (length(phone) <= 40),
    email       text not null default '' check (length(email) <= 120),
    foreign key (house_id, tenant_id) references public.tenants (house_id, id) on delete cascade
);
create index tenant_people_tenant_idx on public.tenant_people (house_id, tenant_id);
alter table public.tenant_people enable row level security;
revoke all on public.tenant_people from anon, authenticated;
grant select, insert, delete on public.tenant_people to authenticated;
create policy tenant_people_select on public.tenant_people for select to authenticated
    using (house_id in (select private.member_house_ids()));
create policy tenant_people_insert on public.tenant_people for insert to authenticated
    with check (house_id in (select private.writer_house_ids()));
create policy tenant_people_delete on public.tenant_people for delete to authenticated
    using (house_id in (select private.writer_house_ids()));

alter table public.tenant_events
    add column item    text not null default '' check (length(item) <= 120),
    add column place   text not null default '' check (length(place) <= 60),
    add column cause   text not null default ''
               check (cause in ('', 'wear', 'damage', 'accident', 'building', 'other')),
    add column paid_by text not null default 'owner'
               check (paid_by in ('owner', 'tenant', 'deposit', 'insurance')),
    add column fixed   boolean not null default true;

commit;
