# Bastion

Manage house renovations: budgets, expenses with VAT shown separately and invoices, with a home network inventory and a local chatbot planned.

- Principles: [.specify/memory/constitution.md](.specify/memory/constitution.md)
- Current feature: [specs/001-mvp-obra](specs/001-mvp-obra/spec.md)

## Setup

```powershell
python -m venv .venv
.venv\Scripts\python -m pip install -r requirements.txt
Copy-Item .env.example .env
```

## Property
Purchase payments, estimated value and profit, comparable houses and house documents: [specs/007-property](specs/007-property/spec.md).

## Tests

```powershell
.venv\Scripts\python -m pytest backend
```

```powershell
.venv\Scripts\python -m pytest client
```

## Components
- [backend](backend/README.md): FastAPI service
- [client](client/README.md): Flet app
- [supabase](supabase/README.md): database migrations and isolation tests
- [agent](agent/README.md): local network scanner

## Configuration
Fill in `.env` with your Supabase project URL and public (anon) key.

## Invoice files in Gmail (optional)

Tables stay in Supabase. Invoice files can go to a mailbox used only for this.

1. Turn on 2-Step Verification for that Google account.
2. Create an app password at <https://myaccount.google.com/apppasswords>.
3. Set `GMAIL_ADDRESS` and `GMAIL_APP_PASSWORD` in `.env`.
4. Check it, then restart the API:

```powershell
.venv\Scripts\python backend\check_gmail.py
```

Each file is a message under the `Bastion` label; deleting it moves the message to the bin.
The app password opens the whole mailbox, so do not use a personal one.
Files saved before Gmail was set are not moved.
