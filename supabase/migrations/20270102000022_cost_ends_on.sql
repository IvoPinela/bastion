-- When an insurance (or another fixed cost) ends, to warn the owner in time.
alter table public.fixed_costs add column ends_on date;

-- So that the API sees the new column at once.
notify pgrst, 'reload schema';
