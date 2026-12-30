-- Changes of loan conditions, and photos of the rooms drawn on the floor plan.
begin;

alter table public.house_loan
    add column borrowed numeric(12,2) not null default 0
        check (borrowed >= 0 and borrowed <> 'NaN');
grant update (borrowed) on public.house_loan to authenticated;

create table public.loan_changes (
    id            uuid primary key default gen_random_uuid(),
    house_id      uuid not null references public.houses (id) on delete cascade,
    on_date       date not null,
    rate_type     text not null check (rate_type in ('variable', 'fixed')),
    rate          numeric(6,3) not null check (rate between -10 and 100),
    spread        numeric(6,3) not null default 0 check (spread between 0 and 100),
    capital       numeric(12,2) not null check (capital >= 0 and capital <> 'NaN'),
    months        integer not null check (months between 0 and 600),
    previous_rate numeric(6,3) not null check (previous_rate between 0 and 100)
);
create index loan_changes_house_idx on public.loan_changes (house_id);

-- Files live under {house}/documents/, so the storage policies of documents apply.
create table public.room_photos (
    id            uuid primary key default gen_random_uuid(),
    house_id      uuid not null references public.houses (id) on delete cascade,
    room_id       uuid not null,
    wall          text not null check (wall in ('north', 'east', 'south', 'west')),
    storage_path  text not null unique,
    mime_type     text not null check (btrim(mime_type) <> ''),
    constraint room_photos_path_check check (
        starts_with(storage_path, house_id::text || '/documents/')
        and length(storage_path) > 47
    ),
    foreign key (room_id, house_id)
        references public.plan_rooms (id, house_id) on delete cascade
);
create index room_photos_house_idx on public.room_photos (house_id);
create index room_photos_room_idx on public.room_photos (room_id, house_id);

alter table public.loan_changes enable row level security;
alter table public.room_photos enable row level security;
revoke all on public.loan_changes, public.room_photos from anon, authenticated;
grant select, insert, delete on public.loan_changes, public.room_photos to authenticated;

do $$
declare
    t text;
begin
    foreach t in array array['loan_changes', 'room_photos']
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

commit;
