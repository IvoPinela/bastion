-- Network monitoring: isolation and token abuse tests. Run the whole file at once, after all
-- migrations. Everything happens in one transaction that is rolled back, so no data is kept.
-- Success: the last result is "ALL MONITORING TESTS PASSED".
-- Failure: the script stops with an error starting with "FAIL".
begin;

create schema monitoring_tests;
grant usage on schema monitoring_tests to anon, authenticated;

create function monitoring_tests.login(user_id uuid) returns void
language sql
as $$
    select set_config('request.jwt.claims',
                      json_build_object('sub', user_id, 'role', 'authenticated')::text, true);
    select set_config('request.jwt.claim.sub', user_id::text, true);
    select set_config('role', 'authenticated', true);
$$;

-- A scanner: no user session, the anon role.
create function monitoring_tests.anonymous() returns void
language sql
as $$
    select set_config('request.jwt.claims', '', true);
    select set_config('request.jwt.claim.sub', '', true);
    select set_config('role', 'anon', true);
$$;

-- Runs a statement as the current role and checks how many rows it returned or changed.
create function monitoring_tests.expect_rows(statement text, expected bigint, label text)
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
create function monitoring_tests.expect_error(statement text, expected text, label text)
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

-- A scan taken "age" ago.
create function monitoring_tests.scan(age interval, devices jsonb) returns jsonb
language sql
as $$
    select jsonb_build_object(
        'scanned_at', to_char((now() - age) at time zone 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"'),
        'devices', devices)
$$;

grant execute on all functions in schema monitoring_tests to anon, authenticated;

insert into auth.users (id, email) values
    ('aaaaaaaa-0000-4000-8000-000000000001', 'a@monitoring.test'),
    ('bbbbbbbb-0000-4000-8000-000000000002', 'b@monitoring.test'),
    ('cccccccc-0000-4000-8000-000000000003', 'viewer@monitoring.test'),
    ('dddddddd-0000-4000-8000-000000000004', 'editor@monitoring.test');

-- ---------------------------------------------------------------------------
-- Setup: two houses, each with a room and a scanner
-- ---------------------------------------------------------------------------
select monitoring_tests.login('aaaaaaaa-0000-4000-8000-000000000001');
select monitoring_tests.expect_rows($q$insert into public.houses (id, name) values ('a0000000-0000-4000-8000-00000000000a', 'House A')$q$, 1, 'A creates a house');
select monitoring_tests.expect_rows($q$insert into public.house_members (house_id, user_id, role) values ('a0000000-0000-4000-8000-00000000000a', 'cccccccc-0000-4000-8000-000000000003', 'viewer'), ('a0000000-0000-4000-8000-00000000000a', 'dddddddd-0000-4000-8000-000000000004', 'editor')$q$, 2, 'owner adds members');
select monitoring_tests.expect_rows($q$insert into public.rooms (id, house_id, name) values ('a1000000-0000-4000-8000-00000000000a', 'a0000000-0000-4000-8000-00000000000a', 'Office')$q$, 1, 'A adds a room');
select monitoring_tests.expect_rows($q$insert into public.scanners (id, house_id, name, token_hash) values ('a6000000-0000-4000-8000-00000000000a', 'a0000000-0000-4000-8000-00000000000a', 'Pi', encode(sha256(convert_to('token-a-0123456789012345678901234567', 'UTF8')), 'hex')) returning id, house_id, name, created_at$q$, 1, 'owner registers a scanner');

select monitoring_tests.login('bbbbbbbb-0000-4000-8000-000000000002');
select monitoring_tests.expect_rows($q$insert into public.houses (id, name) values ('b0000000-0000-4000-8000-00000000000b', 'House B')$q$, 1, 'B creates a house');
select monitoring_tests.expect_rows($q$insert into public.rooms (id, house_id, name) values ('b1000000-0000-4000-8000-00000000000b', 'b0000000-0000-4000-8000-00000000000b', 'Lab')$q$, 1, 'B adds a room');
select monitoring_tests.expect_rows($q$insert into public.scanners (id, house_id, name, token_hash) values ('b6000000-0000-4000-8000-00000000000b', 'b0000000-0000-4000-8000-00000000000b', 'Pi', encode(sha256(convert_to('token-b-0123456789012345678901234567', 'UTF8')), 'hex'))$q$, 1, 'B registers a scanner');

-- ---------------------------------------------------------------------------
-- A scanner submits results with its token
-- ---------------------------------------------------------------------------
select monitoring_tests.anonymous();
select monitoring_tests.expect_rows($q$select 1 where public.scanner_state('token-a-0123456789012345678901234567') = '{"house_id": "a0000000-0000-4000-8000-00000000000a", "devices": []}'::jsonb$q$, 1,
    'state of a new house is empty');
select monitoring_tests.expect_rows($q$select 1 where public.submit_scan('token-a-0123456789012345678901234567',
    monitoring_tests.scan('2 hours', '[{"mac": "AA-BB-CC-00-00-01", "ip": "192.168.1.10", "hostname": "nas\nbox", "vendor": "Acme", "ports": [{"port": 22, "protocol": "tcp", "service": "ssh"}, {"port": 23, "protocol": "tcp", "service": "telnet"}]}]'),
    '[{"mac": "aa:bb:cc:00:00:01", "kind": "new_device", "severity": "info", "message": "New device"}]') = '{"devices": 1, "alerts": 1}'::jsonb$q$, 1,
    'scanner A submits a scan');
select monitoring_tests.expect_rows($q$select 1 where public.scanner_state('token-a-0123456789012345678901234567') -> 'devices' = '[{"mac": "aa:bb:cc:00:00:01", "known": false, "ports": [{"port": 22, "protocol": "tcp", "open": true}, {"port": 23, "protocol": "tcp", "open": true}]}]'::jsonb$q$, 1,
    'state returns the stored device with a normalised mac');

select monitoring_tests.login('aaaaaaaa-0000-4000-8000-000000000001');
select monitoring_tests.expect_rows($q$select 1 from public.devices where mac = 'aa:bb:cc:00:00:01' and hostname = 'nas box' and host(ip) = '192.168.1.10'$q$, 1,
    'control characters are removed from the hostname');
select monitoring_tests.expect_rows($q$select 1 from public.scanners where id = 'a6000000-0000-4000-8000-00000000000a' and last_seen_at is not null$q$, 1,
    'last_seen_at of the scanner is set');
select monitoring_tests.expect_rows($q$update public.devices set name = 'NAS', room_id = 'a1000000-0000-4000-8000-00000000000a', known = true where mac = 'aa:bb:cc:00:00:01'$q$, 1,
    'owner names a device and marks it known');

-- A port missing from a newer scan is closed; the owner's fields are kept.
select monitoring_tests.anonymous();
select monitoring_tests.expect_rows($q$select 1 where public.submit_scan('token-a-0123456789012345678901234567',
    monitoring_tests.scan('1 hour', '[{"mac": "aa:bb:cc:00:00:01", "ip": "192.168.1.11", "hostname": null, "ports": [{"port": 22, "protocol": "tcp"}]}]'),
    '[]') = '{"devices": 1, "alerts": 0}'::jsonb$q$, 1,
    'second scan');
select monitoring_tests.expect_rows($q$select 1 where public.submit_scan('token-a-0123456789012345678901234567',
    monitoring_tests.scan('3 hours', '[{"mac": "aa:bb:cc:00:00:01", "ip": "192.168.1.99", "ports": [{"port": 80, "protocol": "tcp"}]}]'),
    '[]') = '{"devices": 0, "alerts": 0}'::jsonb$q$, 1,
    'an older scan changes nothing');
reset role;
select monitoring_tests.expect_rows($q$select 1 from public.devices where house_id = 'a0000000-0000-4000-8000-00000000000a' and host(ip) = '192.168.1.11' and hostname = 'nas box' and vendor = 'Acme' and name = 'NAS' and known and room_id = 'a1000000-0000-4000-8000-00000000000a'$q$, 1,
    'the device is updated and keeps the owner fields');
select monitoring_tests.expect_rows($q$select 1 from public.device_ports where house_id = 'a0000000-0000-4000-8000-00000000000a' and port = 22 and open and service = 'ssh'$q$, 1,
    'a port still present stays open');
select monitoring_tests.expect_rows($q$select 1 from public.device_ports where house_id = 'a0000000-0000-4000-8000-00000000000a' and port = 23 and not open$q$, 1,
    'an absent port is closed');
select monitoring_tests.expect_rows($q$select 1 from public.device_ports where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 2,
    'the older scan added no port');

-- ---------------------------------------------------------------------------
-- A token only ever touches its own house
-- ---------------------------------------------------------------------------
select monitoring_tests.anonymous();
select monitoring_tests.expect_rows($q$select 1 where public.scanner_state('token-b-0123456789012345678901234567') = '{"house_id": "b0000000-0000-4000-8000-00000000000b", "devices": []}'::jsonb$q$, 1,
    'scanner B sees nothing of house A');
-- Same mac as in house A, with a forged house_id in the payload.
select monitoring_tests.expect_rows($q$select 1 where public.submit_scan('token-b-0123456789012345678901234567',
    monitoring_tests.scan('0', '[{"mac": "aa:bb:cc:00:00:01", "ip": "10.0.0.5", "house_id": "a0000000-0000-4000-8000-00000000000a", "known": true, "ports": []}]') || '{"house_id": "a0000000-0000-4000-8000-00000000000a"}',
    '[{"mac": "aa:bb:cc:00:00:01", "kind": "new_device", "severity": "info", "message": "New device", "house_id": "a0000000-0000-4000-8000-00000000000a"}]') = '{"devices": 1, "alerts": 1}'::jsonb$q$, 1,
    'scanner B submits the same mac');
select monitoring_tests.expect_error($q$select public.submit_scan('token-b-0123456789012345678901234567', monitoring_tests.scan('0', '[]'), '[{"mac": "aa:bb:cc:00:00:01", "kind": "new_port", "severity": "critical", "message": "x"}]')$q$, '22023',
    'B raises an alert on a device that is not in its scan');
reset role;
select monitoring_tests.expect_rows($q$select 1 from public.devices where house_id = 'a0000000-0000-4000-8000-00000000000a' and host(ip) = '192.168.1.11' and known$q$, 1,
    'house A device is untouched by scanner B');
select monitoring_tests.expect_rows($q$select 1 from public.device_ports where house_id = 'a0000000-0000-4000-8000-00000000000a' and port = 22 and open$q$, 1,
    'house A ports are untouched by scanner B');
select monitoring_tests.expect_rows($q$select 1 from public.alerts where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 1,
    'house A alerts are untouched by scanner B');
select monitoring_tests.expect_rows($q$select 1 from public.devices where house_id = 'b0000000-0000-4000-8000-00000000000b' and not known$q$, 1,
    'the scanner cannot mark a device known');

-- ---------------------------------------------------------------------------
-- Bad tokens
-- ---------------------------------------------------------------------------
select monitoring_tests.anonymous();
select monitoring_tests.expect_error($q$select public.scanner_state('token-x-0123456789012345678901234567')$q$, '28000', 'unknown token reads');
select monitoring_tests.expect_error($q$select public.scanner_state(null)$q$, '28000', 'null token reads');
select monitoring_tests.expect_error($q$select public.scanner_state('')$q$, '28000', 'empty token reads');
select monitoring_tests.expect_error($q$select public.scanner_state(repeat('a', 100000))$q$, '28000', 'huge token reads');
select monitoring_tests.expect_error($q$select public.scanner_state(encode(sha256(convert_to('token-a-0123456789012345678901234567', 'UTF8')), 'hex'))$q$, '28000',
    'the stored hash is not a token');
select monitoring_tests.expect_error($q$select public.submit_scan('token-x-0123456789012345678901234567', monitoring_tests.scan('0', '[]'), '[]')$q$, '28000', 'unknown token writes');
select monitoring_tests.expect_error($q$select public.submit_scan(null, monitoring_tests.scan('0', '[]'), '[]')$q$, '28000', 'null token writes');

-- ---------------------------------------------------------------------------
-- Invalid input is rejected as a whole
-- ---------------------------------------------------------------------------
reset role;
create function monitoring_tests.expect_rejected(scan jsonb, alerts jsonb, expected text, label text)
returns void language sql
as $$
    select monitoring_tests.expect_error(
        format('select public.submit_scan(%L, %L::jsonb, %L::jsonb)',
               'token-a-0123456789012345678901234567', scan, alerts),
        expected, label)
$$;
grant execute on function monitoring_tests.expect_rejected(jsonb, jsonb, text, text) to anon;

-- One valid device next to one broken one: nothing may be stored.
create function monitoring_tests.expect_bad_device(device jsonb, label text)
returns void language sql
as $$
    select monitoring_tests.expect_rejected(
        monitoring_tests.scan('0', jsonb_build_array(
            '{"mac": "aa:bb:cc:00:00:02", "ip": "192.168.1.20", "ports": []}'::jsonb, device)),
        '[]', '22023', label)
$$;
grant execute on function monitoring_tests.expect_bad_device(jsonb, text) to anon;

select monitoring_tests.anonymous();
select monitoring_tests.expect_rejected(null, '[]', '22023', 'null scan');
select monitoring_tests.expect_rejected('[]', '[]', '22023', 'scan is not an object');
select monitoring_tests.expect_rejected(monitoring_tests.scan('0', '[]'), null, '22023', 'null alerts');
select monitoring_tests.expect_rejected(monitoring_tests.scan('0', '[]'), '{}', '22023', 'alerts is not an array');
select monitoring_tests.expect_rejected('{"devices": []}', '[]', '22023', 'no scanned_at');
select monitoring_tests.expect_rejected('{"scanned_at": "now", "devices": []}', '[]', '22023', 'scanned_at is not ISO-8601');
select monitoring_tests.expect_rejected('{"scanned_at": "2026-13-45T10:00:00Z", "devices": []}', '[]', '22023', 'impossible date');
select monitoring_tests.expect_rejected(monitoring_tests.scan('-2 days', '[]'), '[]', '22023', 'scan from the future');
select monitoring_tests.expect_rejected(monitoring_tests.scan('40 days', '[]'), '[]', '22023', 'scan too old');
select monitoring_tests.expect_rejected(monitoring_tests.scan('0', '{}'), '[]', '22023', 'devices is not an array');
select monitoring_tests.expect_bad_device('1', 'device is not an object');
select monitoring_tests.expect_bad_device('{"mac": "aa:bb:cc:00:00:03", "ip": "192.168.1.3"}', 'no ports');
select monitoring_tests.expect_bad_device('{"ip": "192.168.1.3", "ports": []}', 'no mac');
select monitoring_tests.expect_bad_device('{"mac": "nonsense", "ip": "192.168.1.3", "ports": []}', 'bad mac');
select monitoring_tests.expect_bad_device('{"mac": "aa:bb:cc:00:00:03", "ports": []}', 'no ip');
select monitoring_tests.expect_bad_device('{"mac": "aa:bb:cc:00:00:03", "ip": "8.8.8.8", "ports": []}', 'public ip');
select monitoring_tests.expect_bad_device('{"mac": "aa:bb:cc:00:00:03", "ip": "172.32.0.1", "ports": []}', 'ip just outside 172.16/12');
select monitoring_tests.expect_bad_device('{"mac": "aa:bb:cc:00:00:03", "ip": "192.168.1.999", "ports": []}', 'malformed ip');
select monitoring_tests.expect_bad_device('{"mac": "aa:bb:cc:00:00:03", "ip": "192.168.1.3", "hostname": {}, "ports": []}', 'hostname is not text');
select monitoring_tests.expect_bad_device('{"mac": "AA:BB:CC:00:00:02", "ip": "192.168.1.3", "ports": []}', 'duplicate mac');
select monitoring_tests.expect_bad_device('{"mac": "aa:bb:cc:00:00:03", "ip": "192.168.1.3", "ports": [1]}', 'port is not an object');
select monitoring_tests.expect_bad_device('{"mac": "aa:bb:cc:00:00:03", "ip": "192.168.1.3", "ports": [{"port": 0, "protocol": "tcp"}]}', 'port 0');
select monitoring_tests.expect_bad_device('{"mac": "aa:bb:cc:00:00:03", "ip": "192.168.1.3", "ports": [{"port": 65536, "protocol": "tcp"}]}', 'port 65536');
select monitoring_tests.expect_bad_device('{"mac": "aa:bb:cc:00:00:03", "ip": "192.168.1.3", "ports": [{"port": 1.5, "protocol": "tcp"}]}', 'fractional port');
select monitoring_tests.expect_bad_device('{"mac": "aa:bb:cc:00:00:03", "ip": "192.168.1.3", "ports": [{"port": "22", "protocol": "tcp"}]}', 'port as text');
select monitoring_tests.expect_bad_device('{"mac": "aa:bb:cc:00:00:03", "ip": "192.168.1.3", "ports": [{"port": 22, "protocol": "icmp"}]}', 'bad protocol');
select monitoring_tests.expect_bad_device('{"mac": "aa:bb:cc:00:00:03", "ip": "192.168.1.3", "ports": [{"port": 22, "protocol": "tcp"}, {"port": 22, "protocol": "tcp"}]}', 'duplicate port');
select monitoring_tests.expect_rejected(monitoring_tests.scan('0', '[{"mac": "aa:bb:cc:00:00:02", "ip": "192.168.1.20", "ports": []}]'),
    '[{"mac": "aa:bb:cc:00:00:02", "kind": "other", "severity": "info", "message": "x"}]', '22023', 'bad alert kind');
select monitoring_tests.expect_rejected(monitoring_tests.scan('0', '[{"mac": "aa:bb:cc:00:00:02", "ip": "192.168.1.20", "ports": []}]'),
    '[{"mac": "aa:bb:cc:00:00:02", "kind": "new_device", "severity": "fatal", "message": "x"}]', '22023', 'bad alert severity');
select monitoring_tests.expect_rejected(monitoring_tests.scan('0', '[{"mac": "aa:bb:cc:00:00:02", "ip": "192.168.1.20", "ports": []}]'),
    '[{"mac": "aa:bb:cc:00:00:02", "kind": "new_device", "severity": "info", "message": "  "}]', '22023', 'empty alert message');
select monitoring_tests.expect_rejected(
    monitoring_tests.scan('0', (select jsonb_agg(jsonb_build_object('mac', 'aa:bb:cc:00:' || lpad(to_hex(i / 256), 2, '0') || ':' || lpad(to_hex(i % 256), 2, '0'), 'ip', '10.0.0.1', 'ports', '[]'::jsonb)) from generate_series(1, 1025) i)),
    '[]', '54000', 'too many devices');
select monitoring_tests.expect_rejected(
    monitoring_tests.scan('0', jsonb_build_array(jsonb_build_object('mac', 'aa:bb:cc:00:00:02', 'ip', '10.0.0.1', 'ports',
        (select jsonb_agg(jsonb_build_object('port', i, 'protocol', 'tcp')) from generate_series(1, 8193) i)))),
    '[]', '54000', 'too many ports');
select monitoring_tests.expect_rejected(
    monitoring_tests.scan('0', jsonb_build_array(jsonb_build_object('mac', 'aa:bb:cc:00:00:02', 'ip', '10.0.0.1', 'hostname', repeat('x', 3000000), 'ports', '[]'::jsonb))),
    '[]', '54000', 'payload too large');
reset role;
select monitoring_tests.expect_rows($q$select 1 from public.devices where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 1,
    'rejected submissions stored no device');

-- ---------------------------------------------------------------------------
-- Scanners and signed-out clients have no table access
-- ---------------------------------------------------------------------------
select monitoring_tests.anonymous();
select monitoring_tests.expect_error($q$select id from public.scanners$q$, '42501', 'anon reads scanners');
select monitoring_tests.expect_error($q$select token_hash from public.scanners$q$, '42501', 'anon reads token hashes');
select monitoring_tests.expect_error($q$select 1 from public.devices$q$, '42501', 'anon reads devices');
select monitoring_tests.expect_error($q$select 1 from public.device_ports$q$, '42501', 'anon reads device_ports');
select monitoring_tests.expect_error($q$select 1 from public.alerts$q$, '42501', 'anon reads alerts');
select monitoring_tests.expect_error($q$update public.scanners set revoked_at = null$q$, '42501', 'anon updates scanners');

-- ---------------------------------------------------------------------------
-- Nobody can read token hashes; clients cannot forge findings
-- ---------------------------------------------------------------------------
select monitoring_tests.login('aaaaaaaa-0000-4000-8000-000000000001');
select monitoring_tests.expect_error($q$select token_hash from public.scanners$q$, '42501', 'owner reads token_hash');
select monitoring_tests.expect_error($q$select * from public.scanners$q$, '42501', 'owner selects every scanner column');
select monitoring_tests.expect_error($q$select id from public.scanners where token_hash like 'a%'$q$, '42501', 'owner filters on token_hash');
select monitoring_tests.expect_error($q$update public.scanners set name = 'x' returning token_hash$q$, '42501', 'owner returns token_hash');
select monitoring_tests.expect_error($q$update public.scanners set token_hash = repeat('0', 64)$q$, '42501', 'owner replaces token_hash');
select monitoring_tests.expect_error($q$update public.scanners set house_id = 'b0000000-0000-4000-8000-00000000000b'$q$, '42501', 'owner moves a scanner');
select monitoring_tests.expect_error($q$insert into public.scanners (house_id, name, token_hash) values ('a0000000-0000-4000-8000-00000000000a', 'raw', 'not-a-hash')$q$, '23514', 'a raw token is not accepted as hash');
select monitoring_tests.expect_error($q$insert into public.devices (house_id, mac, ip) values ('a0000000-0000-4000-8000-00000000000a', 'aa:bb:cc:00:00:09', '10.0.0.9')$q$, '42501', 'owner inserts a device');
select monitoring_tests.expect_error($q$update public.devices set mac = 'aa:bb:cc:00:00:09'$q$, '42501', 'owner changes a mac');
select monitoring_tests.expect_error($q$update public.device_ports set open = false$q$, '42501', 'owner changes a port');
select monitoring_tests.expect_error($q$update public.alerts set message = 'x'$q$, '42501', 'owner rewrites an alert');
select monitoring_tests.expect_error($q$delete from public.alerts$q$, '42501', 'owner deletes alerts');
select monitoring_tests.expect_error($q$update public.devices set room_id = 'b1000000-0000-4000-8000-00000000000b' where mac = 'aa:bb:cc:00:00:01'$q$, '23503',
    'device of A in a room of B');
select monitoring_tests.expect_error($q$select public.scanner_state('token-a-0123456789012345678901234567')$q$, '42501', 'a user session calls scanner_state');

-- ---------------------------------------------------------------------------
-- B cannot read or change house A
-- ---------------------------------------------------------------------------
select monitoring_tests.login('bbbbbbbb-0000-4000-8000-000000000002');
select monitoring_tests.expect_rows($q$select id from public.scanners where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0, 'B reads scanners of A');
select monitoring_tests.expect_rows($q$select 1 from public.devices where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0, 'B reads devices of A');
select monitoring_tests.expect_rows($q$select 1 from public.device_ports where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0, 'B reads ports of A');
select monitoring_tests.expect_rows($q$select 1 from public.alerts where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0, 'B reads alerts of A');
select monitoring_tests.expect_error($q$insert into public.scanners (house_id, name, token_hash) values ('a0000000-0000-4000-8000-00000000000a', 'Intruder', repeat('1', 64))$q$, '42501', 'B registers a scanner in A');
select monitoring_tests.expect_rows($q$update public.scanners set revoked_at = now() where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0, 'B revokes a scanner of A');
select monitoring_tests.expect_rows($q$delete from public.scanners where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0, 'B deletes a scanner of A');
select monitoring_tests.expect_rows($q$update public.devices set known = false where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0, 'B updates devices of A');
select monitoring_tests.expect_rows($q$delete from public.devices where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0, 'B deletes devices of A');
select monitoring_tests.expect_rows($q$update public.alerts set acknowledged_at = now() where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0, 'B acknowledges alerts of A');

-- ---------------------------------------------------------------------------
-- A viewer reads; an editor manages findings but not scanners
-- ---------------------------------------------------------------------------
select monitoring_tests.login('cccccccc-0000-4000-8000-000000000003');
select monitoring_tests.expect_rows($q$select id, name, last_seen_at from public.scanners$q$, 1, 'viewer reads the scanner');
select monitoring_tests.expect_rows($q$select 1 from public.devices$q$, 1, 'viewer reads devices');
select monitoring_tests.expect_rows($q$select 1 from public.device_ports$q$, 2, 'viewer reads ports');
select monitoring_tests.expect_rows($q$select 1 from public.alerts$q$, 1, 'viewer reads alerts');
select monitoring_tests.expect_error($q$select token_hash from public.scanners$q$, '42501', 'viewer reads token_hash');
select monitoring_tests.expect_error($q$insert into public.scanners (house_id, name, token_hash) values ('a0000000-0000-4000-8000-00000000000a', 'x', repeat('2', 64))$q$, '42501', 'viewer registers a scanner');
select monitoring_tests.expect_rows($q$update public.scanners set revoked_at = now()$q$, 0, 'viewer revokes a scanner');
select monitoring_tests.expect_rows($q$delete from public.scanners$q$, 0, 'viewer deletes a scanner');
select monitoring_tests.expect_rows($q$update public.devices set known = false$q$, 0, 'viewer updates devices');
select monitoring_tests.expect_rows($q$delete from public.devices$q$, 0, 'viewer deletes devices');
select monitoring_tests.expect_rows($q$update public.alerts set acknowledged_at = now()$q$, 0, 'viewer acknowledges');

select monitoring_tests.login('dddddddd-0000-4000-8000-000000000004');
select monitoring_tests.expect_error($q$insert into public.scanners (house_id, name, token_hash) values ('a0000000-0000-4000-8000-00000000000a', 'x', repeat('3', 64))$q$, '42501', 'editor registers a scanner');
select monitoring_tests.expect_rows($q$update public.scanners set revoked_at = now()$q$, 0, 'editor revokes a scanner');
select monitoring_tests.expect_rows($q$delete from public.scanners$q$, 0, 'editor deletes a scanner');
select monitoring_tests.expect_rows($q$update public.devices set name = 'Server'$q$, 1, 'editor names a device');
select monitoring_tests.expect_rows($q$update public.alerts set acknowledged_at = now()$q$, 1, 'editor acknowledges an alert');

-- ---------------------------------------------------------------------------
-- Revocation
-- ---------------------------------------------------------------------------
select monitoring_tests.login('aaaaaaaa-0000-4000-8000-000000000001');
select monitoring_tests.expect_rows($q$update public.scanners set revoked_at = now() where id = 'a6000000-0000-4000-8000-00000000000a'$q$, 1, 'owner revokes the scanner');
select monitoring_tests.expect_rows($q$update public.scanners set revoked_at = null where id = 'a6000000-0000-4000-8000-00000000000a'$q$, 0, 'revocation cannot be undone');
select monitoring_tests.anonymous();
select monitoring_tests.expect_error($q$select public.scanner_state('token-a-0123456789012345678901234567')$q$, '28000', 'revoked token reads');
select monitoring_tests.expect_error($q$select public.submit_scan('token-a-0123456789012345678901234567', monitoring_tests.scan('0', '[]'), '[]')$q$, '28000', 'revoked token writes');
select monitoring_tests.expect_rows($q$select public.scanner_state('token-b-0123456789012345678901234567')$q$, 1, 'other scanners keep working');

-- ---------------------------------------------------------------------------
-- Deletions
-- ---------------------------------------------------------------------------
select monitoring_tests.login('aaaaaaaa-0000-4000-8000-000000000001');
select monitoring_tests.expect_rows($q$delete from public.rooms where id = 'a1000000-0000-4000-8000-00000000000a'$q$, 1, 'a room with devices can be deleted');
select monitoring_tests.expect_rows($q$select 1 from public.devices where house_id = 'a0000000-0000-4000-8000-00000000000a' and room_id is null$q$, 1, 'its devices are unassigned');
select monitoring_tests.expect_rows($q$insert into public.rooms (id, house_id, name) values ('a1000000-0000-4000-8000-00000000000a', 'a0000000-0000-4000-8000-00000000000a', 'Office')$q$, 1, 'room recreated');
select monitoring_tests.expect_rows($q$update public.devices set room_id = 'a1000000-0000-4000-8000-00000000000a'$q$, 1, 'device back in the room');
select monitoring_tests.expect_rows($q$delete from public.houses where id = 'a0000000-0000-4000-8000-00000000000a'$q$, 1, 'owner deletes a house with devices');
reset role;
select monitoring_tests.expect_rows($q$select 1 from public.scanners where house_id = 'a0000000-0000-4000-8000-00000000000a'
    union all select 1 from public.devices where house_id = 'a0000000-0000-4000-8000-00000000000a'
    union all select 1 from public.device_ports where house_id = 'a0000000-0000-4000-8000-00000000000a'
    union all select 1 from public.alerts where house_id = 'a0000000-0000-4000-8000-00000000000a'$q$, 0,
    'monitoring rows are removed with the house');

-- ---------------------------------------------------------------------------
-- Catalogue rules
-- ---------------------------------------------------------------------------
select monitoring_tests.expect_rows($q$select 1 from pg_catalog.pg_class c join pg_catalog.pg_namespace n on n.oid = c.relnamespace where n.nspname = 'public' and c.relkind in ('r', 'p') and not c.relrowsecurity$q$, 0,
    'a public table has no RLS');
select monitoring_tests.expect_rows($q$select 1 from pg_catalog.pg_proc p where p.oid in ('public.scanner_state(text)'::regprocedure, 'public.submit_scan(text,jsonb,jsonb)'::regprocedure) and p.prosecdef and p.proconfig = array['search_path=""']$q$, 2,
    'scanner functions are security definer with an empty search_path');

rollback;

select 'ALL MONITORING TESTS PASSED' as result;
