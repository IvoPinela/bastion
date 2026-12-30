-- T005 (part 2): private bucket for invoices and photos.
-- Object keys: house_id/expense_id/<file name>, with lowercase UUIDs.
begin;

insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values (
    'attachments', 'attachments', false, 10485760,  -- 10 MiB
    array['application/pdf', 'image/jpeg', 'image/png', 'image/webp', 'image/heic']
)
on conflict (id) do update set
    public = excluded.public,
    file_size_limit = excluded.file_size_limit,
    allowed_mime_types = excluded.allowed_mime_types;

-- Both return null for a malformed key, which every policy then rejects.
create function private.object_house_id(object_name text)
returns uuid
language sql immutable set search_path = ''
as $$
    select case when object_name ~
        '^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}/[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}/.+$'
        then split_part(object_name, '/', 1)::uuid end
$$;

create function private.object_expense_id(object_name text)
returns uuid
language sql immutable set search_path = ''
as $$
    select case when private.object_house_id(object_name) is not null
        then split_part(object_name, '/', 2)::uuid end
$$;

revoke all on function private.object_house_id(text)   from public;
revoke all on function private.object_expense_id(text) from public;
grant execute on function private.object_house_id(text)   to authenticated;
grant execute on function private.object_expense_id(text) to authenticated;

create policy attachments_objects_select on storage.objects for select to authenticated
    using (
        bucket_id = 'attachments'
        and private.object_house_id(name) in (select private.member_house_ids())
    );

-- Uploading also requires the expense to exist in that house.
create policy attachments_objects_insert on storage.objects for insert to authenticated
    with check (
        bucket_id = 'attachments'
        and private.object_house_id(name) in (select private.writer_house_ids())
        and exists (
            select 1 from public.expenses e
            where e.house_id = private.object_house_id(objects.name)
              and e.id = private.object_expense_id(objects.name)
        )
    );

create policy attachments_objects_update on storage.objects for update to authenticated
    using (
        bucket_id = 'attachments'
        and private.object_house_id(name) in (select private.writer_house_ids())
    )
    with check (
        bucket_id = 'attachments'
        and private.object_house_id(name) in (select private.writer_house_ids())
        and exists (
            select 1 from public.expenses e
            where e.house_id = private.object_house_id(objects.name)
              and e.id = private.object_expense_id(objects.name)
        )
    );

-- No expense check here, so files left behind by a deleted expense can still be removed.
create policy attachments_objects_delete on storage.objects for delete to authenticated
    using (
        bucket_id = 'attachments'
        and private.object_house_id(name) in (select private.writer_house_ids())
    );

commit;
