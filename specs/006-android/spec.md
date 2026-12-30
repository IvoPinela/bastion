# 006: Android app

Package the Bastion client as an APK for the owner's phone. Personal use, installed by hand, no app store.

## Status on 2026-12-30

The client is configured for `flet build apk`. **No APK has been built yet** and nothing has run on an Android device.

| Item | State |
|---|---|
| Name and package id | `Bastion`, `app.bastion.home` (`client/pyproject.toml`). Changing the id after the first install creates a second app. |
| Permissions | `INTERNET` only. No camera or storage permission. |
| Icon and splash | Original artwork in `client/assets/`, drawn by `client/tools/make_artwork.py`. |
| Packaged files | The `client` folder without `tests`, `docs`, `tools`, `README.md`. A test fails if the app imports something that is neither local, standard library nor listed in `dependencies`. |
| Back button | Closes the expense form (keeping a draft), then returns to the overview, then leaves the app. Dialogs close first. |
| Safe areas | The whole layout is inside `ft.SafeArea`. |
| Keyboard | Amount and rate fields use the phone keypad, because Flet 1.2.2's numeric keyboard has no decimal key. |
| Touch targets | Buttons are 48 px high; the theme pads smaller Material controls to 48 px. |
| Invoice | System file picker: photos and PDFs already on the phone. |

## Camera

Flet 1.2.2's `FilePicker` has no capture option, so the APK cannot open the camera. The app tells Android users to take the photo first and then attach it.

Capturing inside the app needs the extra package `flet-camera==1.2.2` (not installed), the `android.permission.CAMERA` permission and a capture screen with preview and shutter.

## Remaining

1. Build the APK and fix whatever the first build reveals.
2. Check on the phone:
   - the app starts, with icon and splash in light and dark;
   - the back button in the form, on each tab, with a dialog or date picker open;
   - the keypad offers a comma or point, and the focused field and the Save button stay visible with the keyboard open;
   - nothing is hidden under the status or gesture bar, in portrait and landscape;
   - attaching a JPG, a PDF and a HEIC photo (HEIC may be greyed out in the picker);
   - a full-size camera photo against the 10 MB limit;
   - the date picker gives the chosen day.
3. Camera capture, if attaching from the phone is not enough.
4. Data. The APK currently has demo data that is lost when the app closes. When sign-in and the API are connected:
   - the phone needs a backend address it can reach (`127.0.0.1` is the phone itself), over HTTPS;
   - every new third-party import must be added to `client/pyproject.toml`, and packages with native code need Android wheels;
   - `.env` is not packaged, so public settings need another way in; the `service_role` key must never be in the APK;
   - the session must survive an app restart, stored privately;
   - the back button must still work before sign-in (`bind_back_button` accepts `None` for the app).
5. A signing key of your own (see below) before the app holds data worth keeping.

## Downloads to approve before building

The first build downloads all of this. Only the first two rows are approved by running step 2 below; the rest is fetched by step 3.

| What | From | Size |
|---|---|---|
| `flet-cli==1.2.2` and its Python dependencies | PyPI | under 50 MB (estimate) |
| Flutter SDK 3.50.4 for Windows | storage.googleapis.com | 1.87 GB (size reported by the server) |
| JDK 21 | Flet's JDK download | about 205 MB (size of the Temurin 21 zip) |
| Android command-line tools | dl.google.com | about 145 MB |
| Android platform, build tools, NDK, CMake | dl.google.com | 1 to 2 GB (estimate) |
| Gradle, Android and Dart libraries, Flutter engine files | Gradle, Maven, pub.dev, Google | 1 to 2 GB (estimate) |
| Python runtime for Android, wheels, Flet build template | GitHub, PyPI | about 100 MB (estimate) |

Total: roughly 4.5 to 6.5 GB, and about 15 GB of disk. Drive C: had 438 GB free.

This computer already has Android Studio and an SDK in `%LOCALAPPDATA%\Android\Sdk` (platforms 36 and 37, build tools 35 and 36, platform tools; no NDK, CMake or command-line tools), which Flet should reuse. Flutter and `%USERPROFILE%\java` are absent.

## Build steps (PowerShell)

```powershell
# 1. From the project root, with the virtual environment already set up
Set-Location C:\Project\ESP32\casa_app
.venv\Scripts\python -m pytest client\tests

# 2. Download: the build tool
.venv\Scripts\python -m pip install flet-cli==1.2.2

# 3. Download on first run, then build one APK per processor type
$env:PYTHONUTF8 = '1'
.venv\Scripts\flet build apk client --split-per-abi

# 4. Find the APKs; a phone normally needs the arm64-v8a one
Get-ChildItem client\build\apk\*.apk

# 5. Install with USB debugging enabled on the phone
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
& $adb devices
& $adb install -r (Get-ChildItem client\build\apk\*arm64*.apk | Select-Object -First 1).FullName
```

Without a cable, copy the APK to the phone, open it and allow installation from that source.

The build may ask you to accept Android SDK licences; read and accept them yourself. If it stops with a message about symlinks, Windows Developer Mode has to be turned on (Settings, System, For developers).

### Signing key (optional at first)

Without a key, the APK is signed with this computer's debug key. An APK signed with another key cannot update it: the app must be uninstalled first, which deletes its data.

```powershell
& "C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe" -genkeypair -v `
    -keystore "$env:USERPROFILE\bastion-upload.jks" -alias upload -keyalg RSA -keysize 2048 -validity 10000

$env:FLET_ANDROID_SIGNING_KEY_STORE = "$env:USERPROFILE\bastion-upload.jks"
# Type the password at the prompt of this session only; never commit it or the .jks file.
$env:FLET_ANDROID_SIGNING_KEY_STORE_PASSWORD = [Net.NetworkCredential]::new('', (Read-Host -AsSecureString 'Keystore password')).Password
.venv\Scripts\flet build apk client --split-per-abi
```

Back up the key file and its password.

## Sources

- <https://flet.dev/docs/publish/> and <https://flet.dev/docs/publish/android/>
- Installed `flet` 1.2.2: `controls/services/file_picker.py`, `app.py`, `version.py`
- Flet v1.2.2 client source: `view.dart` (back button), `form_field.dart` (keyboard types)
