-- Contacts of a tenant and the history of what happened with them.
begin;

alter table public.tenants
    add column phone text not null default '' check (length(phone) <= 40),
    add column email text not null default '' check (length(email) <= 120);
grant update (phone, email) on public.tenants to authenticated;

create table public.tenant_events (
    id         uuid primary key default gen_random_uuid(),
    house_id   uuid not null references public.houses (id) on delete cascade,
    tenant_id  uuid not null,
    happened   date not null,
    kind       text not null check (kind in ('payment', 'repair', 'contact', 'note')),
    amount     numeric(12,2) not null default 0 check (amount >= 0 and amount <> 'NaN'),
    detail     text not null default '' check (length(detail) <= 500),
    foreign key (house_id, tenant_id) references public.tenants (house_id, id) on delete cascade
);
create index tenant_events_tenant_idx on public.tenant_events (house_id, tenant_id);

alter table public.tenant_events enable row level security;
revoke all on public.tenant_events from anon, authenticated;
grant select, insert, delete on public.tenant_events to authenticated;
create policy tenant_events_select on public.tenant_events for select to authenticated
    using (house_id in (select private.member_house_ids()));
create policy tenant_events_insert on public.tenant_events for insert to authenticated
    with check (house_id in (select private.writer_house_ids()));
create policy tenant_events_delete on public.tenant_events for delete to authenticated
    using (house_id in (select private.writer_house_ids()));

commit;
