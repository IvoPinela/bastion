-- The personal budget: one document per user, visible only to that user.
begin;

create table public.user_budgets (
    user_id uuid primary key default auth.uid() references auth.users (id) on delete cascade,
    data    jsonb not null check (jsonb_typeof(data) = 'object'
                                  and octet_length(data::text) <= 100000)
);

alter table public.user_budgets enable row level security;
revoke all on public.user_budgets from anon, authenticated;
grant select, insert, delete on public.user_budgets to authenticated;
grant update (data) on public.user_budgets to authenticated;

create policy user_budgets_select on public.user_budgets for select to authenticated
    using (user_id = (select auth.uid()));
create policy user_budgets_insert on public.user_budgets for insert to authenticated
    with check (user_id = (select auth.uid()));
create policy user_budgets_update on public.user_budgets for update to authenticated
    using (user_id = (select auth.uid())) with check (user_id = (select auth.uid()));
create policy user_budgets_delete on public.user_budgets for delete to authenticated
    using (user_id = (select auth.uid()));

commit;
