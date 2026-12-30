# Casa

Manage house renovations: budgets, expenses with VAT shown separately and invoices, with a home network inventory and a local chatbot planned.

- Principles: [.specify/memory/constitution.md](.specify/memory/constitution.md)
- Current feature: [specs/001-mvp-obra](specs/001-mvp-obra/spec.md)

## Setup

```powershell
python -m venv .venv
.venv\Scripts\python -m pip install -r requirements.txt
Copy-Item .env.example .env
```

Fill in `.env` with your Supabase project URL and public (anon) key.
