-- T005 (part 1): privileges, helper functions, membership triggers and RLS policies.
begin;

-- Helpers live in a schema that the Data API does not expose.
create schema if not exists private;
revoke all on schema private from public;
grant usage on schema private to authenticated;

-- ---------------------------------------------------------------------------
-- Membership helpers
--
-- SECURITY DEFINER so that reading house_members does not re-enter its own RLS
-- policies (infinite recursion). Each one only answers for auth.uid().
-- ---------------------------------------------------------------------------

create function private.member_house_ids()
returns setof uuid
language sql stable security definer set search_path = ''
as $$
    select m.house_id from public.house_members m
    where m.user_id = (select auth.uid())
$$;

create function private.writer_house_ids()
returns setof uuid
language sql stable security definer set search_path = ''
as $$
    select m.house_id from public.house_members m
    where m.user_id = (select auth.uid()) and m.role in ('owner', 'editor')
$$;

create function private.owner_house_ids()
returns setof uuid
language sql stable security definer set search_path = ''
as $$
    select m.house_id from public.house_members m
    where m.user_id = (select auth.uid()) and m.role = 'owner'
$$;

create function private.house_has_members(target_house uuid)
returns boolean
language sql stable security definer set search_path = ''
as $$
    select exists (select 1 from public.house_members m where m.house_id = target_house)
$$;

revoke all on function private.member_house_ids()      from public;
revoke all on function private.writer_house_ids()      from public;
revoke all on function private.owner_house_ids()       from public;
revoke all on function private.house_has_members(uuid) from public;
grant execute on function private.member_house_ids()      to authenticated;
grant execute on function private.writer_house_ids()      to authenticated;
grant execute on function private.owner_house_ids()       to authenticated;
grant execute on function private.house_has_members(uuid) to authenticated;

-- ---------------------------------------------------------------------------
-- Triggers
-- ---------------------------------------------------------------------------

-- The creator of a house becomes its owner.
create function private.add_house_owner()
returns trigger
language plpgsql security definer set search_path = ''
as $$
begin
    if new.created_by is null then
        raise exception 'A house needs a creator (created_by).' using errcode = 'not_null_violation';
    end if;
    insert into public.house_members (house_id, user_id, role)
    values (new.id, new.created_by, 'owner');
    return null;
end
$$;

create trigger houses_add_owner
    after insert on public.houses
    for each row execute function private.add_house_owner();

-- A house that exists always keeps at least one owner.
create function private.keep_house_owner()
returns trigger
language plpgsql security definer set search_path = ''
as $$
begin
    if tg_op = 'UPDATE' then
        if new.role = 'owner' and new.house_id = old.house_id then
            return null;
        end if;
    end if;

    -- Serialise concurrent membership changes of the same house.
    perform 1 from public.houses h where h.id = old.house_id for no key update;
    if not found then
        return null;  -- the house itself is being deleted
    end if;

    if not exists (
        select 1 from public.house_members m
        where m.house_id = old.house_id and m.role = 'owner'
    ) then
        raise exception 'A house must keep at least one owner.' using errcode = 'check_violation';
    end if;
    return null;
end
$$;

create trigger house_members_keep_owner
    after update or delete on public.house_members
    for each row when (old.role = 'owner')
    execute function private.keep_house_owner();

-- Remove expenses (and, by cascade, their lines) before the house's other rows, so that the
-- "room or material in use" foreign keys do not block deleting a whole house.
-- Runs as the caller: RLS still applies.
create function private.delete_house_expenses()
returns trigger
language plpgsql set search_path = ''
as $$
begin
    delete from public.expenses e where e.house_id = old.id;
    return old;
end
$$;

create trigger houses_delete_expenses
    before delete on public.houses
    for each row execute function private.delete_house_expenses();

-- ---------------------------------------------------------------------------
-- Privileges. RLS does not cover TRUNCATE, and column grants keep identity columns
-- (id, house_id, user_id, created_by, created_at) from being changed after insert.
-- ---------------------------------------------------------------------------

revoke all on
    public.houses, public.house_members, public.rooms, public.materials,
    public.expenses, public.expense_lines, public.attachments
from anon, authenticated;

grant select, insert, delete on
    public.houses, public.house_members, public.rooms, public.materials,
    public.expenses, public.expense_lines, public.attachments
to authenticated;

grant update (name, budget)          on public.houses        to authenticated;
grant update (role)                  on public.house_members to authenticated;
grant update (name, budget)          on public.rooms         to authenticated;
grant update (name)                  on public.materials     to authenticated;
grant update (spent_on, supplier, note) on public.expenses   to authenticated;
grant update (expense_id, room_id, kind, material_id, description,
              net_amount, vat_rate, vat_amount)
                                     on public.expense_lines to authenticated;
grant update (storage_path, mime_type) on public.attachments to authenticated;

-- ---------------------------------------------------------------------------
-- Policies
-- ---------------------------------------------------------------------------

-- houses. The second branch lets INSERT ... RETURNING work: that check runs before the
-- owner trigger, when the house has no members yet. An existing house always has one.
create policy houses_select on public.houses for select to authenticated
    using (
        id in (select private.member_house_ids())
        or (created_by = (select auth.uid()) and not private.house_has_members(id))
    );
create policy houses_insert on public.houses for insert to authenticated
    with check (created_by = (select auth.uid()));
create policy houses_update on public.houses for update to authenticated
    using (id in (select private.writer_house_ids()))
    with check (id in (select private.writer_house_ids()));
create policy houses_delete on public.houses for delete to authenticated
    using (id in (select private.owner_house_ids()));

-- house_members: members see each other, only owners manage.
create policy house_members_select on public.house_members for select to authenticated
    using (house_id in (select private.member_house_ids()));
create policy house_members_insert on public.house_members for insert to authenticated
    with check (house_id in (select private.owner_house_ids()));
create policy house_members_update on public.house_members for update to authenticated
    using (house_id in (select private.owner_house_ids()))
    with check (house_id in (select private.owner_house_ids()));
create policy house_members_delete on public.house_members for delete to authenticated
    using (house_id in (select private.owner_house_ids()));

-- House content: members read, owners and editors write.
do $$
declare
    t text;
begin
    foreach t in array array['rooms', 'materials', 'expenses', 'expense_lines', 'attachments']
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
