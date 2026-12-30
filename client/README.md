# Casa client

Proof of concept for task T003: pick a photo or PDF invoice and see its name, size and, for images, a preview. Nothing is uploaded or saved.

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

| File | Content |
|---|---|
| `attachment.py` | File validation and formatting, no UI code |
| `ui.py` | Flet screen |
| `main.py` | Entry point and command line options |
| `tests/` | Tests for `attachment.py` |

## Verification status

Verified on 2026-12-30:

- The unit tests pass.
- In a desktop Chromium-based browser on the same computer: a PNG shows its preview, name and size; a PDF shows its name and size; an 11 MB file is refused with a message. The layout also fits a 375x812 viewport. The test files were set on the browser's file input by a script, so the system file dialog was not exercised.

Not verified:

- A real Android phone, in the browser or as an APK.
- `flet build apk` and the `adb` command.
- `--lan` access from another device.
- iOS, Firefox, and JPEG or HEIC photos from a camera.

## Known limitations

- Files above about 16 MB reset the page to "No file selected" without an error, because the web server drops the connection. Files between 10 and 16 MB get a proper message. The real invoice upload (T011) should send files over HTTP instead.
- HEIC photos are accepted but have no preview.
- Only the file extension is checked, not the content. The backend must validate files when they are uploaded.
