-- Rooms drawn on the floor plan and what is recorded in them or in the whole house.
begin;

-- Position and size are fractions of the floor plan image.
create table public.plan_rooms (
    id        uuid primary key default gen_random_uuid(),
    house_id  uuid not null references public.houses (id) on delete cascade,
    name      text not null check (btrim(name) <> '' and length(name) <= 100),
    x         numeric(5,4) not null check (x >= 0),
    y         numeric(5,4) not null check (y >= 0),
    w         numeric(5,4) not null check (w > 0),
    h         numeric(5,4) not null check (h > 0),
    constraint plan_rooms_inside_check check (x + w <= 1 and y + h <= 1),
    unique (id, house_id)
);
create index plan_rooms_house_idx on public.plan_rooms (house_id);

-- No room means the whole house. A year of zero means "not set".
create table public.plan_items (
    id        uuid primary key default gen_random_uuid(),
    house_id  uuid not null references public.houses (id) on delete cascade,
    room_id   uuid,
    kind      text not null check (kind in (
                  'water_heater', 'central_heating', 'window', 'paint', 'electrics', 'plumbing',
                  'other', 'attic', 'garage', 'parking', 'insulation', 'roof', 'lift', 'facade')),
    detail    text not null default '' check (length(detail) <= 200),
    year      integer not null default 0 check (year = 0 or year between 1500 and 2200),
    status    text not null default '' check (status in ('', 'done', 'planned')),
    foreign key (room_id, house_id)
        references public.plan_rooms (id, house_id) on delete cascade
);
create index plan_items_house_idx on public.plan_items (house_id);
create index plan_items_room_idx on public.plan_items (room_id, house_id);

alter table public.plan_rooms enable row level security;
alter table public.plan_items enable row level security;

revoke all on public.plan_rooms, public.plan_items from anon, authenticated;
grant select, insert, delete on public.plan_rooms, public.plan_items to authenticated;
grant update (name, x, y, w, h) on public.plan_rooms to authenticated;
grant update (room_id, kind, detail, year, status) on public.plan_items to authenticated;

-- Members read, owners and editors write.
do $$
declare
    t text;
begin
    foreach t in array array['plan_rooms', 'plan_items']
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
            'create policy %I on public.%I for update to authenticated
                 using (house_id in (select private.writer_house_ids()))
                 with check (house_id in (select private.writer_house_ids()))',
            t || '_update', t);
        execute format(
            'create policy %I on public.%I for delete to authenticated
                 using (house_id in (select private.writer_house_ids()))',
            t || '_delete', t);
    end loop;
end
$$;

commit;
