# Specification 003: Home network monitoring

2026-12-30 · Status: implemented, not yet run against a real Nmap; no screens yet

## Goal
Know which devices are on each house's network, what they expose, and be told when something changes.

## User stories
- **US1 (P1)** As an owner, I register a scanner for a house and can revoke it.
- **US2 (P1)** As an owner, I see the devices found, give them a name and room, and mark them as known.
- **US3 (P1)** As an owner, I am alerted to a new device or a newly opened port.
- **US4 (P2)** As an owner, I see which open ports are risky and why, in plain language.

## Requirements
- The scanner runs inside the house (Python + Nmap) and only scans private (RFC 1918) ranges that the owner configured.
- Discovery and port checks only: no exploitation, no password guessing.
- Each scanner has its own revocable token, stored hashed, valid only for submitting results to its house. It never holds Supabase keys.
- Device names and banners come from the network and are untrusted data.
- All tables have RLS with isolation tests.

## Work packages (one agent each)
| # | Package | Owns |
|---|---|---|
| A | Database: scanners, devices, ports, alerts, RLS and tests | `supabase/` (new files) |
| B | Local scanner: Nmap wrapper, range guard, result upload, tests with recorded output | `agent/` |
| C | Backend: scanner registration, token auth, result ingestion, device endpoints | `backend/app/network/` |
| D | Analysis: new device and port detection, risk rules, explanations | `backend/app/security_rules/` |

A comes with the data contract below, so B, C and D can work in parallel.

## Data contract
| Table | Main fields |
|---|---|
| `scanners` | id, house_id, name, token_hash, revoked_at, last_seen_at |
| `devices` | id, house_id, mac, ip, hostname, vendor, name, room_id, known, first_seen_at, last_seen_at |
| `device_ports` | id, house_id, device_id, port, protocol, service, open, first_seen_at, last_seen_at |
| `alerts` | id, house_id, device_id, kind (`new_device`, `new_port`, `risky_port`), severity (`info`, `warning`, `critical`), message, created_at, acknowledged_at |

Scan upload: `{ "scanned_at": ISO-8601, "devices": [ { "mac", "ip", "hostname", "vendor", "ports": [ { "port", "protocol", "service" } ] } ] }`

## Interfaces between packages
The backend never uses the `service_role` key. A scanner has no user session, so the database exposes two `security definer` functions, callable by `anon`, that check the token hash and act only on that scanner's house:
- `scanner_state(p_token text) returns jsonb`: `{ "house_id", "devices": [ { "mac", "known", "ports": [ { "port", "protocol", "open" } ] } ] }`
- `submit_scan(p_token text, p_scan jsonb, p_alerts jsonb) returns jsonb`: stores the scan and alerts, returns `{ "devices": n, "alerts": n }`

`token_hash` is the hex SHA-256 of the token. A port absent from a new scan of a seen device is marked closed. An alert is `{ "mac", "kind", "severity", "message" }`.

Analysis (package D): `app.security_rules.analyse(state: dict, scan: dict) -> list[dict]`, pure, taking and returning the shapes above.

Scanner to backend: `POST /scans` with header `X-Scanner-Token`, body as the scan upload above.
