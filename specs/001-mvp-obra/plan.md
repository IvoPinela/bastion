# Technical plan 001

2026-12-30

## Stack
| Layer | Choice |
|---|---|
| Backend | FastAPI + Pydantic |
| Database, auth, files | Supabase (Postgres, Auth, Storage) |
| Web and Android | Flet (one Python codebase) |
| Network agent (003) | Python + Nmap, running inside each house |
| Tests | pytest |

Flet was chosen over NiceGUI because NiceGUI is web only. Risk: camera and file picking on Android must be validated early (T003).

## Architecture
```
Flet (web / Android) --> FastAPI --> Supabase (RLS)
Per-house network agent --> FastAPI
Chatbot (inside FastAPI) --> local model (Ollama)
```

## Security
- The client signs in with Supabase Auth and sends the JWT to the API.
- The API queries the database **with the user's JWT**, so RLS applies.
- Files go in a private bucket under `house_id/expense_id/...`, opened through short-lived signed URLs.
- The network agent uses its own revocable per-house token that can only submit that house's results.

## Scalability
The API is stateless, so it can run as several instances. Indexes start with `house_id`.

## Chatbot (005, planned only)
Read-only tools over the API with the user's permissions, behind a provider interface. The model is chosen later, based on the PC's hardware, and must support tool calling.

## Layout
```
casa-app/
├── backend/   app/ (routes, services, schemas), tests/
├── client/    Flet app
├── agent/     network scanner (003)
├── supabase/  migrations/, tests/
└── specs/
```
