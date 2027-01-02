# Bastion

**One private place to run a house: renovation works, property value, tenants, deadlines and home network security.**

![Status](https://img.shields.io/badge/status-in%20development-orange)
![Android](https://img.shields.io/badge/Android-Kotlin%20%2B%20Compose-3DDC84)
![API](https://img.shields.io/badge/API-FastAPI-009688)
![Database](https://img.shields.io/badge/database-Supabase%20Postgres-3ECF8E)
![Security](https://img.shields.io/badge/isolation-Row%20Level%20Security-blue)

> **Bastion is under active development.** Features change often and some have not been tried against real services yet. See [Project status](#project-status).

![Main menu of the app](client/docs/screenshots/menu.jpg)

## Why I built it

I had a real need: to keep everything about my house under control, what I planned to spend, what I actually spent, where each invoice was and what still had to be done.

The apps I found that could help were **paid**, and even then they **did not have the features I wanted**. So I decided to build my own, shaped around how I actually work, and to keep adding what I miss.

## What it does

| Area | What you can do |
| --- | --- |
| **Works and expenses** | Budgets per house and per room, expenses with several lines, VAT shown separately, invoice photos or PDFs |
| **Property** | Payments, estimated value and profit, comparable houses, documents, fixed costs, home loan, renting against selling |
| **Floor plan** | Mark rooms on a plan, record paint, windows or plumbing, place furniture and see the house in 3D |
| **Tenants** | Contacts, household, history, photos and papers |
| **Deadlines and taxes** | Reminders for rent, contracts, insurance and property tax, yearly summary for the income tax return |
| **Cybersecurity** | Inventory of the devices on the home network, risky open ports explained in plain language, alerts |
| **Smart home** | Lights and switches through Home Assistant |
| **My money** | Personal monthly budget |

## Screenshots

All screenshots use the built-in demo, with invented data.

| Overview | Floor plan |
| --- | --- |
| ![Budget, spent, VAT and property value](client/docs/screenshots/overview.jpg) | ![Flat floor plan with rooms](client/docs/screenshots/floor-plan.jpg) |
| **3D view** | **Home network security** |
| ![The house in 3D with furniture](client/docs/screenshots/floor-plan-3d.jpg) | ![Security score of the home network](client/docs/screenshots/security.jpg) |
| **Rooms and budgets** | **Invoice attached to an expense** |
| ![Rooms with budget progress](client/docs/screenshots/wide-rooms-dark.jpg) | ![Expense with an invoice](client/docs/screenshots/wide-invoice-attached-dark.jpg) |

## Architecture

One API and one database serve every client. The network scanner and the optional integrations plug into the API.

```mermaid
flowchart TB
    subgraph clients["Clients"]
        android["Android app<br/>Kotlin, Jetpack Compose"]
        web["Web app<br/>Python, Flet"]
    end
    subgraph home["Inside the house"]
        agent["Network scanner<br/>Python + Nmap"]
        ha["Home Assistant"]
    end
    subgraph server["My computer"]
        api["REST API<br/>FastAPI"]
        ai["Local AI<br/>Ollama"]
    end
    subgraph supabase["Supabase"]
        auth["Auth"]
        db[("PostgreSQL<br/>Row Level Security")]
        files[("Private storage")]
    end

    android -- sign in --> auth
    web -- sign in --> auth
    android -- "HTTPS + user token" --> api
    web -- "user token" --> api
    agent -- "scanner token" --> api
    api -- "acts as the user" --> db
    api --> files
    api --> ha
    api --> ai
    api -.->|optional| ext["Gmail, Idealista,<br/>geoapi.pt"]
```

- The phone reaches the computer over **Tailscale**, a private encrypted network, so no port is opened on the router.
- The vision model runs **on the computer**: room photos and floor plans are not sent to a cloud AI. Its answers are suggestions that the owner confirms.

### Android app layers

MVVM with unidirectional data flow, a domain layer of use cases, Hilt for dependency injection and one module per area.

```mermaid
flowchart TD
    feature["feature modules<br/>screens and view models"] --> domain["core:domain<br/>one use case per action"]
    domain --> data["core:data<br/>repositories: real API or in-memory demo"]
    data --> network["core:network<br/>HTTP client, sign-in, encrypted session"]
    domain --> model["core:model<br/>entities and business rules"]
    feature --> ui["core:ui<br/>theme and formatting"]
```

## Database

Every piece of data belongs to a house, and a house has members with a role: **owner**, **editor** or **viewer**. The migrations are in [supabase/migrations](supabase/migrations).

### Core: houses, works and invoices

```mermaid
erDiagram
    houses ||--o{ house_members : has
    houses ||--o{ rooms : has
    houses ||--o{ materials : lists
    houses ||--o{ expenses : records
    expenses ||--|{ expense_lines : contains
    expenses ||--o{ attachments : proves
    rooms |o--o{ expense_lines : "spent in"
    materials |o--o{ expense_lines : "made of"
```

### Property, floor plan and tenants

```mermaid
erDiagram
    houses ||--o| house_finance : values
    houses ||--o| house_profile : describes
    houses ||--o| house_loan : finances
    houses ||--o| house_invest : "rent scenario"
    houses ||--o{ payments : has
    houses ||--o{ comparables : "compared with"
    houses ||--o{ house_documents : keeps
    houses ||--o{ fixed_costs : pays
    houses ||--o{ reminders : schedules
    houses ||--o{ plan_rooms : draws
    plan_rooms ||--o{ plan_items : records
    plan_rooms ||--o{ plan_furniture : holds
    plan_rooms ||--o{ room_photos : shows
    houses ||--o{ tenants : rents
    tenants ||--o{ tenant_people : "lives with"
    tenants ||--o{ tenant_events : history
    tenants ||--o{ tenant_files : papers
```

### Home network

```mermaid
erDiagram
    houses ||--o{ scanners : registers
    houses ||--o{ devices : discovers
    rooms |o--o{ devices : "placed in"
    devices ||--o{ device_ports : exposes
    devices ||--o{ alerts : raises
```

## Applied logic

### Money

- Amounts are exact decimals, never floating point.
- VAT is calculated per line and rounded half up to cents. The figure printed on the invoice can override it.
- `variance = budget - (net + VAT)`, so a negative value means over budget.

### Property value

The first available source wins, and the screen says which one was used.

```mermaid
flowchart TB
    a{"Own estimate?"} -- yes --> v["Value"]
    a -- no --> b{"Sold comparables?"}
    b -- "yes: area x median price per m2" --> v
    b -- no --> c{"Reference price per m2?"}
    c -- "yes: area x reference" --> v
    c -- no --> d{"Asking prices?"}
    d -- "yes: area x median asking price" --> v
```

`profit = value - agency fee - purchase price - purchase costs - works`

These are estimates: taxes on the sale and loan costs are not included.

### Network alerts

```mermaid
sequenceDiagram
    participant S as Scanner
    participant A as API
    participant D as Database
    S->>A: scan result + scanner token
    A->>D: load what is already known
    A->>A: compare and apply port rules
    A->>D: store devices, ports and alerts
```

- The first scan is a baseline: only risky ports are reported.
- Afterwards, new devices and newly opened ports raise alerts, the most severe first.
- Risk rules are fixed text (for example Telnet or ADB are critical, plain MQTT is a warning). Device names coming from the network are never placed in alert messages.
- The scanner only accepts private address ranges and does discovery and port checks, with no exploitation or password guessing. **Only scan networks you own or are authorised to scan.**

### Security by design

```mermaid
sequenceDiagram
    participant U as App
    participant Au as Supabase Auth
    participant A as API
    participant D as PostgreSQL
    U->>Au: email and password
    Au-->>U: signed access token
    U->>A: request + token
    A->>A: verify the token
    A->>D: query as that user
    D-->>A: only rows of the user's houses
```

- **Row Level Security** on the tables, with SQL tests checking that one user cannot read another's house.
- The API refuses Supabase `service_role` keys, which would bypass those rules.
- Scanner tokens are stored as SHA-256 hashes and can be revoked.
- Secrets stay in `.env`, which is not committed.

## Project status

| Part | State |
| --- | --- |
| API, database and access rules | Working, covered by tests |
| Web app and demo | Working |
| Native Android app | In development |
| Property, loan and renting | Implemented, being tried out |
| Network monitoring | Implemented, still to be validated on real networks |
| Smart home | Implemented, tested only against a simulated Home Assistant |
| Sharing a house with other people | Planned |
| Chatbot over house data | Planned |

## Getting started

Requirements: Python 3.13 and a free [Supabase](https://supabase.com) project.

```powershell
python -m venv .venv
.venv\Scripts\python -m pip install -r requirements.txt
Copy-Item .env.example .env
```

Fill in `.env` with your Supabase URL and public (anon) key, apply the migrations ([instructions](supabase/README.md)), then start the API and the web app:

```powershell
.\scripts\start.ps1
```

To only look around, run `.venv\Scripts\python client\main.py` and choose **Try the demo**.

### Checks

With `.env` filled in:

```powershell
.venv\Scripts\python -m pytest backend
.venv\Scripts\python -m pytest client
.venv\Scripts\python -m pytest agent    # needs agent\requirements.txt
.venv\Scripts\python -m pip install ruff==0.17.8
.venv\Scripts\python -m ruff check backend client agent
```

For the Android app, run `.\gradlew testDebugUnitTest :app:assembleDebug` in `android`.

GitHub Actions runs the same checks on pull requests and on pushes to `main`, without `.env` or secrets.

### Invoice files in Gmail (optional)

Tables stay in Supabase. Invoice files can go to a mailbox used only for this.

1. Turn on 2-Step Verification for that Google account.
2. Create an app password at <https://myaccount.google.com/apppasswords>.
3. Set `GMAIL_ADDRESS` and `GMAIL_APP_PASSWORD` in `.env`.
4. Check it with `.venv\Scripts\python backend\check_gmail.py`, then restart the API.

Each file is a message under the `Bastion` label; deleting it moves the message to the bin. The app password opens the whole mailbox, so do not use a personal one. Files saved before Gmail was set are not moved.

## Repository layout

| Folder | Content |
| --- | --- |
| [android](android/README.md) | Native Android app |
| [backend](backend/README.md) | FastAPI service |
| [client](client/README.md) | Flet web app |
| [agent](agent/README.md) | Home network scanner |
| [supabase](supabase/README.md) | Migrations and isolation tests |
| [specs](specs) | A specification for each feature |

Each feature is specified before it is coded. The principles are in the [project constitution](.specify/memory/constitution.md).
