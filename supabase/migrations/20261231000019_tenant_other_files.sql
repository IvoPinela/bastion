-- A place for the other important papers of a tenancy.
begin;

alter table public.tenant_files drop constraint tenant_files_phase_check;
alter table public.tenant_files add constraint tenant_files_phase_check
    check (phase in ('before', 'after', 'deposit', 'contract', 'other'));

commit;
