-- Where a comparable house is, to show it on a map.
alter table public.comparables
    add column location text not null default '' check (length(location) <= 300);
