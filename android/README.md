# Bastion for Android

Kotlin and Jetpack Compose, following Google's recommended app architecture: MVVM with
unidirectional data flow, a domain layer of use cases, and one module per area.

| Module | What it holds |
|---|---|
| `app` | Entry point and navigation between areas |
| `core:model` | Entities and business rules, with their tests |
| `core:network` | HTTP client, sign-in and the encrypted session |
| `core:data` | Repositories (the real API or an in-memory demo), saved answers in Room and the offline queue |
| `core:domain` | Use cases, one per action |
| `core:ui` | Theme and its choice, the map and shared formatting |
| `feature:*` | Screens and view models: login, home, works, property, finance, design, security, tenants, tenant-detail, calendar, files, timeline |

Dependencies are injected with Hilt. `SessionManager` holds who is signed in, and
`RepositoryModule` hands each view model the real repository or the demo one.

## Build

Needs the Android SDK and JDK 17 or newer. From this folder:

    ./gradlew :app:assembleDebug testDebugUnitTest

The APK is `app/build/outputs/apk/debug/app-debug.apk`.

The build reads `SUPABASE_URL` and `SUPABASE_ANON_KEY` (the publishable key only) from `../.env`.
The server address can be typed on the sign-in screen, or preset with `BASTION_API_URL` in
`local.properties`.

## Reaching the computer

`..\scripts\start.ps1` shares the API with your Tailscale devices on port 8444. The phone
needs Tailscale on, signed in with the same account.
