# Supabase

Database schema, access rules and isolation tests (tasks T004, T005, T006).

```
migrations/20261230000001_tables.sql    tables, constraints, indexes
migrations/20261230000002_rls.sql       privileges, triggers, Row Level Security
migrations/20261230000003_storage.sql   private "attachments" bucket and its policies
tests/001_isolation.sql                 isolation and integrity tests
```

## Apply the migrations

1. Open your project in the Supabase dashboard and go to **SQL Editor**.
2. For each file in `migrations/`, in filename order: open a new query, paste the whole file
   and press **Run**.

Each file is one transaction, so a failure leaves nothing from that file behind. Migrations are
meant to run once. After they have been applied somewhere, add a new file instead of editing one.

## Run the tests

1. Use a development project, not one with real data.
2. Paste the whole of `tests/001_isolation.sql` into a new query, with no text selected, and
   press **Run**.

The result `ALL ISOLATION TESTS PASSED` means success. Otherwise the run stops at the first
error; messages starting with `FAIL` name the broken rule. The test rolls everything back. If
the editor then reports an aborted transaction, run `rollback;`.

The tests exercise the database policies. They do not call the Storage HTTP API or signed URLs.

## Notes for the application

- File keys are `house_id/expense_id/<file name>` with lowercase UUIDs, in the `attachments`
  bucket (10 MiB; PDF, JPEG, PNG, WebP, HEIC). Create the expense before uploading.
- The API sends `vat_amount`; the database does not compute it.
- Identity columns (`id`, `house_id`, `user_id`, `created_by`, `created_at`) cannot be updated.
  Do not include them in update or upsert payloads.
- Deleting a house, expense or attachment row does not delete the stored file. Remove files
  through the Storage API, before deleting the house (afterwards nobody has access to them).
- The only owner of a house cannot be removed, demoted or have their account deleted.
  Add another owner or delete the house first.
