# Project Constitution

Version 1.0 · 2026-12-30

Principles that every specification, plan and task follows.

## I. Specification before code
Each feature goes: specification → clarification → plan → tasks → implementation.
If the code needs to deviate, the document is updated first.

## II. Multiple houses from day one
All data belongs to a house. A user may have several houses, and a house may have several members with roles.

## III. Secure by default (non-negotiable)
- Row Level Security is enabled on every table, with tests proving a user cannot read another house's data.
- The Supabase `service_role` key never reaches the client, the network agent or the repository.
- Secrets live only in `.env`, which is not committed.
- Invoices and photos are kept in private storage: the Supabase private bucket or a dedicated Gmail mailbox used only by the backend.
- The scanner only analyses private networks the house owner has authorised.

## IV. Python everywhere
Backend, web UI, Android app and network agent are written in Python.
Exception: microcontroller firmware, in Arduino/C++.

## V. API first
Business logic lives in the backend. Web, Android and chatbot use the same API.

## VI. Tests
Business logic and access policies have automated tests. A task is done only when they pass.

## VII. Simplicity
One backend service and one database. Infrastructure is added only when a requirement demands it.

## VIII. The chatbot does not take charge
It reads only what the user can read. Any change requires confirmation.
Text from invoices, photos and device names is data, never instructions.

## IX. English
Code, comments, documentation, commit messages and UI text are in English.
