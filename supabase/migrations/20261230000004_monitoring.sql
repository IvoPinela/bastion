-- Home network monitoring (specs/003-network-monitoring): scanners, devices, ports, alerts,
-- access rules and the two functions a scanner calls. Additive only.
begin;

-- ---------------------------------------------------------------------------
-- Tables
-- ---------------------------------------------------------------------------

create table public.scanners (
    id            uuid primary key default gen_random_uuid(),
    house_id      uuid not null references public.houses (id) on delete cascade,
    name          text not null check (btrim(name) <> '' and length(name) <= 100),
    -- Hex SHA-256 of the token. The token itself is never stored.
    token_hash    text not null unique check (token_hash ~ '^[0-9a-f]{64}$'),
    revoked_at    timestamptz,
    last_seen_at  timestamptz,
    created_at    timestamptz not null default now(),
    unique (house_id, id)
);

-- hostname, vendor, service and alert messages come from the network: untrusted data.
create table public.devices (
    id             uuid primary key default gen_random_uuid(),
    house_id       uuid not null references public.houses (id) on delete cascade,
    mac            text not null check (mac ~ '^[0-9a-f]{2}(:[0-9a-f]{2}){5}$'),
    ip             inet not null,
    hostname       text check (length(hostname) <= 255),
    vendor         text check (length(vendor) <= 128),
    name           text check (btrim(name) <> '' and length(name) <= 100),
    room_id        uuid,
    known          boolean not null default false,
    first_seen_at  timestamptz not null default now(),
    last_seen_at   timestamptz not null default now(),
    unique (house_id, id),
    unique (house_id, mac),
    -- Deleting a room only unassigns its devices.
    foreign key (house_id, room_id) references public.rooms (house_id, id)
        on delete set null (room_id)
);
create index devices_house_room_idx on public.devices (house_id, room_id);

create table public.device_ports (
    id             uuid primary key default gen_random_uuid(),
    house_id       uuid not null,
    device_id      uuid not null,
    port           integer not null check (port between 1 and 65535),
    protocol       text not null check (protocol in ('tcp', 'udp')),
    service        text check (length(service) <= 128),
    open           boolean not null default true,
    first_seen_at  timestamptz not null default now(),
    last_seen_at   timestamptz not null default now(),
    unique (device_id, protocol, port),
    foreign key (house_id, device_id)
        references public.devices (house_id, id) on delete cascade
);
create index device_ports_house_device_idx on public.device_ports (house_id, device_id);

create table public.alerts (
    id               uuid primary key default gen_random_uuid(),
    house_id         uuid not null,
    device_id        uuid not null,
    kind             text not null check (kind in ('new_device', 'new_port', 'risky_port')),
    severity         text not null check (severity in ('info', 'warning', 'critical')),
    message          text not null check (btrim(message) <> '' and length(message) <= 500),
    created_at       timestamptz not null default now(),
    acknowledged_at  timestamptz,
    foreign key (house_id, device_id)
        references public.devices (house_id, id) on delete cascade
);
create index alerts_house_created_idx on public.alerts (house_id, created_at desc);
create index alerts_house_device_idx on public.alerts (house_id, device_id);

alter table public.scanners     enable row level security;
alter table public.devices      enable row level security;
alter table public.device_ports enable row level security;
alter table public.alerts       enable row level security;

-- ---------------------------------------------------------------------------
-- Privileges. token_hash can be written when a scanner is registered and never read back.
-- Devices, ports and alerts are created only through submit_scan.
-- ---------------------------------------------------------------------------

revoke all on
    public.scanners, public.devices, public.device_ports, public.alerts
from anon, authenticated;

grant select (id, house_id, name, revoked_at, last_seen_at, created_at)
                                        on public.scanners to authenticated;
grant insert (id, house_id, name, token_hash)
                                        on public.scanners to authenticated;
grant update (name, revoked_at)         on public.scanners to authenticated;
grant delete                            on public.scanners to authenticated;

grant select, delete                    on public.devices to authenticated;
grant update (name, room_id, known)     on public.devices to authenticated;
grant select                            on public.device_ports to authenticated;
grant select                            on public.alerts to authenticated;
grant update (acknowledged_at)          on public.alerts to authenticated;

-- ---------------------------------------------------------------------------
-- Policies: members read; owners manage scanners; owners and editors manage findings.
-- ---------------------------------------------------------------------------

create policy scanners_select on public.scanners for select to authenticated
    using (house_id in (select private.member_house_ids()));
create policy scanners_insert on public.scanners for insert to authenticated
    with check (house_id in (select private.owner_house_ids()));
-- Revocation is permanent: a revoked scanner cannot be updated again.
create policy scanners_update on public.scanners for update to authenticated
    using (house_id in (select private.owner_house_ids()) and revoked_at is null)
    with check (house_id in (select private.owner_house_ids()));
create policy scanners_delete on public.scanners for delete to authenticated
    using (house_id in (select private.owner_house_ids()));

create policy devices_select on public.devices for select to authenticated
    using (house_id in (select private.member_house_ids()));
create policy devices_update on public.devices for update to authenticated
    using (house_id in (select private.writer_house_ids()))
    with check (house_id in (select private.writer_house_ids()));
create policy devices_delete on public.devices for delete to authenticated
    using (house_id in (select private.writer_house_ids()));

create policy device_ports_select on public.device_ports for select to authenticated
    using (house_id in (select private.member_house_ids()));

create policy alerts_select on public.alerts for select to authenticated
    using (house_id in (select private.member_house_ids()));
create policy alerts_update on public.alerts for update to authenticated
    using (house_id in (select private.writer_house_ids()))
    with check (house_id in (select private.writer_house_ids()));

-- ---------------------------------------------------------------------------
-- Scanner functions
--
-- A scanner has no user session, so these are SECURITY DEFINER and callable by anon. The token
-- is the only credential, and every statement is restricted to the house of that token.
-- Errors: 28000 unknown or revoked token, 22023 invalid input, 54000 limit exceeded.
-- ---------------------------------------------------------------------------

-- Untrusted network text: no control characters, bounded length, empty becomes null.
create function private.clean_text(value text, max_length integer)
returns text
language sql immutable set search_path = ''
as $$
    select nullif(btrim(left(btrim(regexp_replace(value, '[[:cntrl:]]', ' ', 'g')), max_length)), '')
$$;
revoke all on function private.clean_text(text, integer) from public;

create function public.scanner_state(p_token text)
returns jsonb
language plpgsql stable security definer set search_path = ''
as $$
declare
    v_house uuid;
begin
    if p_token is not null and length(p_token) between 32 and 256 then
        select s.house_id into v_house
        from public.scanners s
        where s.token_hash = encode(sha256(convert_to(p_token, 'UTF8')), 'hex')
          and s.revoked_at is null;
    end if;
    if v_house is null then
        raise exception 'Invalid scanner token.' using errcode = '28000';
    end if;

    return jsonb_build_object(
        'house_id', v_house,
        'devices', coalesce((
            select jsonb_agg(jsonb_build_object(
                       'mac', d.mac,
                       'known', d.known,
                       'ports', coalesce((
                           select jsonb_agg(jsonb_build_object(
                                      'port', p.port, 'protocol', p.protocol, 'open', p.open)
                                  order by p.protocol, p.port)
                           from public.device_ports p
                           where p.house_id = v_house and p.device_id = d.id
                       ), '[]'::jsonb))
                   order by d.mac)
            from public.devices d
            where d.house_id = v_house
        ), '[]'::jsonb));
end
$$;

create function public.submit_scan(p_token text, p_scan jsonb, p_alerts jsonb)
returns jsonb
language plpgsql security definer set search_path = ''
as $$
declare
    v_house       uuid;
    v_at          timestamptz;
    v_devices     jsonb;
    v_device_ids  uuid[];
    v_alerts      integer;
begin
    -- Authenticate first. The update also locks the scanner against a concurrent revocation.
    if p_token is not null and length(p_token) between 32 and 256 then
        update public.scanners s set last_seen_at = now()
        where s.token_hash = encode(sha256(convert_to(p_token, 'UTF8')), 'hex')
          and s.revoked_at is null
        returning s.house_id into v_house;
    end if;
    if v_house is null then
        raise exception 'Invalid scanner token.' using errcode = '28000';
    end if;

    -- Shape and size. Each check relies on the ones before it.
    if jsonb_typeof(p_scan) is distinct from 'object'
       or jsonb_typeof(p_alerts) is distinct from 'array' then
        raise exception 'The scan must be an object and the alerts an array.' using errcode = '22023';
    end if;
    if octet_length(p_scan::text) > 2097152 or octet_length(p_alerts::text) > 2097152 then
        raise exception 'Payload too large.' using errcode = '54000';
    end if;

    if jsonb_typeof(p_scan -> 'scanned_at') is distinct from 'string'
       or (p_scan ->> 'scanned_at') !~
          '^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(:\d{2}(\.\d{1,9})?)?(Z|[+-]\d{2}(:?\d{2})?)$' then
        raise exception 'scanned_at must be an ISO-8601 time with a time zone.' using errcode = '22023';
    end if;
    begin
        v_at := (p_scan ->> 'scanned_at')::timestamptz;
    exception when others then
        raise exception 'scanned_at is not a valid time.' using errcode = '22023';
    end;
    if v_at > now() + interval '1 day' or v_at < now() - interval '30 days' then
        raise exception 'scanned_at is out of range.' using errcode = '22023';
    end if;
    v_at := least(v_at, now());

    v_devices := p_scan -> 'devices';
    if jsonb_typeof(v_devices) is distinct from 'array' then
        raise exception 'devices must be an array.' using errcode = '22023';
    end if;
    if jsonb_array_length(v_devices) > 1024 or jsonb_array_length(p_alerts) > 2048 then
        raise exception 'Too many devices or alerts.' using errcode = '54000';
    end if;

    if exists (
        select 1 from jsonb_array_elements(v_devices) e(d)
        where jsonb_typeof(e.d) is distinct from 'object'
           or jsonb_typeof(e.d -> 'ports') is distinct from 'array'
    ) then
        raise exception 'Each device must be an object with a ports array.' using errcode = '22023';
    end if;

    if exists (
        select 1 from jsonb_array_elements(v_devices) e(d)
        where jsonb_typeof(e.d -> 'mac') is distinct from 'string'
           or (e.d ->> 'mac') !~ '^[0-9A-Fa-f]{2}([:-][0-9A-Fa-f]{2}){5}$'
           or jsonb_typeof(e.d -> 'ip') is distinct from 'string'
           -- Private (RFC 1918) IPv4 addresses only.
           or (e.d ->> 'ip') !~ ('^(10(\.(25[0-5]|2[0-4]\d|1?\d?\d)){3}'
                  || '|192\.168(\.(25[0-5]|2[0-4]\d|1?\d?\d)){2}'
                  || '|172\.(1[6-9]|2\d|3[01])(\.(25[0-5]|2[0-4]\d|1?\d?\d)){2})$')
           or coalesce(jsonb_typeof(e.d -> 'hostname'), 'null') not in ('string', 'null')
           or coalesce(jsonb_typeof(e.d -> 'vendor'), 'null') not in ('string', 'null')
    ) then
        raise exception 'A device has an invalid mac, ip, hostname or vendor.' using errcode = '22023';
    end if;

    if (select count(*) <> count(distinct lower(replace(e.d ->> 'mac', '-', ':')))
        from jsonb_array_elements(v_devices) e(d)) then
        raise exception 'A mac appears twice in the scan.' using errcode = '22023';
    end if;

    if (select coalesce(sum(jsonb_array_length(e.d -> 'ports')), 0)
        from jsonb_array_elements(v_devices) e(d)) > 8192 then
        raise exception 'Too many ports.' using errcode = '54000';
    end if;

    if exists (
        select 1
        from jsonb_array_elements(v_devices) e(d),
             jsonb_array_elements(e.d -> 'ports') q(p)
        where jsonb_typeof(q.p) is distinct from 'object'
           or jsonb_typeof(q.p -> 'port') is distinct from 'number'
           or case when (q.p ->> 'port') ~ '^\d{1,5}$'
                   then (q.p ->> 'port')::integer not between 1 and 65535
                   else true end
           or coalesce(q.p ->> 'protocol', '') not in ('tcp', 'udp')
           or coalesce(jsonb_typeof(q.p -> 'service'), 'null') not in ('string', 'null')
    ) then
        raise exception 'A port has an invalid number, protocol or service.' using errcode = '22023';
    end if;

    if exists (
        select 1
        from jsonb_array_elements(v_devices) e(d),
             jsonb_array_elements(e.d -> 'ports') q(p)
        group by e.d ->> 'mac', q.p ->> 'protocol', (q.p ->> 'port')::integer
        having count(*) > 1
    ) then
        raise exception 'A port appears twice for one device.' using errcode = '22023';
    end if;

    if exists (
        select 1 from jsonb_array_elements(p_alerts) a(x)
        where jsonb_typeof(a.x) is distinct from 'object'
           or jsonb_typeof(a.x -> 'mac') is distinct from 'string'
           or coalesce(a.x ->> 'kind', '') not in ('new_device', 'new_port', 'risky_port')
           or coalesce(a.x ->> 'severity', '') not in ('info', 'warning', 'critical')
           or jsonb_typeof(a.x -> 'message') is distinct from 'string'
           or private.clean_text(a.x ->> 'message', 500) is null
    ) then
        raise exception 'An alert is invalid.' using errcode = '22023';
    end if;

    -- Alerts may only refer to devices of this scan.
    if exists (
        select 1 from jsonb_array_elements(p_alerts) a(x)
        where lower(replace(a.x ->> 'mac', '-', ':')) not in (
            select lower(replace(e.d ->> 'mac', '-', ':'))
            from jsonb_array_elements(v_devices) e(d))
    ) then
        raise exception 'An alert refers to a device that is not in the scan.' using errcode = '22023';
    end if;

    -- One submission at a time per house.
    perform pg_advisory_xact_lock(hashtextextended(v_house::text, 0));

    -- A device already updated by a newer scan is left as it is, ports included.
    with stored as (
        insert into public.devices as t
            (house_id, mac, ip, hostname, vendor, first_seen_at, last_seen_at)
        select v_house,
               lower(replace(e.d ->> 'mac', '-', ':')),
               (e.d ->> 'ip')::inet,
               private.clean_text(e.d ->> 'hostname', 255),
               private.clean_text(e.d ->> 'vendor', 128),
               v_at,
               v_at
        from jsonb_array_elements(v_devices) e(d)
        order by 2
        on conflict (house_id, mac) do update
            set ip = excluded.ip,
                hostname = coalesce(excluded.hostname, t.hostname),
                vendor = coalesce(excluded.vendor, t.vendor),
                last_seen_at = excluded.last_seen_at
            where t.last_seen_at <= excluded.last_seen_at
        returning t.id
    )
    select coalesce(array_agg(stored.id), '{}') into v_device_ids from stored;

    -- Close every port of the seen devices, then reopen the ones in this scan.
    update public.device_ports p set open = false
    where p.house_id = v_house and p.device_id = any (v_device_ids) and p.open;

    insert into public.device_ports as t
        (house_id, device_id, port, protocol, service, open, first_seen_at, last_seen_at)
    select v_house, d.id, (q.p ->> 'port')::integer, q.p ->> 'protocol',
           private.clean_text(q.p ->> 'service', 128), true, v_at, v_at
    from jsonb_array_elements(v_devices) e(d)
    join public.devices d
      on d.house_id = v_house and d.mac = lower(replace(e.d ->> 'mac', '-', ':'))
    cross join lateral jsonb_array_elements(e.d -> 'ports') q(p)
    where d.id = any (v_device_ids)
    on conflict (device_id, protocol, port) do update
        set open = true,
            service = coalesce(excluded.service, t.service),
            last_seen_at = excluded.last_seen_at;

    insert into public.alerts (house_id, device_id, kind, severity, message)
    select v_house, d.id, a.x ->> 'kind', a.x ->> 'severity',
           private.clean_text(a.x ->> 'message', 500)
    from jsonb_array_elements(p_alerts) a(x)
    join public.devices d
      on d.house_id = v_house and d.mac = lower(replace(a.x ->> 'mac', '-', ':'));
    get diagnostics v_alerts = row_count;

    -- Caps on what one house can accumulate, so a stolen token cannot fill the database.
    -- Raising here rolls the whole submission back.
    if (select count(*) from public.devices d where d.house_id = v_house) > 4096
       or (select count(*) from public.device_ports p where p.house_id = v_house) > 50000
       or (select count(*) from public.alerts a
           where a.house_id = v_house and a.acknowledged_at is null) > 10000 then
        raise exception 'The house has too many devices, ports or open alerts.'
            using errcode = '54000';
    end if;

    return jsonb_build_object('devices', cardinality(v_device_ids), 'alerts', v_alerts);
end
$$;

revoke all on function public.scanner_state(text)               from public, anon, authenticated;
revoke all on function public.submit_scan(text, jsonb, jsonb)   from public, anon, authenticated;
grant execute on function public.scanner_state(text)             to anon;
grant execute on function public.submit_scan(text, jsonb, jsonb) to anon;

commit;
