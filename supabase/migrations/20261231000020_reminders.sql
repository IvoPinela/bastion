-- Deadlines written by the owner: insurance, condominium, anything with a date.
begin;

create table public.reminders (
    id           uuid primary key default gen_random_uuid(),
    house_id     uuid not null references public.houses (id) on delete cascade,
    title        text not null check (btrim(title) <> '' and length(title) <= 120),
    due          date not null,
    every_months integer not null default 0 check (every_months in (0, 1, 3, 6, 12))
);
create index reminders_house_idx on public.reminders (house_id);

alter table public.reminders enable row level security;
revoke all on public.reminders from anon, authenticated;
grant select, insert, delete on public.reminders to authenticated;
grant update (title, due, every_months) on public.reminders to authenticated;
create policy reminders_select on public.reminders for select to authenticated
    using (house_id in (select private.member_house_ids()));
create policy reminders_insert on public.reminders for insert to authenticated
    with check (house_id in (select private.writer_house_ids()));
create policy reminders_update on public.reminders for update to authenticated
    using (house_id in (select private.writer_house_ids()))
    with check (house_id in (select private.writer_house_ids()));
create policy reminders_delete on public.reminders for delete to authenticated
    using (house_id in (select private.writer_house_ids()));

commit;
