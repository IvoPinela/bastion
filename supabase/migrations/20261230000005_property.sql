-- Purchase, value, comparable houses and house documents (specs/007-property).
begin;

-- One row per house. Zero means "not set".
create table public.house_finance (
    house_id            uuid primary key references public.houses (id) on delete cascade,
    purchase_price      numeric(12,2) not null default 0 check (purchase_price >= 0 and purchase_price <> 'NaN'),
    purchase_costs      numeric(12,2) not null default 0 check (purchase_costs >= 0 and purchase_costs <> 'NaN'),
    area_m2             numeric(12,2) not null default 0 check (area_m2 >= 0 and area_m2 <> 'NaN'),
    reference_price_m2  numeric(12,2) not null default 0 check (reference_price_m2 >= 0 and reference_price_m2 <> 'NaN'),
    estimated_value     numeric(12,2) not null default 0 check (estimated_value >= 0 and estimated_value <> 'NaN'),
    sale_fee_rate       numeric(5,2)  not null default 0 check (sale_fee_rate between 0 and 100)
);

create table public.payments (
    id           uuid primary key default gen_random_uuid(),
    house_id     uuid not null references public.houses (id) on delete cascade,
    paid_on      date not null,
    description  text not null default '',
    amount       numeric(12,2) not null check (amount > 0 and amount <> 'NaN')
);
create index payments_house_idx on public.payments (house_id, paid_on);

create table public.comparables (
    id           uuid primary key default gen_random_uuid(),
    house_id     uuid not null references public.houses (id) on delete cascade,
    description  text not null check (btrim(description) <> ''),
    price        numeric(12,2) not null check (price > 0 and price <> 'NaN'),
    area_m2      numeric(12,2) not null check (area_m2 > 0 and area_m2 <> 'NaN'),
    sold         boolean not null default false,
    seen_on      date not null,
    link         text not null default ''
);
create index comparables_house_idx on public.comparables (house_id, seen_on);

create table public.house_documents (
    id            uuid primary key default gen_random_uuid(),
    house_id      uuid not null references public.houses (id) on delete cascade,
    kind          text not null check (kind in ('contract', 'deed', 'floor_plan', 'other')),
    storage_path  text not null unique,
    mime_type     text not null check (btrim(mime_type) <> ''),
    constraint house_documents_storage_path_check check (
        starts_with(storage_path, house_id::text || '/documents/')
        and length(storage_path) > 47
    )
);
create index house_documents_house_idx on public.house_documents (house_id);

alter table public.house_finance   enable row level security;
alter table public.payments        enable row level security;
alter table public.comparables     enable row level security;
alter table public.house_documents enable row level security;

revoke all on
    public.house_finance, public.payments, public.comparables, public.house_documents
from anon, authenticated;
grant select, insert, delete on
    public.house_finance, public.payments, public.comparables, public.house_documents
to authenticated;
grant update (purchase_price, purchase_costs, area_m2, reference_price_m2,
              estimated_value, sale_fee_rate) on public.house_finance to authenticated;

-- Members read, owners and editors write.
do $$
declare
    t text;
begin
    foreach t in array array['house_finance', 'payments', 'comparables', 'house_documents']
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
create policy house_finance_update on public.house_finance for update to authenticated
    using (house_id in (select private.writer_house_ids()))
    with check (house_id in (select private.writer_house_ids()));

-- Supabase Storage fallback, keys: house_id/documents/<file name>.
create function private.document_house_id(object_name text)
returns uuid
language sql immutable set search_path = ''
as $$
    select case when object_name ~
        '^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}/documents/[^/]+$'
        then split_part(object_name, '/', 1)::uuid end
$$;
revoke all on function private.document_house_id(text) from public;
grant execute on function private.document_house_id(text) to authenticated;

create policy documents_objects_select on storage.objects for select to authenticated
    using (bucket_id = 'attachments'
           and private.document_house_id(name) in (select private.member_house_ids()));
create policy documents_objects_insert on storage.objects for insert to authenticated
    with check (bucket_id = 'attachments'
                and private.document_house_id(name) in (select private.writer_house_ids()));
create policy documents_objects_delete on storage.objects for delete to authenticated
    using (bucket_id = 'attachments'
           and private.document_house_id(name) in (select private.writer_house_ids()));

commit;
