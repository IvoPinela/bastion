-- Colours and real width of the rooms drawn on the floor plan, and their furniture.
begin;

alter table public.plan_rooms
    add column wall_color text not null default ''
        check (wall_color ~ '^(#[0-9A-Fa-f]{6})?$'),
    add column floor_color text not null default ''
        check (floor_color ~ '^(#[0-9A-Fa-f]{6})?$'),
    add column width_cm integer not null default 0
        check (width_cm = 0 or width_cm between 100 and 3000);
grant update (wall_color, floor_color, width_cm) on public.plan_rooms to authenticated;

-- The centre is in fractions of the room, the sizes are centimetres.
create table public.plan_furniture (
    id        uuid primary key default gen_random_uuid(),
    house_id  uuid not null references public.houses (id) on delete cascade,
    room_id   uuid not null,
    kind      text not null check (kind in (
                  'sofa', 'bed', 'table', 'chair', 'wardrobe', 'counter', 'fridge', 'oven',
                  'sink', 'washer', 'toilet', 'bathtub', 'shower', 'tv_unit', 'desk', 'shelf',
                  'rug', 'plant', 'box')),
    x         numeric(5,4) not null check (x between 0 and 1),
    y         numeric(5,4) not null check (y between 0 and 1),
    width     integer not null check (width between 10 and 600),
    depth     integer not null check (depth between 10 and 600),
    height    integer not null check (height between 1 and 300),
    rotation  integer not null default 0 check (rotation in (0, 90, 180, 270)),
    color     text not null check (color ~ '^#[0-9A-Fa-f]{6}$'),
    foreign key (room_id, house_id)
        references public.plan_rooms (id, house_id) on delete cascade
);
create index plan_furniture_house_idx on public.plan_furniture (house_id);
create index plan_furniture_room_idx on public.plan_furniture (room_id, house_id);

alter table public.plan_furniture enable row level security;
revoke all on public.plan_furniture from anon, authenticated;
grant select, insert, delete on public.plan_furniture to authenticated;
grant update (room_id, kind, x, y, width, depth, height, rotation, color)
    on public.plan_furniture to authenticated;

-- Members read, owners and editors write.
create policy plan_furniture_select on public.plan_furniture for select to authenticated
    using (house_id in (select private.member_house_ids()));
create policy plan_furniture_insert on public.plan_furniture for insert to authenticated
    with check (house_id in (select private.writer_house_ids()));
create policy plan_furniture_update on public.plan_furniture for update to authenticated
    using (house_id in (select private.writer_house_ids()))
    with check (house_id in (select private.writer_house_ids()));
create policy plan_furniture_delete on public.plan_furniture for delete to authenticated
    using (house_id in (select private.writer_house_ids()));

commit;
