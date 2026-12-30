# Supabase

Database schema, access rules and isolation tests (tasks T004, T005, T006, and
`specs/003-network-monitoring` work package A).

```
migrations/20261230000001_tables.sql    tables, constraints, indexes
migrations/20261230000002_rls.sql       privileges, triggers, Row Level Security
migrations/20261230000003_storage.sql   private "attachments" bucket and its policies
migrations/20261230000004_monitoring.sql  scanners, devices, ports, alerts, scanner functions
tests/001_isolation.sql                 isolation and integrity tests
tests/002_monitoring.sql                monitoring isolation and token abuse tests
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

`tests/002_monitoring.sql` runs the same way; success is `ALL MONITORING TESTS PASSED`.

## Network monitoring

- `scanners.token_hash` is the hex SHA-256 of the token. Clients can insert it (owners only) but
  never read it, so list the columns explicitly: `select *` on `scanners` is refused.
  Tokens must be 32 to 256 characters.
- Revocation (`revoked_at`) is permanent. Only owners manage scanners.
- Owners and editors can name, place, mark as known and delete devices, and acknowledge alerts.
  Devices, ports and alerts are created only by `submit_scan`.
- `scanner_state` and `submit_scan` are called with the anon (publishable) key, not with a user
  session. Error codes: `28000` unknown or revoked token, `22023` invalid input,
  `54000` limit exceeded.
- MAC addresses are stored and returned lowercase with `:`. Compare them in that form.
- Every device needs `mac`, a private IPv4 `ip` and a `ports` array. `scanned_at` needs a time
  zone and must be at most 30 days old. A device already updated by a newer scan is skipped.
- Limits per scan: 2 MiB, 1024 devices, 8192 ports, 2048 alerts. Per house: 4096 devices,
  50000 ports, 10000 unacknowledged alerts.

The Supabase security advisor warns that `anon` can execute these two `security definer`
functions. That is intended: the token check is their access control.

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
