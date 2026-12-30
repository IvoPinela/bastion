-- The home loan of a house, typed by the user. No bank data or credentials.
begin;

-- One row per house.
create table public.house_loan (
    house_id   uuid primary key references public.houses (id) on delete cascade,
    capital    numeric(12,2) not null check (capital >= 0 and capital <> 'NaN'),
    rate_type  text not null check (rate_type in ('variable', 'fixed')),
    rate       numeric(6,3) not null check (rate between -10 and 100),
    spread     numeric(6,3) not null default 0 check (spread between 0 and 100),
    months     integer not null check (months between 0 and 600),
    insurance  numeric(12,2) not null default 0 check (insurance >= 0 and insurance <> 'NaN'),
    -- Paid off means no capital and no months.
    constraint house_loan_paid_off_check check ((months = 0) = (capital = 0))
);

alter table public.house_loan enable row level security;

revoke all on public.house_loan from anon, authenticated;
grant select, insert, delete on public.house_loan to authenticated;
grant update (capital, rate_type, rate, spread, months, insurance)
    on public.house_loan to authenticated;

-- Members read, owners and editors write.
create policy house_loan_select on public.house_loan for select to authenticated
    using (house_id in (select private.member_house_ids()));
create policy house_loan_insert on public.house_loan for insert to authenticated
    with check (house_id in (select private.writer_house_ids()));
create policy house_loan_delete on public.house_loan for delete to authenticated
    using (house_id in (select private.writer_house_ids()));
create policy house_loan_update on public.house_loan for update to authenticated
    using (house_id in (select private.writer_house_ids()))
    with check (house_id in (select private.writer_house_ids()));

commit;
