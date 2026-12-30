# Bastion client

Renovation tracker for web and Android: overview (budget, spent, variance, VAT shown separately, unfinished items), rooms with budget progress, expenses, quick expense entry with several lines and invoice attachments, and a house selector. The design rules are in [ux-principles.md](../.specify/memory/ux-principles.md).

**There is no database yet.** The app starts with invented demo data, says so on screen, and loses every change when the page reloads. Each browser tab has its own copy.

All commands are PowerShell, run from the project root (`casa_app`), after the setup in the [root README](../README.md).

## Web, on this computer

```powershell
.venv\Scripts\python client\main.py
```

The browser opens at <http://127.0.0.1:8550>. Press Ctrl+C to stop. Use `--port 8600` if port 8550 is busy.

## Android phone, in the browser

The phone and the computer must be on the same trusted Wi-Fi network.

```powershell
.venv\Scripts\python client\main.py --lan
Get-NetIPAddress -AddressFamily IPv4 | Where-Object PrefixOrigin -eq 'Dhcp' | Select-Object InterfaceAlias, IPAddress
```

Run the second command in another terminal, then open `http://<that IP>:8550` on the phone. If Windows Firewall asks, allow access on private networks only.

`--lan` has no sign-in and no encryption. Anyone on the network can open the page, so stop it when you finish.

## Android phone, as an installed app (APK)

This needs tools that are not part of the project setup. The first build downloads several gigabytes (Flutter SDK, JDK, Android SDK).

```powershell
.venv\Scripts\python -m pip install flet-cli==1.2.2
.venv\Scripts\flet build apk client
```

The APK is written under `client\build\apk\`. Copy it to the phone and open it, or, with USB debugging enabled and `adb` on the path:

```powershell
adb install -r (Get-ChildItem client\build\apk\*.apk | Select-Object -First 1).FullName
```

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
| `data/` | Records, `Repository` interface, in-memory implementation, demo data |
| `core/` | Verbatim copies of `backend/app/services` |
| `attachment.py` | File validation |
| `tests/` | Tests for everything outside the screens |

Bottom navigation is used below 720 px wide, a side rail from there up. The layout follows the system light or dark theme.

### Why `core/` is a copy

`flet build apk client` packages only the `client` folder, so the app cannot import from `backend/`. `money.py` and `summary.py` need only the standard library and are copied unchanged. A test fails if a copy differs from the original; after changing the backend files, copy them again:

```powershell
Copy-Item backend\app\services\money.py, backend\app\services\summary.py client\core\
```

Form limits (name and note lengths, number of lines) repeat those in `backend/app/schemas` and are not covered by that test.

### Replacing the demo data with the API

Implement `data.repository.Repository` and pass it to `BastionApp` in `ui.build_page`. The methods are synchronous, so decide then whether the screens become async. Drafts exist only in the client interface; the data model has no table for them.

## Verification status

Verified on 2026-12-30:

- The unit tests pass.
- In the built-in browser on the same computer, at 375x812 and about 1200x900: overview, rooms, expense list and detail, delete and undo of an expense, resuming and saving a draft, saving an expense with its confirmation, field errors, adding a line, attaching a PNG (set on the file input by a script), switching house, and the refusal to delete a room in use. Both themes were seen. Screenshots are in [docs/screenshots](docs/screenshots).

Not verified:

- A real Android phone, in the browser or as an APK, including the on-screen keyboard, camera and date picker.
- The date picker, creating a house or room, editing budgets, typing a new material, the room filter, discarding a draft, and resizing across 720 px while the app is open.
- Keyboard-only and screen reader use, contrast measurements, `--lan`.

## Known limitations

- Nothing is stored; see above.
- A saved expense cannot be edited, only deleted and entered again. Undo right after saving returns it to a draft.
- Materials can be added but not renamed or removed. Houses cannot be deleted.
- A budget of zero means "not set".
- The VAT rate defaults to the last one used, or 23% for a house with no expenses.
- The date picker assumes the browser and the computer running the app share a time zone.
- Files above about 16 MB reset the page without an error, because the web server drops the connection. Files between 10 and 16 MB get a proper message. The real invoice upload (T011) should send files over HTTP instead.
- HEIC photos are accepted but have no preview.
- Only the file extension is checked, not the content. The backend must validate files when they are uploaded.
