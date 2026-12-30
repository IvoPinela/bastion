# Bastion client

Renovation tracker for web and Android: overview (budget, spent, variance, VAT shown separately, unfinished items), rooms with budget progress, expenses, quick expense entry with several lines and invoice attachments, and a house selector. The design rules are in [ux-principles.md](../.specify/memory/ux-principles.md).

The app starts on a sign-in screen. Signed in, it reads and writes through the [API](../backend/README.md). "Try the demo" uses invented data that is lost when the page reloads, and needs no account.

All commands are PowerShell, run from the project root (`casa_app`), after the setup in the [root README](../README.md).

## Settings

| Name | Value | Default |
|---|---|---|
| `SUPABASE_URL` | Project URL | none |
| `SUPABASE_ANON_KEY` | Publishable (anon) key; secret keys are refused | none |
| `BASTION_API_URL` | Where the API runs | `http://127.0.0.1:8000` |

Each is taken from the environment, else `client/settings.env`, else the project's `.env`. Without the first two only the demo works.

Accounts are not created in the app. Add yourself in the Supabase dashboard under Authentication, Users.

For an APK, put all three in `client/settings.env` before building, with the computer's home network address (`BASTION_API_URL=http://192.168.1.10:8000`). It is not committed. The address can also be changed on the phone's sign-in screen, but is not remembered after closing the app. Plain `http` is accepted only for home network addresses.

## Web, on this computer

Start the API first (see the backend README).

```powershell
.venv\Scripts\python client\main.py
```

The browser opens at <http://127.0.0.1:8550>. Press Ctrl+C to stop. Use `--port 8600` if port 8550 is busy.

## Phone from anywhere, with Tailscale

The computer runs the app and the local AI; the phone reaches it over a private,
encrypted network. Nothing is opened on the router or on the local network.

1. Install [Tailscale](https://tailscale.com/download) on the computer and on the phone,
   and sign in to both with the same account.
2. On the computer, from the repository root: `.\scripts\start.ps1`
3. The first time, Tailscale may print a link to turn on HTTPS for your network. Open it,
   accept, and run the script again.
4. On the phone, with Tailscale on, open the `https://...ts.net` address the script prints.

The computer must be on and awake. `.\scripts\start.ps1 -Off` stops the sharing. Anyone on
your Tailscale network can open the sign-in page, so add only your own devices.

## Android phone, in the browser

The phone and the computer must be on the same trusted Wi-Fi network.

```powershell
.venv\Scripts\python client\main.py --lan
Get-NetIPAddress -AddressFamily IPv4 | Where-Object PrefixOrigin -eq 'Dhcp' | Select-Object InterfaceAlias, IPAddress
```

Run the second command in another terminal, then open `http://<that IP>:8550` on the phone. If Windows Firewall asks, allow access on private networks only.

`--lan` has no encryption: your password and data cross the network in the clear between the phone and the computer. Anyone on the network can open the page (they see the sign-in screen and the demo). Use it only on a network you trust and stop it when you finish. The computer serving the page talks to the API, so `BASTION_API_URL` can stay at its default.

## Android phone, as an installed app (APK)

The client is configured for `flet build apk`, but no APK has been built yet. Building downloads several gigabytes; the sizes, PowerShell steps, camera limitation and remaining checks are in [specs/006-android](../specs/006-android/spec.md).

## Tests

```powershell
.venv\Scripts\python -m pytest client\tests
```

## Layout

| Path | Content |
|---|---|
| `main.py`, `ui.py` | Entry point; app shell, navigation, dialogs |
| `screens/` | Overview, rooms, expenses, add expense, shared widgets |
| `logic/` | Formatting, form validation, derived figures (no UI code) |
| `config.py` | Settings |
| `data/` | Records, `Repository` interface, API and in-memory implementations, sign-in, demo data |
| `core/` | Verbatim copies of `backend/app/services` |
| `attachment.py` | File validation |
| `assets/`, `tools/` | Icon and splash images, and the script that draws them |
| `tests/` | Tests for everything outside the screens |

Bottom navigation is used below 720 px wide, a side rail from there up. The layout follows the system light or dark theme unless Light or Dark is chosen in the menu (or with the button on the sign-in screen); the choice is remembered on the device. The same menu chooses English, Portuguese, Spanish, French or German; texts are in `i18n/catalog.txt`.

### Why `core/` is a copy

`flet build apk client` packages only the `client` folder, so the app cannot import from `backend/`. `money.py` and `summary.py` need only the standard library and are copied unchanged. A test fails if a copy differs from the original; after changing the backend files, copy them again:

```powershell
Copy-Item backend\app\services\money.py, backend\app\services\summary.py client\core\
```

Form limits (name and note lengths, number of lines) repeat those in `backend/app/schemas` and are not covered by that test.

### Data and session

- `data/http.py` loads a house once and reuses it until something is written or Reload is pressed.
- Requests block the UI while they run (15 second timeout).
- The session is kept in memory only: closing or reloading the app signs you out.
- Drafts stay in memory too, and are lost on sign-out; the data model has no table for them.

## Verification status

Verified on 2026-12-30:

- The unit tests pass.
- In the built-in browser on the same computer, at 375x812 and about 1200x900: overview, rooms, expense list and detail, delete and undo of an expense, resuming and saving a draft, saving an expense with its confirmation, field errors, adding a line, attaching a PNG (set on the file input by a script), switching house, and the refusal to delete a room in use. Both themes were seen. Screenshots are in [docs/screenshots](docs/screenshots).

- Sign-in and the data screens are tested against the real backend application with a fake database and fake Supabase Auth. In the browser, only the sign-in screen and entering the demo were seen.

Not verified:

- Signing in and working against the real Supabase project, including file upload, signed links and opening an invoice.
- A real Android phone, in the browser or as an APK, including the on-screen keyboard, camera and date picker.
- The date picker, creating a house or room, editing budgets, typing a new material, the room filter, discarding a draft, and resizing across 720 px while the app is open.
- Keyboard-only and screen reader use, contrast measurements, `--lan`.

## Known limitations

- An expense saved while the connection drops may be stored even though an error is shown. Reload before saving it again.
- Undo of a deleted expense records it again with new file copies.
- The server does not accept GIF or BMP files, although the file picker offers them; saving explains this.
- File sizes are not shown for stored files.
- A saved expense cannot be edited, only deleted and entered again. Undo right after saving returns it to a draft.
- Materials can be added but not renamed or removed. Houses cannot be deleted.
- A budget of zero means "not set".
- The VAT rate defaults to the last one used, or 23% for a house with no expenses.
- The date picker assumes the browser and the computer running the app share a time zone.
- Files above about 16 MB reset the page without an error, because the web server drops the connection. Files between 10 and 16 MB get a proper message.
- HEIC photos are accepted but have no preview.
- The client checks only the file extension; the API checks the content.
