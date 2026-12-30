# Bastion backend

FastAPI service for houses, rooms and expenses (specification
[001](../specs/001-mvp-obra/spec.md)).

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
