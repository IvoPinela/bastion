-- T006: isolation tests. Run the whole file at once, after all migrations.
-- Everything happens in one transaction that is rolled back, so no data is kept.
-- Success: the last result is "ALL ISOLATION TESTS PASSED".
-- Failure: the script stops with an error starting with "FAIL".
begin;

create schema isolation_tests;
grant usage on schema isolation_tests to anon, authenticated;

create function isolation_tests.login(user_id uuid) returns void
language sql
as $$
    select set_config('request.jwt.claims',
                      json_build_object('sub', user_id, 'role', 'authenticated')::text, true);
    select set_config('request.jwt.claim.sub', user_id::text, true);
    select set_config('role', 'authenticated', true);
$$;

-- Runs a statement as the current role and checks how many rows it returned or changed.
create function isolation_tests.expect_rows(statement text, expected bigint, label text)
returns void language plpgsql
as $$
declare
    actual bigint;
begin
    execute statement;
    get diagnostics actual = row_count;
    if actual <> expected then
        raise exception 'FAIL: % (expected % rows, got %)', label, expected, actual;
    end if;
end
$$;

-- Runs a statement that must fail with the given SQLSTATE.
create function isolation_tests.expect_error(statement text, expected text, label text)
returns void language plpgsql
as $$
begin
    begin
        execute statement;
    exception when others then
        if sqlstate = expected then
            return;
        end if;
        raise exception 'FAIL: % (expected SQLSTATE %, got %: %)', label, expected, sqlstate, sqlerrm;
    end;
    raise exception 'FAIL: % (expected SQLSTATE %, but it succeeded)', label, expected;
end
$$;

grant execute on all functions in schema isolation_tests to anon, authenticated;

insert into auth.users (id, email) values
    ('aaaaaaaa-0000-4000-8000-000000000001', 'a@isolation.test'),
    ('bbbbbbbb-0000-4000-8000-000000000002', 'b@isolation.test'),
    ('cccccccc-0000-4000-8000-000000000003', 'viewer@isolation.test'),
    ('dddddddd-0000-4000-8000-000000000004', 'editor@isolation.test');

-- ---------------------------------------------------------------------------
-- Setup: A builds a house through RLS; the creator becomes owner
-- ---------------------------------------------------------------------------
select isolation_tests.login('aaaaaaaa-0000-4000-8000-000000000001');
select isolation_tests.expect_rows($q$insert into public.houses (id, name, budget) values ('a0000000-0000-4000-8000-00000000000a', 'House A', 1000) returning id$q$, 1,
    'A can create a house and read it back');
select isolation_tests.expect_rows($q$select 1 from public.house_members where house_id = 'a0000000-0000-4000-8000-00000000000a' and user_id = 'aaaaaaaa-0000-4000-8000-000000000001' and role = 'owner'$q$, 1,
    'creator is owner');
select isolation_tests.expect_rows($q$insert into public.house_members (house_id, user_id, role) values ('a0000000-0000-4000-8000-00000000000a', 'cccccccc-0000-4000-8000-000000000003', 'viewer'), ('a0000000-0000-4000-8000-00000000000a', 'dddddddd-0000-4000-8000-000000000004', 'editor')$q$, 2,
    'owner can add members');
select isolation_tests.expect_rows($q$insert into public.rooms (id, house_id, name, budget) values ('a1000000-0000-4000-8000-00000000000a', 'a0000000-0000-4000-8000-00000000000a', 'Kitchen', 500)$q$, 1,
    'owner adds a room');
select isolation_tests.expect_rows($q$insert into public.materials (id, house_id, name) values ('a2000000-0000-4000-8000-00000000000a', 'a0000000-0000-4000-8000-00000000000a', 'Tile')$q$, 1,
    'owner adds a material');
select isolation_tests.expect_rows($q$insert into public.expenses (id, house_id, spent_on, supplier) values ('a3000000-0000-4000-8000-00000000000a', 'a0000000-0000-4000-8000-00000000000a', '2026-12-30', 'Supplier')$q$, 1,
    'owner adds an expense');
select isolation_tests.expect_rows($q$insert into public.expense_lines (id, house_id, expense_id, room_id, kind, material_id, net_amount, vat_rate, vat_amount) values ('a4000000-0000-4000-8000-00000000000a', 'a0000000-0000-4000-8000-00000000000a', 'a3000000-0000-4000-8000-00000000000a', 'a1000000-0000-4000-8000-00000000000a', 'material', 'a2000000-0000-4000-8000-00000000000a', 100, 23, 23)$q$, 1,
    'owner adds a line');
select isolation_tests.expect_rows($q$insert into public.attachments (id, house_id, expense_id, storage_path, mime_type) values ('a5000000-0000-4000-8000-00000000000a', 'a0000000-0000-4000-8000-00000000000a', 'a3000000-0000-4000-8000-00000000000a', 'a0000000-0000-4000-8000-00000000000a/a3000000-0000-4000-8000-00000000000a/invoice.pdf', 'application/pdf')$q$, 1,
    'owner adds an attachment');
select isolation_tests.expect_rows($q$insert into storage.objects (bucket_id, name) values ('attachments', 'a0000000-0000-4000-8000-00000000000a/a3000000-0000-4000-8000-00000000000a/invoice.pdf')$q$, 1,
    'owner uploads a file');
select isolation_tests.login('bbbbbbbb-0000-4000-8000-000000000002');
select isolation_tests.expect_rows($q$insert into public.houses (id, name) values ('b0000000-0000-4000-8000-00000000000b', 'House B') returning id$q$, 1,
    'B can create a house');
select isolation_tests.expect_rows($q$insert into public.rooms (id, house_id, name) values ('b1000000-0000-4000-8000-00000000000b', 'b0000000-0000-4000-8000-00000000000b', 'Office')$q$, 1,
    'B adds a room');
select isolation_tests.expect_rows($q$insert into public.expenses (id, house_id, spent_on, supplier) values ('b3000000-0000-4000-8000-00000000000b', 'b0000000-0000-4000-8000-00000000000b', '2026-12-30', 'Supplier')$q$, 1,
    'B adds an expense');

-- ---------------------------------------------------------------------------
-- B cannot read house A
-- ---------------------------------------------------------------------------
select isolation_tests.expect_rows($q$select 1 from public.houses where id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'B reads house A');
select isolation_tests.expect_rows($q$select 1 from public.house_members where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'B reads house_members of A');
select isolation_tests.expect_rows($q$select 1 from public.rooms where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'B reads rooms of A');
select isolation_tests.expect_rows($q$select 1 from public.materials where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'B reads materials of A');
select isolation_tests.expect_rows($q$select 1 from public.expenses where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'B reads expenses of A');
select isolation_tests.expect_rows($q$select 1 from public.expense_lines where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'B reads expense_lines of A');
select isolation_tests.expect_rows($q$select 1 from public.attachments where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'B reads attachments of A');
select isolation_tests.expect_rows($q$select 1 from storage.objects where bucket_id = 'attachments' and name = 'a0000000-0000-4000-8000-00000000000a/a3000000-0000-4000-8000-00000000000a/invoice.pdf'$q$, 0,
    'B reads a file of A');

-- ---------------------------------------------------------------------------
-- B cannot write to house A
-- ---------------------------------------------------------------------------
-- Newer Supabase versions block SQL deletes on storage tables unless this is set.
select set_config('storage.allow_delete_query', 'true', true);
select isolation_tests.expect_error($q$insert into public.house_members (house_id, user_id, role) values ('a0000000-0000-4000-8000-00000000000a', 'bbbbbbbb-0000-4000-8000-000000000002', 'owner')$q$, '42501',
    'B adds a member');
select isolation_tests.expect_error($q$insert into public.rooms (house_id, name) values ('a0000000-0000-4000-8000-00000000000a', 'Intruder')$q$, '42501',
    'B inserts a room');
select isolation_tests.expect_error($q$insert into public.materials (house_id, name) values ('a0000000-0000-4000-8000-00000000000a', 'Intruder')$q$, '42501',
    'B inserts a material');
select isolation_tests.expect_error($q$insert into public.expenses (house_id, spent_on, supplier) values ('a0000000-0000-4000-8000-00000000000a', '2026-12-30', 'Intruder')$q$, '42501',
    'B inserts an expense');
select isolation_tests.expect_error($q$insert into public.expense_lines (house_id, expense_id, kind, net_amount, vat_rate, vat_amount) values ('a0000000-0000-4000-8000-00000000000a', 'a3000000-0000-4000-8000-00000000000a', 'other', 1, 0, 0)$q$, '42501',
    'B inserts a line');
select isolation_tests.expect_error($q$insert into public.attachments (house_id, expense_id, storage_path, mime_type) values ('a0000000-0000-4000-8000-00000000000a', 'a3000000-0000-4000-8000-00000000000a', 'a0000000-0000-4000-8000-00000000000a/a3000000-0000-4000-8000-00000000000a/x.pdf', 'application/pdf')$q$, '42501',
    'B inserts an attachment');
select isolation_tests.expect_error($q$insert into storage.objects (bucket_id, name) values ('attachments', 'a0000000-0000-4000-8000-00000000000a/a3000000-0000-4000-8000-00000000000a/x.pdf')$q$, '42501',
    'B uploads a file');
select isolation_tests.expect_rows($q$update public.houses set name = 'Changed' where id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'B updates the house');
select isolation_tests.expect_rows($q$update public.house_members set role = 'owner' where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'B changes roles');
select isolation_tests.expect_rows($q$update public.rooms set name = 'Changed' where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'B updates rooms');
select isolation_tests.expect_rows($q$update public.materials set name = 'Changed' where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'B updates materials');
select isolation_tests.expect_rows($q$update public.expenses set note = 'Changed' where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'B updates expenses');
select isolation_tests.expect_rows($q$update public.expense_lines set net_amount = 1 where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'B updates expense_lines');
select isolation_tests.expect_rows($q$update public.attachments set mime_type = 'image/png' where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'B updates attachments');
select isolation_tests.expect_rows($q$update storage.objects set name = name where bucket_id = 'attachments' and name = 'a0000000-0000-4000-8000-00000000000a/a3000000-0000-4000-8000-00000000000a/invoice.pdf'$q$, 0,
    'B updates a file');
select isolation_tests.expect_rows($q$delete from public.attachments where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'B deletes attachments');
select isolation_tests.expect_rows($q$delete from public.expense_lines where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'B deletes expense_lines');
select isolation_tests.expect_rows($q$delete from public.expenses where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'B deletes expenses');
select isolation_tests.expect_rows($q$delete from public.materials where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'B deletes materials');
select isolation_tests.expect_rows($q$delete from public.rooms where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'B deletes rooms');
select isolation_tests.expect_rows($q$delete from public.house_members where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'B deletes house_members');
select isolation_tests.expect_rows($q$delete from public.houses where id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'B deletes the house');
select isolation_tests.expect_rows($q$delete from storage.objects where bucket_id = 'attachments' and name = 'a0000000-0000-4000-8000-00000000000a/a3000000-0000-4000-8000-00000000000a/invoice.pdf'$q$, 0,
    'B deletes a file');
select isolation_tests.expect_error($q$insert into public.houses (name, created_by) values ('Forged', 'aaaaaaaa-0000-4000-8000-000000000001')$q$, '42501',
    'B creates a house in the name of A');

-- ---------------------------------------------------------------------------
-- B cannot link rows of house B to rows of house A
-- ---------------------------------------------------------------------------
select isolation_tests.expect_error($q$insert into public.expense_lines (house_id, expense_id, kind, net_amount, vat_rate, vat_amount) values ('b0000000-0000-4000-8000-00000000000b', 'a3000000-0000-4000-8000-00000000000a', 'other', 1, 0, 0)$q$, '23503',
    'line of B on an expense of A');
select isolation_tests.expect_error($q$insert into public.expense_lines (house_id, expense_id, room_id, kind, net_amount, vat_rate, vat_amount) values ('b0000000-0000-4000-8000-00000000000b', 'b3000000-0000-4000-8000-00000000000b', 'a1000000-0000-4000-8000-00000000000a', 'other', 1, 0, 0)$q$, '23503',
    'line of B on a room of A');
select isolation_tests.expect_error($q$insert into public.expense_lines (house_id, expense_id, material_id, kind, net_amount, vat_rate, vat_amount) values ('b0000000-0000-4000-8000-00000000000b', 'b3000000-0000-4000-8000-00000000000b', 'a2000000-0000-4000-8000-00000000000a', 'other', 1, 0, 0)$q$, '23503',
    'line of B with a material of A');
select isolation_tests.expect_error($q$insert into public.attachments (house_id, expense_id, storage_path, mime_type) values ('b0000000-0000-4000-8000-00000000000b', 'b3000000-0000-4000-8000-00000000000b', 'a0000000-0000-4000-8000-00000000000a/a3000000-0000-4000-8000-00000000000a/x.pdf', 'application/pdf')$q$, '23514',
    'attachment of B pointing at a file of A');
select isolation_tests.expect_error($q$insert into storage.objects (bucket_id, name) values ('attachments', 'b0000000-0000-4000-8000-00000000000b/a3000000-0000-4000-8000-00000000000a/x.pdf')$q$, '42501',
    'upload of B under an expense of A');
select isolation_tests.expect_error($q$insert into storage.objects (bucket_id, name) values ('attachments', 'loose-file.pdf')$q$, '42501',
    'upload outside the path convention');

-- ---------------------------------------------------------------------------
-- A viewer reads house A but cannot write
-- ---------------------------------------------------------------------------
select isolation_tests.login('cccccccc-0000-4000-8000-000000000003');
select isolation_tests.expect_rows($q$select 1 from public.houses where id = 'a0000000-0000-4000-8000-00000000000a'$q$, 1,
    'viewer reads the house');
select isolation_tests.expect_rows($q$select 1 from public.house_members where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 3,
    'viewer reads the members');
select isolation_tests.expect_rows($q$select 1 from public.rooms where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 1,
    'viewer reads rooms');
select isolation_tests.expect_rows($q$select 1 from public.materials where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 1,
    'viewer reads materials');
select isolation_tests.expect_rows($q$select 1 from public.expenses where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 1,
    'viewer reads expenses');
select isolation_tests.expect_rows($q$select 1 from public.expense_lines where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 1,
    'viewer reads expense_lines');
select isolation_tests.expect_rows($q$select 1 from public.attachments where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 1,
    'viewer reads attachments');
select isolation_tests.expect_rows($q$select 1 from storage.objects where bucket_id = 'attachments' and name = 'a0000000-0000-4000-8000-00000000000a/a3000000-0000-4000-8000-00000000000a/invoice.pdf'$q$, 1,
    'viewer reads the file');
select isolation_tests.expect_error($q$insert into public.house_members (house_id, user_id, role) values ('a0000000-0000-4000-8000-00000000000a', 'bbbbbbbb-0000-4000-8000-000000000002', 'owner')$q$, '42501',
    'viewer adds a member');
select isolation_tests.expect_error($q$insert into public.rooms (house_id, name) values ('a0000000-0000-4000-8000-00000000000a', 'Intruder')$q$, '42501',
    'viewer inserts a room');
select isolation_tests.expect_error($q$insert into public.materials (house_id, name) values ('a0000000-0000-4000-8000-00000000000a', 'Intruder')$q$, '42501',
    'viewer inserts a material');
select isolation_tests.expect_error($q$insert into public.expenses (house_id, spent_on, supplier) values ('a0000000-0000-4000-8000-00000000000a', '2026-12-30', 'Intruder')$q$, '42501',
    'viewer inserts an expense');
select isolation_tests.expect_error($q$insert into public.expense_lines (house_id, expense_id, kind, net_amount, vat_rate, vat_amount) values ('a0000000-0000-4000-8000-00000000000a', 'a3000000-0000-4000-8000-00000000000a', 'other', 1, 0, 0)$q$, '42501',
    'viewer inserts a line');
select isolation_tests.expect_error($q$insert into public.attachments (house_id, expense_id, storage_path, mime_type) values ('a0000000-0000-4000-8000-00000000000a', 'a3000000-0000-4000-8000-00000000000a', 'a0000000-0000-4000-8000-00000000000a/a3000000-0000-4000-8000-00000000000a/x.pdf', 'application/pdf')$q$, '42501',
    'viewer inserts an attachment');
select isolation_tests.expect_error($q$insert into storage.objects (bucket_id, name) values ('attachments', 'a0000000-0000-4000-8000-00000000000a/a3000000-0000-4000-8000-00000000000a/x.pdf')$q$, '42501',
    'viewer uploads a file');
select isolation_tests.expect_rows($q$update public.houses set name = 'Changed' where id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'viewer updates the house');
select isolation_tests.expect_rows($q$update public.house_members set role = 'owner' where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'viewer changes roles');
select isolation_tests.expect_rows($q$update public.rooms set name = 'Changed' where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'viewer updates rooms');
select isolation_tests.expect_rows($q$update public.materials set name = 'Changed' where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'viewer updates materials');
select isolation_tests.expect_rows($q$update public.expenses set note = 'Changed' where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'viewer updates expenses');
select isolation_tests.expect_rows($q$update public.expense_lines set net_amount = 1 where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'viewer updates expense_lines');
select isolation_tests.expect_rows($q$update public.attachments set mime_type = 'image/png' where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'viewer updates attachments');
select isolation_tests.expect_rows($q$update storage.objects set name = name where bucket_id = 'attachments' and name = 'a0000000-0000-4000-8000-00000000000a/a3000000-0000-4000-8000-00000000000a/invoice.pdf'$q$, 0,
    'viewer updates a file');
select isolation_tests.expect_rows($q$delete from public.attachments where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'viewer deletes attachments');
select isolation_tests.expect_rows($q$delete from public.expense_lines where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'viewer deletes expense_lines');
select isolation_tests.expect_rows($q$delete from public.expenses where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'viewer deletes expenses');
select isolation_tests.expect_rows($q$delete from public.materials where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'viewer deletes materials');
select isolation_tests.expect_rows($q$delete from public.rooms where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'viewer deletes rooms');
select isolation_tests.expect_rows($q$delete from public.house_members where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'viewer deletes house_members');
select isolation_tests.expect_rows($q$delete from public.houses where id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'viewer deletes the house');
select isolation_tests.expect_rows($q$delete from storage.objects where bucket_id = 'attachments' and name = 'a0000000-0000-4000-8000-00000000000a/a3000000-0000-4000-8000-00000000000a/invoice.pdf'$q$, 0,
    'viewer deletes a file');

-- ---------------------------------------------------------------------------
-- An editor writes content but cannot manage members or delete the house
-- ---------------------------------------------------------------------------
select isolation_tests.login('dddddddd-0000-4000-8000-000000000004');
select isolation_tests.expect_rows($q$insert into public.rooms (house_id, name) values ('a0000000-0000-4000-8000-00000000000a', 'Bathroom')$q$, 1,
    'editor adds a room');
select isolation_tests.expect_rows($q$update public.houses set budget = 2000 where id = 'a0000000-0000-4000-8000-00000000000a'$q$, 1,
    'editor updates the house budget');
select isolation_tests.expect_error($q$insert into public.house_members (house_id, user_id, role) values ('a0000000-0000-4000-8000-00000000000a', 'bbbbbbbb-0000-4000-8000-000000000002', 'viewer')$q$, '42501',
    'editor adds a member');
select isolation_tests.expect_rows($q$update public.house_members set role = 'owner' where house_id = 'a0000000-0000-4000-8000-00000000000a' and user_id = 'dddddddd-0000-4000-8000-000000000004'$q$, 0,
    'editor promotes themself');
select isolation_tests.expect_rows($q$delete from public.houses where id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'editor deletes the house');
select isolation_tests.expect_error($q$update public.rooms set house_id = 'b0000000-0000-4000-8000-00000000000b' where id = 'a1000000-0000-4000-8000-00000000000a'$q$, '42501',
    'house_id cannot be changed');

-- ---------------------------------------------------------------------------
-- Signed-out clients get nothing
-- ---------------------------------------------------------------------------
reset role;
select set_config('request.jwt.claims', '', true), set_config('request.jwt.claim.sub', '', true);
set local role anon;
select isolation_tests.expect_error($q$select 1 from public.houses$q$, '42501',
    'anon reads houses');
select isolation_tests.expect_error($q$select 1 from public.house_members$q$, '42501',
    'anon reads house_members');
select isolation_tests.expect_error($q$select 1 from public.rooms$q$, '42501',
    'anon reads rooms');
select isolation_tests.expect_error($q$select 1 from public.materials$q$, '42501',
    'anon reads materials');
select isolation_tests.expect_error($q$select 1 from public.expenses$q$, '42501',
    'anon reads expenses');
select isolation_tests.expect_error($q$select 1 from public.expense_lines$q$, '42501',
    'anon reads expense_lines');
select isolation_tests.expect_error($q$select 1 from public.attachments$q$, '42501',
    'anon reads attachments');
select isolation_tests.expect_rows($q$select 1 from storage.objects where bucket_id = 'attachments'$q$, 0,
    'anon reads files');
reset role;

-- ---------------------------------------------------------------------------
-- Integrity rules
-- ---------------------------------------------------------------------------
select isolation_tests.login('aaaaaaaa-0000-4000-8000-000000000001');
select isolation_tests.expect_error($q$delete from public.rooms where id = 'a1000000-0000-4000-8000-00000000000a'$q$, '23503',
    'deleting a room with expenses is refused');
select isolation_tests.expect_error($q$delete from public.materials where id = 'a2000000-0000-4000-8000-00000000000a'$q$, '23503',
    'deleting a material in use is refused');
select isolation_tests.expect_error($q$update public.expense_lines set net_amount = 0 where id = 'a4000000-0000-4000-8000-00000000000a'$q$, '23514',
    'zero amount is refused');
select isolation_tests.expect_error($q$update public.expense_lines set net_amount = -1 where id = 'a4000000-0000-4000-8000-00000000000a'$q$, '23514',
    'negative amount is refused');
select isolation_tests.expect_error($q$update public.expense_lines set net_amount = 'NaN' where id = 'a4000000-0000-4000-8000-00000000000a'$q$, '23514',
    'NaN amount is refused');
select isolation_tests.expect_error($q$update public.expense_lines set net_amount = null where id = 'a4000000-0000-4000-8000-00000000000a'$q$, '23502',
    'missing amount is refused');
select isolation_tests.expect_error($q$delete from public.house_members where house_id = 'a0000000-0000-4000-8000-00000000000a' and user_id = 'aaaaaaaa-0000-4000-8000-000000000001'$q$, '23514',
    'the last owner cannot leave');
select isolation_tests.expect_error($q$update public.house_members set role = 'viewer' where house_id = 'a0000000-0000-4000-8000-00000000000a' and user_id = 'aaaaaaaa-0000-4000-8000-000000000001'$q$, '23514',
    'the last owner cannot be demoted');
select isolation_tests.expect_rows($q$update public.house_members set role = 'owner' where house_id = 'a0000000-0000-4000-8000-00000000000a' and user_id = 'dddddddd-0000-4000-8000-000000000004'$q$, 1,
    'a second owner can be added');
select isolation_tests.expect_rows($q$update public.house_members set role = 'editor' where house_id = 'a0000000-0000-4000-8000-00000000000a' and user_id = 'dddddddd-0000-4000-8000-000000000004'$q$, 1,
    'an owner can be demoted while another remains');
reset role;
select isolation_tests.expect_error($q$delete from auth.users where id = 'aaaaaaaa-0000-4000-8000-000000000001'$q$, '23514',
    'deleting the account of a sole owner is refused');

-- ---------------------------------------------------------------------------
-- The owner can delete the whole house, including rooms and materials in use
-- ---------------------------------------------------------------------------
select isolation_tests.login('aaaaaaaa-0000-4000-8000-000000000001');
select isolation_tests.expect_rows($q$delete from public.houses where id = 'a0000000-0000-4000-8000-00000000000a'$q$, 1,
    'owner deletes the house');
reset role;
select isolation_tests.expect_rows($q$select 1 from public.house_members where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'house_members removed with the house');
select isolation_tests.expect_rows($q$select 1 from public.rooms where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'rooms removed with the house');
select isolation_tests.expect_rows($q$select 1 from public.materials where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'materials removed with the house');
select isolation_tests.expect_rows($q$select 1 from public.expenses where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'expenses removed with the house');
select isolation_tests.expect_rows($q$select 1 from public.expense_lines where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'expense_lines removed with the house');
select isolation_tests.expect_rows($q$select 1 from public.attachments where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'attachments removed with the house');

-- ---------------------------------------------------------------------------
-- Every table in public has RLS enabled
-- ---------------------------------------------------------------------------
select isolation_tests.expect_rows($q$select 1 from pg_catalog.pg_class c join pg_catalog.pg_namespace n on n.oid = c.relnamespace where n.nspname = 'public' and c.relkind in ('r', 'p') and not c.relrowsecurity$q$, 0,
    'a public table has no RLS');

rollback;

select 'ALL ISOLATION TESTS PASSED' as result;
