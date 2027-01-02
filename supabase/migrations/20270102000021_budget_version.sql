-- A version on the budget, so that a save made from old data is refused instead of
-- erasing what another device wrote. The database keeps the number; nobody sets it.
begin;

alter table public.user_budgets add column version bigint not null default 1;

create function private.number_budget() returns trigger
language plpgsql set search_path = ''
as $$
begin
    new.version := case when tg_op = 'INSERT' then 1 else old.version + 1 end;
    return new;
end
$$;
revoke all on function private.number_budget() from public;

create trigger user_budgets_version
    before insert or update on public.user_budgets
    for each row execute function private.number_budget();

-- So that the API sees the new column at once.
notify pgrst, 'reload schema';

commit;
