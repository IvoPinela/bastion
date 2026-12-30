-- T004: tables, constraints and indexes (specs/001-mvp-obra/data-model.md).
begin;

-- Numeric columns reject 'NaN' explicitly: Postgres treats NaN as greater than any number,
-- so "> 0" alone would accept it.

create table public.houses (
    id          uuid primary key default gen_random_uuid(),
    name        text not null check (btrim(name) <> ''),
    budget      numeric(12,2) not null default 0 check (budget >= 0 and budget <> 'NaN'),
    -- Nullable only so that a creator's account can be removed while another owner remains.
    created_by  uuid default auth.uid() references auth.users (id) on delete set null,
    created_at  timestamptz not null default now()
);

create table public.house_members (
    house_id  uuid not null references public.houses (id) on delete cascade,
    user_id   uuid not null references auth.users (id) on delete cascade,
    role      text not null check (role in ('owner', 'editor', 'viewer')),
    primary key (house_id, user_id)
);

-- The unique (house_id, id) constraints are the targets of the composite foreign keys
-- and double as the house_id indexes.
create table public.rooms (
    id        uuid primary key default gen_random_uuid(),
    house_id  uuid not null references public.houses (id) on delete cascade,
    name      text not null check (btrim(name) <> ''),
    budget    numeric(12,2) not null default 0 check (budget >= 0 and budget <> 'NaN'),
    unique (house_id, id)
);
create unique index rooms_house_name_key on public.rooms (house_id, lower(btrim(name)));

create table public.materials (
    id        uuid primary key default gen_random_uuid(),
    house_id  uuid not null references public.houses (id) on delete cascade,
    name      text not null check (btrim(name) <> ''),
    unique (house_id, id)
);
create unique index materials_house_name_key on public.materials (house_id, lower(btrim(name)));

create table public.expenses (
    id        uuid primary key default gen_random_uuid(),
    house_id  uuid not null references public.houses (id) on delete cascade,
    spent_on  date not null,
    supplier  text not null check (btrim(supplier) <> ''),
    note      text,
    unique (house_id, id)
);
create index expenses_house_spent_on_idx on public.expenses (house_id, spent_on);

create table public.expense_lines (
    id           uuid primary key default gen_random_uuid(),
    house_id     uuid not null,
    expense_id   uuid not null,
    room_id      uuid,
    kind         text not null check (kind in ('material', 'labour', 'equipment', 'licence', 'other')),
    material_id  uuid,
    description  text not null default '',
    net_amount   numeric(12,2) not null check (net_amount > 0 and net_amount <> 'NaN'),
    vat_rate     numeric(5,2)  not null check (vat_rate >= 0 and vat_rate <> 'NaN'),
    vat_amount   numeric(12,2) not null check (vat_amount >= 0 and vat_amount <> 'NaN'),
    foreign key (house_id, expense_id)
        references public.expenses (house_id, id) on delete cascade,
    -- No delete action: a room or material that is in use cannot be deleted.
    foreign key (house_id, room_id) references public.rooms (house_id, id),
    foreign key (house_id, material_id) references public.materials (house_id, id)
);
create index expense_lines_house_expense_idx on public.expense_lines (house_id, expense_id);
create index expense_lines_house_room_idx on public.expense_lines (house_id, room_id);
create index expense_lines_house_material_idx on public.expense_lines (house_id, material_id);

create table public.attachments (
    id            uuid primary key default gen_random_uuid(),
    house_id      uuid not null,
    expense_id    uuid not null,
    storage_path  text not null unique,
    mime_type     text not null check (btrim(mime_type) <> ''),
    foreign key (house_id, expense_id)
        references public.expenses (house_id, id) on delete cascade,
    -- The object key must sit under this row's own house and expense.
    constraint attachments_storage_path_check check (
        starts_with(storage_path, house_id::text || '/' || expense_id::text || '/')
        and length(storage_path) > 74
    )
);
create index attachments_house_expense_idx on public.attachments (house_id, expense_id);

-- Deny by default from the moment the tables exist; policies come in the next migration.
alter table public.houses        enable row level security;
alter table public.house_members enable row level security;
alter table public.rooms         enable row level security;
alter table public.materials     enable row level security;
alter table public.expenses      enable row level security;
alter table public.expense_lines enable row level security;
alter table public.attachments   enable row level security;

commit;
