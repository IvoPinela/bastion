# Bastion backend

FastAPI service for houses, rooms and expenses (specification
[001](../specs/001-mvp-obra/spec.md)) and home network monitoring.

## Setup

Run from the repository root.

```powershell
python -m venv .venv
.venv\Scripts\python -m pip install -r requirements.txt
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
```

Set these in `.env` (never committed):

| Variable | Value |
|---|---|
| `SUPABASE_URL` | Project URL, `https://<ref>.supabase.co` |
| `SUPABASE_ANON_KEY` | Public anon (or publishable) key |

Secret and `service_role` keys are refused at load time because they bypass Row
Level Security.

The Supabase project must sign access tokens with an asymmetric key (ES256 or
RS256). The legacy shared HS256 secret is not supported.

## Run

```powershell
.venv\Scripts\python -m uvicorn app.main:app --app-dir backend --reload
```

- Health check: `Invoke-RestMethod http://127.0.0.1:8000/health`
- API documentation: <http://127.0.0.1:8000/docs>

## Network monitoring

Specification [003](../specs/003-network-monitoring/spec.md).

| Route | Who | Purpose |
|---|---|---|
| `POST /houses/{house_id}/scanners` | owner | Register a scanner; the token is returned once |
| `GET /houses/{house_id}/scanners` | member | List scanners |
| `DELETE /houses/{house_id}/scanners/{scanner_id}` | owner | Revoke a scanner |
| `POST /scans` | scanner | Upload a scan with the `X-Scanner-Token` header |
| `GET /houses/{house_id}/devices` | member | Devices and ports; `known`, `limit`, `offset` |
| `PATCH /houses/{house_id}/devices/{device_id}` | owner, editor | Set `name`, `room_id`, `known` |
| `GET /houses/{house_id}/alerts` | member | Alerts; `acknowledged`, `limit`, `offset` |
| `PATCH /houses/{house_id}/alerts/{alert_id}` | owner, editor | Set `acknowledged` |

Roles are enforced by Row Level Security, not by the backend. Only the SHA-256
of a scanner token is stored, so a lost token means registering a new scanner.

A scan is limited to 1 MiB, 1024 devices and 8192 ports. Only RFC 1918
addresses are accepted. Hostnames, vendors and service names come from the
network: they are cleaned and truncated, and clients must treat them as
untrusted text.

## Test

```powershell
.venv\Scripts\python -m pytest backend
```

The tests need no `.env`, Supabase project or network: signing keys and database
responses are faked.

## Layout

| Path | Content |
|---|---|
| `app/main.py` | Application factory |
| `app/config.py` | Settings |
| `app/auth.py` | Access token verification |
| `app/db.py` | Per-request Supabase client using the user's JWT |
| `app/services/` | Pure logic: VAT and summary |
| `app/schemas/` | Request and response models |
| `app/routes/` | HTTP routes |
| `app/network/` | Scanners, scan ingestion, devices and alerts |
| `app/security_rules/` | Pure analysis of scans into alerts |

## Conventions

- Money is `Decimal` in Python and a string in JSON responses.
- VAT is `net * rate / 100`, rounded half up to cents, unless the line gives the
  invoice's own figure.
- PostgREST returns `numeric` columns as JSON numbers, which the client parses
  as `float`. Convert with `Decimal(str(value))` or a response schema before doing
  arithmetic, and send amounts with `model_dump(mode="json")`.
- Budgets include VAT. Variance is budget minus spent; negative is over budget.

## Protecting a route

```python
@router.get("/houses")
def list_houses(db: Annotated[Client, Depends(get_supabase)]):
    return db.table("houses").select("*").execute().data
```

`get_supabase` authenticates the request (401 if the token is bad, 503 if the
signing keys cannot be fetched).
