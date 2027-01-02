# Bastion

**One private place to run a house: renovation works, property value, tenants, deadlines and home network security.**

![Status](https://img.shields.io/badge/status-in%20development-orange)
![Android](https://img.shields.io/badge/Android-Kotlin%20%2B%20Compose-3DDC84)
![API](https://img.shields.io/badge/API-FastAPI-009688)
![Database](https://img.shields.io/badge/database-Supabase%20Postgres-3ECF8E)
![Security](https://img.shields.io/badge/isolation-Row%20Level%20Security-blue)

> **Bastion is under active development.** Features change often and some have not been tried against real services yet. See [Project status](#project-status).

<p align="center">
  <img src="client/assets/icon.png" alt="Bastion icon" width="120">
</p>

![Main menu of the web app](client/docs/screenshots/menu.jpg)

## Why I built it

I had a real need: to keep everything about my house under control, what I planned to spend, what I actually spent, where each invoice was and what still had to be done.

The apps I found that could help were **paid**, and even then they **did not have the features I wanted**. So I decided to build my own, shaped around how I actually work, and to keep adding what I miss.

## What's new

- **Map inside the Android app**, with your house and the comparable ones (OpenStreetMap).
- **Tenant folders as a ZIP** on Android too, with the same layout as on the computer.
- **Light, dark or the phone's theme**, chosen on the home screen.
- **Room database** for saved answers: the Property screen now opens with saved data before asking the server.
- **Offline expenses:** they wait in a queue and are sent when the network returns, never twice.
- **New icon** on both clients.

## What it does

| Area | What you can do | Web | Android |
| --- | --- | :-: | :-: |
| **Works and expenses** | Budgets per house and room, expenses with several lines, VAT apart, invoice photos or PDFs | yes | yes |
| **Property** | Payments, value and profit, comparable houses, documents, fixed costs, loan, renting against selling | yes | yes |
| **Maps** | The house and the comparable ones, placed by postal code | yes | yes |
| **Floor plan** | Rooms on a plan, records of paint, windows or plumbing, furniture, 3D view | yes | yes |
| **Tenants** | Contacts, household, history, repairs, occupancy calendar, folders as ZIP | yes | yes |
| **Deadlines and taxes** | Rent, contracts, insurance, property tax and a yearly summary for the tax return | yes | yes |
| **House timeline** | Works, payments, tenants and repairs, newest first | yes | yes |
| **My money** | Monthly budget, accounts, forecast, similar houses, Euribor and rental law news | yes | yes |
| **Cybersecurity** | Devices on the home network, risky ports in plain language, alerts | yes | yes |
| **Smart home** | Lights and sockets through Home Assistant | yes | yes |
| **On the phone** | Quick expense widget, notifications, share a photo to the app, offline queue | | yes |

Languages: the web app has English, Portuguese, Spanish, French and German; the Android app has English and Portuguese.

## Screenshots

All screenshots use the built-in demo, with invented data.

### Android

| Home | Works | Property map |
| :-: | :-: | :-: |
| <img src="android/docs/screenshots/home-light.jpg" width="240" alt="Home with today's summary"> | <img src="android/docs/screenshots/works.jpg" width="240" alt="Budget and VAT"> | <img src="android/docs/screenshots/property-map.jpg" width="240" alt="Map with the house and comparable houses"> |
| **Tenants** | **House timeline** | **My money** |
| <img src="android/docs/screenshots/tenants.jpg" width="240" alt="Tenants, profit and folders"> | <img src="android/docs/screenshots/timeline.jpg" width="240" alt="Timeline of the house"> | <img src="android/docs/screenshots/money.jpg" width="240" alt="Money left this month"> |
| **Floor plan** | **3D view** | **Network security** |
| <img src="android/docs/screenshots/floor-plan.jpg" width="240" alt="Floor plan with records"> | <img src="android/docs/screenshots/floor-plan-3d.jpg" width="240" alt="The house in 3D"> | <img src="android/docs/screenshots/security.jpg" width="240" alt="Network security status"> |

### Web

| Overview | Similar houses |
| --- | --- |
| ![Budget, VAT and value](client/docs/screenshots/overview.jpg) | ![Listings compared with the house](client/docs/screenshots/similar-houses.jpg) |
| **Map** | **Home network security** |
| ![Map of the house and listings](client/docs/screenshots/map.jpg) | ![Security score of the network](client/docs/screenshots/security.jpg) |
| **Floor plan** | **3D view** |
| ![Flat floor plan](client/docs/screenshots/floor-plan.jpg) | ![The house in 3D](client/docs/screenshots/floor-plan-3d.jpg) |

## Architecture

### The whole system

One API and one database serve every client. The scanner and the optional integrations plug into the API.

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
    subgraph pc["My computer"]
        api["REST API<br/>FastAPI"]
        ai["Local vision model<br/>Ollama"]
    end
    subgraph supabase["Supabase"]
        auth["Auth"]
        db[("PostgreSQL<br/>Row Level Security")]
        files[("Private storage")]
    end
    subgraph outside["Public and optional services"]
        ine["INE prices"]
        news["News feeds"]
        postal["geoapi.pt"]
        ideal["Idealista API"]
        gmail["Dedicated Gmail"]
        osm["OpenStreetMap tiles"]
    end

    android -- "sign in" --> auth
    web -- "sign in" --> auth
    android -- "HTTPS + user token" --> api
    web -- "user token" --> api
    agent -- "scanner token" --> api
    api -- "acts as the user" --> db
    api --> files
    api --> ha
    api --> ai
    api --> ine & postal
    api -.-> ideal & gmail
    web --> news
    android --> news
    android --> osm
    web --> osm
```

The vision model runs **on the computer**: room photos and floor plans are not sent to a cloud AI. Its answers are suggestions that the owner confirms.

### Where it runs

```mermaid
flowchart LR
    subgraph phone["Phone"]
        app["Bastion app"]
    end
    subgraph tailnet["Tailscale private network"]
        s443["HTTPS 443"]
        s8444["HTTPS 8444"]
    end
    subgraph pc["Computer, listening on 127.0.0.1 only"]
        web["Web app"]
        api["API :8000"]
    end
    app --> s8444 --> api
    browser["Browser on my devices"] --> s443 --> web
    web --> api
```

Nothing is opened on the router or published to the internet: only devices signed in to the same Tailscale account get through.

### Inside the API

```mermaid
flowchart TB
    req["Request"] --> auth["auth: verify the token"]
    auth --> routes["routes and network<br/>one file per area"]
    routes --> schemas["schemas<br/>validate input and output"]
    routes --> services["services<br/>money, summary, agenda, tenants, similarity"]
    routes --> rules["security_rules<br/>port risk and alerts"]
    routes --> db["db: Supabase as that user"]
    routes --> storage["storage: private files, signed links"]
```

### Android modules

MVVM with unidirectional data flow, a domain layer of use cases, Hilt for dependency injection and one module per area.

```mermaid
flowchart TD
    app["app<br/>navigation, widget, jobs, sharing"] --> features
    features["feature:*<br/>login, home, works, property, finance, design,<br/>security, tenants, tenant-detail, calendar, files, timeline"]
    features --> domain["core:domain<br/>use cases"]
    features --> ui["core:ui<br/>theme, map, formatting"]
    domain --> data["core:data<br/>repositories: API or demo, Room, outbox"]
    data --> network["core:network<br/>HTTP, sign-in, encrypted session"]
    domain --> model["core:model<br/>entities and rules, plain Kotlin logic"]
    network --> model
```

### One screen, one direction

```mermaid
flowchart LR
    screen["Composable screen"] -- "events" --> vm["ViewModel"]
    vm -- "state" --> screen
    vm --> use["Use case"]
    use --> repo["Repository"]
    repo --> api["API"]
    repo --> saved[("Room")]
```

### Working without a network

Saved answers are shown first and marked as a copy until the server answers; a saved copy cannot be edited.

```mermaid
sequenceDiagram
    participant S as Screen
    participant R as Repository
    participant L as Room
    participant A as API
    S->>R: open
    R->>L: saved answer?
    L-->>S: shown at once, read only
    R->>A: ask again
    alt server reached
        A-->>L: save
        A-->>S: current data, editing allowed
    else no network
        L-->>S: saved data stays
    end
```

New expenses are written down before they are sent:

```mermaid
stateDiagram-v2
    [*] --> Queued: written on the phone
    Queued --> Sent: server has it
    Queued --> Queued: no network, try later
    Queued --> Refused: server says no
    Refused --> Queued: retry
    Refused --> [*]: discard
    Sent --> [*]
```

Each one has its own id, so sending it again after a lost answer adds nothing twice. Editing and deleting still need a connection.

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
    houses ||--o{ house_factors : "outlook of"
    houses ||--o{ condo_works : "condominium"
    houses ||--o{ loan_changes : "loan history"
    houses ||--o{ plan_rooms : draws
    plan_rooms ||--o{ plan_items : records
    plan_rooms ||--o{ plan_furniture : holds
    plan_rooms ||--o{ room_photos : shows
    houses ||--o{ tenants : rents
    tenants ||--o{ tenant_people : "lives with"
    tenants ||--o{ tenant_events : history
    tenants ||--o{ tenant_files : papers
```

The personal monthly budget (`user_budgets`) belongs to one person rather than to a house, and carries a version number: a save based on an old copy is rejected.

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

### Where files live

```mermaid
flowchart LR
    file["Invoice, photo or document"] --> api["API"]
    api --> q{"Gmail set up?"}
    q -- yes --> mail["Dedicated mailbox"]
    q -- no --> bucket["Supabase private bucket"]
    app["App"] -- "asks for a short-lived link" --> api
```

## Project status

| Part | State |
| --- | --- |
| API, database and access rules | Working, covered by tests |
| Web app and demo | Working |
| Native Android app | Working in the demo; several screens not yet tried with a real account |
| Offline | Reading and new expenses work; editing and deleting are next |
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
| [scripts](scripts) | Start everything, and start it with Windows |
| [backend](backend/README.md) | FastAPI service |
| [client](client/README.md) | Flet web app |
| [agent](agent/README.md) | Home network scanner |
| [supabase](supabase/README.md) | Migrations and isolation tests |
| [specs](specs) | A specification for each feature |

Each feature is specified before it is coded. The principles are in the [project constitution](.specify/memory/constitution.md).
