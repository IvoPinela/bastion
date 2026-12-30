"""Home network security: status, alerts, devices and scanners (specification 003).

The status is words, not a score: a scan of common TCP ports cannot say that a
network is safe, only what it saw and when.
"""

import re
from dataclasses import dataclass
from datetime import UTC, datetime, timedelta
from uuid import uuid4

import flet as ft

from data.repository import RepositoryError
from data.security import MAX_LABEL, Alert, Device, Port, Scanner
from i18n import tr
from logic.formatting import day
from screens.common import (
    M, S, TOUCH, card, grid, heading, muted, pair, secondary_button, status_line, title,
)

STALE_AFTER = timedelta(days=7)
FIRST_ALERTS = 10
FIRST_DEVICES = 20
RECENT_ACKNOWLEDGED = 5
MAX_HARMLESS_PORTS = 12


@dataclass(frozen=True)
class Risk:
    """Plain words for one of the backend's port rules (app/security_rules/rules.py)."""

    severity: str
    ports: frozenset[tuple[int, str]]
    services: frozenset[str]
    why: str
    todo: str
    ignore_service_on: frozenset[int] = frozenset()


def _tcp(*numbers: int) -> frozenset[tuple[int, str]]:
    return frozenset((number, "tcp") for number in numbers)


RISKS = (
    Risk("critical", _tcp(23, 2323), frozenset({"telnet"}),
         "Telnet lets someone control the device, and sends passwords that others can read.",
         "Turn Telnet off in the device settings. If you need remote access, use SSH."),
    Risk("critical", _tcp(5555), frozenset({"adb"}),
         "Android debugging (ADB) is open: anyone on your network may get full control.",
         "In the developer options of the device, turn off wireless or network debugging."),
    Risk("critical", _tcp(2375), frozenset({"docker"}),
         "The Docker API is open: it can give full control of that computer.",
         "Stop exposing it on the network. Use the local socket or require TLS certificates."),
    Risk("warning", _tcp(21), frozenset({"ftp"}),
         "FTP sends passwords and files that others on the network can read.",
         "Turn FTP off, or use SFTP instead."),
    Risk("warning", frozenset({(69, "udp")}), frozenset({"tftp"}),
         "TFTP hands out files without asking for a password.",
         "Turn it off unless a device needs it to start or update."),
    Risk("warning", _tcp(139, 445), frozenset({"microsoft-ds", "netbios-ssn"}),
         "Windows file sharing is a common way for malware to spread between computers.",
         "Turn sharing off if you do not use it. Otherwise use passwords and install updates."),
    Risk("warning", _tcp(3389), frozenset({"ms-wbt-server"}),
         "Remote Desktop lets someone control the computer and is often attacked.",
         "Turn it off if unused. Otherwise use a strong password and never open it to the internet."),
    Risk("warning", _tcp(5900, 5901, 5902), frozenset({"vnc"}),
         "Screen sharing (VNC) is often unprotected or weakly protected.",
         "Turn it off if unused. Otherwise set a strong password."),
    Risk("warning", _tcp(1883), frozenset({"mqtt"}),
         "MQTT without encryption lets others on the network read smart home messages.",
         "Require a password and use the encrypted port 8883.", frozenset({8883})),
    Risk("warning", frozenset({(161, "udp")}), frozenset({"snmp"}),
         "SNMP can reveal details of the device and often keeps a default password.",
         "Turn it off, or use SNMP version 3."),
)

SEVERITIES = {  # rank, word, icon
    "critical": (0, "Critical", ft.Icons.DANGEROUS_OUTLINED),
    "warning": (1, "Warning", ft.Icons.WARNING_AMBER),
    "info": (2, "Information", ft.Icons.INFO_OUTLINE),
}


def find_risk(number: int, protocol: str, service: str | None) -> Risk | None:
    """The same matching as the backend: port number first, then service name."""
    for risk in RISKS:
        if (number, protocol) in risk.ports:
            return risk
    service = (service or "").lower()
    for risk in RISKS:
        if (service in risk.services and number not in risk.ignore_service_on
                and any(protocol == expected for _, expected in risk.ports)):
            return risk
    return None


def _port_risk(port: Port) -> Risk | None:
    return find_risk(port.port, port.protocol, port.service)


def alert_ports(alert: Alert) -> list[tuple[int, str]]:
    """The ports named in the backend's message, which holds only fixed text and numbers."""
    return [(int(n), p) for n, p in re.findall(r"\b(\d{1,5})/(tcp|udp)\b", alert.message)]


# --- Status ----------------------------------------------------------------------


@dataclass(frozen=True)
class Status:
    level: str
    headline: str
    detail: str
    last_scan: datetime | None
    stale: bool
    counts: dict[str, int]
    """Open alerts by severity."""
    unknown: int
    risky_open: int
    worst_port: str


def assess(
    scanners: list[Scanner], devices: list[Device], alerts: list[Alert], now: datetime
) -> Status:
    """What can honestly be said. ``alerts`` are the ones not acknowledged."""
    seen = [s.last_seen_at for s in scanners if s.last_seen_at]
    seen += [d.last_seen_at for d in devices]
    last_scan = max(seen, default=None)
    active = [s for s in scanners if not s.revoked_at]
    stale = last_scan is not None and (not active or now - last_scan > STALE_AFTER)
    counts = {level: sum(a.severity == level for a in alerts) for level in SEVERITIES}
    risks = [r for d in devices for p in d.ports if p.open and (r := _port_risk(p))]
    worst = min((r.severity for r in risks), key=lambda s: SEVERITIES[s][0], default="")
    unknown = sum(not d.known for d in devices)

    if last_scan is None:
        level, headline, detail = ("unknown", tr("Not monitored yet"), tr(
            "No scan has arrived, so nothing is known about this network.")
            if not active else tr("A scanner is registered but has not sent a scan yet."))
    elif counts["critical"] or worst == "critical":
        level, headline = "critical", tr("Act now")
        detail = tr("Something on your network can give others control of a device.")
    elif counts["warning"] or worst == "warning":
        level, headline = "warning", tr("Needs attention")
        detail = tr("Check the alerts and the risky ports below.")
    elif stale:
        level, headline = "stale", tr("Out of date")
        detail = tr("The results are too old to tell how things are now.")
    elif not devices:
        level, headline = "review", tr("No devices found")
        detail = tr("The last scan found nothing. Check the ranges set in the scanner.")
    elif unknown or counts["info"]:
        level, headline = "review", tr("Worth a look")
        detail = tr("Confirm that you recognise every device and change.")
    else:
        level, headline = "ok", tr("Nothing needs attention")
        detail = tr("No open alerts, no risky ports found and every device is known.")
    return Status(level, headline, detail, last_scan, stale, counts, unknown, len(risks), worst)


STATUS_ICONS = {
    "unknown": ft.Icons.HELP_OUTLINE,
    "critical": ft.Icons.DANGEROUS_OUTLINED,
    "warning": ft.Icons.WARNING_AMBER,
    "stale": ft.Icons.HISTORY,
    "review": ft.Icons.INFO_OUTLINE,
    "ok": ft.Icons.CHECK_CIRCLE_OUTLINE,
}


def _moment(value: datetime) -> str:
    local = value.astimezone()
    return f"{day(local.date())}, {local:%H:%M}"


def _device_label(device: Device) -> str:
    return device.name or device.hostname or device.vendor or device.ip or device.mac


def _status_card(status: Status, total: int) -> ft.Control:
    color = ft.Colors.ERROR if status.level == "critical" else None
    rows: list[ft.Control] = [
        ft.Row(spacing=S, controls=[
            ft.Icon(STATUS_ICONS[status.level], size=32, color=color),
            ft.Text(status.headline, size=26, weight=ft.FontWeight.W_700, color=color, expand=True),
        ]),
        ft.Text(status.detail),
        pair(tr("Last scan"), _moment(status.last_scan) if status.last_scan else tr("Never")),
    ]
    if status.stale:
        rows.append(status_line(
            ft.Icons.HISTORY, tr("These results are not current. Check that the scanner is running.")
        ))
    if status.last_scan:
        rows += [
            *[pair(tr('Open alerts: {0}', tr(word)), str(status.counts[level]))
              for level, (_, word, _) in SEVERITIES.items()],
            pair(tr("Risky ports still open"), str(status.risky_open)),
            pair(tr("Devices found"), str(total)),
            pair(tr("Not yet marked as known"), str(status.unknown)),
        ]
    rows.append(muted(tr(
        "Limits: only the 1000 most common TCP ports are checked. Passwords, software updates "
        "and access from the internet are not checked, so this is not a guarantee of security."
    )))
    return card(*rows)


# --- Alerts ----------------------------------------------------------------------


def explain(alert: Alert, device: Device | None) -> tuple[str, list[tuple[str, str]]]:
    """A heading and (what it means, what to do) pairs in the user's language."""
    if alert.kind == "new_device":
        meaning = tr("A device that had not been seen before joined your network.")
        if "randomised" in alert.message:
            meaning += " " + tr(
                "Its address is randomised, as phones and laptops do, so it may be one you have."
            )
        return tr("New device"), [(meaning, tr(
            "If you recognise it, mark it as known. If not, remove it in your router "
            "and change the Wi-Fi password."
        ))]
    ports = alert_ports(alert)
    listed = ", ".join(f"{n}/{p}" for n, p in ports)
    if alert.kind == "new_port":
        return tr("Newly open port"), [(
            tr("The device started accepting connections on: {0}.", listed),
            tr("This is normal after installing an app or turning on a feature. "
               "If you did neither, check the settings of the device."),
        )]
    services = {(p.port, p.protocol): p.service for p in device.ports} if device else {}
    risks = dict.fromkeys(
        r for n, p in ports if (r := find_risk(n, p, services.get((n, p))))
    )
    found = [(tr(r.why), tr(r.todo)) for r in risks]
    # A rule this app does not know yet: show what the server said.
    if not found:
        found = [(alert.message, tr("Check the settings of the device."))]
    return tr('Risky open port: {0}', listed), found


def _set_alert(app, alert: Alert, acknowledged: bool) -> None:
    house_id = alert.house_id

    def act():
        app.repo.set_alert(house_id, alert.id, acknowledged)
        app.render()

        def undo():
            app.repo.set_alert(house_id, alert.id, not acknowledged)
            app.render()

        app.notify(tr("Alert closed.") if acknowledged else tr("Alert reopened."), undo)

    app.attempt(act)


def _alert_card(app, alert: Alert, device: Device | None, rooms: dict) -> ft.Control:
    _, word, icon = SEVERITIES.get(alert.severity, SEVERITIES["info"])
    color = ft.Colors.ERROR if alert.severity == "critical" else None
    name, explanations = explain(alert, device)
    rows: list[ft.Control] = [
        status_line(icon, f"{tr(word)} · {name}", color),
    ]
    if device:
        where = rooms.get(device.room_id)
        rows.append(muted(" · ".join(filter(None, [_device_label(device), device.ip, where]))))
    for meaning, todo in explanations:
        rows += [ft.Text(meaning), ft.Text(tr('What to do: {0}', todo), weight=ft.FontWeight.W_500)]
    if device and alert.kind != "new_device":
        now_open = {(p.port, p.protocol) for p in device.ports if p.open}
        if not now_open.intersection(alert_ports(alert)):
            rows.append(status_line(
                ft.Icons.CHECK_CIRCLE_OUTLINE, tr("Closed in the latest scan of this device.")
            ))
    rows.append(muted(tr('Raised {0}', _moment(alert.created_at))))
    buttons: list[ft.Control] = [
        secondary_button(tr("I have dealt with it"), lambda e: _set_alert(app, alert, True),
                         ft.Icons.DONE),
    ]
    if device:
        buttons.append(secondary_button(
            tr("Edit device"), lambda e: edit_device(app, device), ft.Icons.EDIT_OUTLINED
        ))
    rows.append(ft.Row(wrap=True, spacing=S, run_spacing=S, controls=buttons))
    return card(*rows)


def _show_more(app, name: str, step: int) -> ft.Control:
    def more(e):
        setattr(app, name, getattr(app, name, step) + step)
        app.render()

    return secondary_button(tr("Show more"), more, ft.Icons.EXPAND_MORE)


def _alerts_section(app, alerts, devices: dict, rooms: dict) -> list[ft.Control]:
    ordered = sorted(alerts, key=lambda a: SEVERITIES.get(a.severity, SEVERITIES["info"])[0])
    shown = getattr(app, "security_alerts_shown", FIRST_ALERTS)
    section: list[ft.Control] = [heading(tr('Open alerts ({0})', len(alerts)))]
    if not alerts:
        return [*section, muted(tr("No open alerts."))]
    section.append(muted(tr("Closing an alert does not change the device. Fix it first.")))
    section.append(grid(
        [_alert_card(app, a, devices.get(a.device_id), rooms) for a in ordered[:shown]]
    ))
    if len(ordered) > shown:
        section.append(_show_more(app, "security_alerts_shown", FIRST_ALERTS))
    return section


def _acknowledged_section(app, devices: dict) -> list[ft.Control]:
    closed = app.repo.list_alerts(app.house.id, acknowledged=True, limit=RECENT_ACKNOWLEDGED)
    if not closed:
        return []
    rows: list[ft.Control] = [heading(tr("Recently closed alerts"))]
    for alert in closed:
        device = devices.get(alert.device_id)
        name, _ = explain(alert, device)
        rows.append(ft.Row(spacing=S, controls=[
            ft.Column(expand=True, spacing=0, controls=[
                ft.Text(name), muted(_device_label(device) if device else ""),
            ]),
            ft.IconButton(
                ft.Icons.UNDO, tooltip=tr('Reopen: {0}', name), width=TOUCH, height=TOUCH,
                on_click=lambda e, a=alert: _set_alert(app, a, False),
            ),
        ]))
    return [card(*rows)]


# --- Devices ---------------------------------------------------------------------


def _change_device(app, device: Device, changes: dict) -> None:
    def act():
        app.repo.update_device(device.house_id, device.id, changes)
        app.render()

        def undo():
            app.repo.update_device(
                device.house_id, device.id, {key: getattr(device, key) for key in changes}
            )
            app.render()

        app.notify(tr("Saved."), undo)

    app.attempt(act)


def edit_device(app, device: Device) -> None:
    def show():
        rooms = app.repo.list_rooms(device.house_id)
        name = ft.TextField(label=tr("Name"), value=device.name or "", max_length=MAX_LABEL)
        room = ft.Dropdown(
            label=tr("Room"),
            value=str(device.room_id) if device.room_id else "",
            options=[ft.DropdownOption(key="", text=tr("No room"))]
            + [ft.DropdownOption(key=str(r.id), text=r.name) for r in rooms],
        )
        known = ft.Checkbox(label=tr("I recognise this device"), value=device.known)

        def save(e):
            changes = {}
            new_name = (name.value or "").strip() or None
            if new_name != device.name:
                changes["name"] = new_name
            chosen = next((r.id for r in rooms if str(r.id) == room.value), None)
            if chosen != device.room_id:
                changes["room_id"] = chosen
            if bool(known.value) != device.known:
                changes["known"] = bool(known.value)
            app.close_dialog()
            if changes:  # The API refuses an empty change.
                _change_device(app, device, changes)

        app.page.show_dialog(ft.AlertDialog(
            title=ft.Text(tr("Edit device")),
            scrollable=True,
            content=ft.Column(
                width=360, tight=True, spacing=M, controls=[name, room, known],
                horizontal_alignment=ft.CrossAxisAlignment.STRETCH,
            ),
            actions=[
                ft.TextButton(tr("Cancel"), height=TOUCH, on_click=lambda e: app.close_dialog()),
                ft.FilledButton(tr("Save"), height=TOUCH, on_click=save),
            ],
        ))

    app.attempt(show)


def _port_rows(device: Device) -> list[ft.Control]:
    open_ports = [p for p in device.ports if p.open]
    if not open_ports:
        return [muted(tr("No open ports found."))]

    def text(port: Port) -> str:
        return f"{port.port}/{port.protocol}" + (f" ({port.service})" if port.service else "")

    rows: list[ft.Control] = [muted(tr("Open ports"))]
    harmless = []
    for port in open_ports:
        risk = _port_risk(port)
        if risk is None:
            harmless.append(text(port))
            continue
        _, word, icon = SEVERITIES[risk.severity]
        rows.append(status_line(
            icon, f"{text(port)} · {tr(word)}. {tr(risk.why)}",
            ft.Colors.ERROR if risk.severity == "critical" else None,
        ))
    if harmless:
        listed = ", ".join(harmless[:MAX_HARMLESS_PORTS])
        if len(harmless) > MAX_HARMLESS_PORTS:
            listed += " " + tr('and {0} more', len(harmless) - MAX_HARMLESS_PORTS)
        rows.append(ft.Text(tr('No known risk: {0}', listed)))
    return rows


def _device_card(app, device: Device, rooms: dict) -> ft.Control:
    rows: list[ft.Control] = [
        heading(_device_label(device)),
        status_line(
            ft.Icons.VERIFIED_USER_OUTLINED if device.known else ft.Icons.HELP_OUTLINE,
            tr("Known device") if device.known else tr("Not yet marked as known"),
        ),
        pair(tr("Room"), rooms.get(device.room_id) or "-"),
        pair(tr("IP address"), device.ip or "-"),
        pair(tr("MAC address"), device.mac),
    ]
    reported = " · ".join(filter(None, [device.hostname, device.vendor]))
    if reported:
        rows.append(muted(tr('Reported by the device: {0}', reported)))
    rows.append(muted(tr('Last seen {0}', _moment(device.last_seen_at))))
    rows += _port_rows(device)
    buttons: list[ft.Control] = []
    if not device.known:
        buttons.append(secondary_button(
            tr("Mark as known"), lambda e: _change_device(app, device, {"known": True}),
            ft.Icons.DONE,
        ))
    buttons.append(secondary_button(
        tr("Edit device"), lambda e: edit_device(app, device), ft.Icons.EDIT_OUTLINED
    ))
    rows.append(ft.Row(wrap=True, spacing=S, run_spacing=S, controls=buttons))
    return card(*rows)


def _devices_section(app, devices: list[Device], rooms: dict) -> list[ft.Control]:
    section: list[ft.Control] = [heading(tr('Devices ({0})', len(devices)))]
    if not devices:
        return [*section, muted(tr("Devices appear here after the first scan."))]

    def urgency(device: Device):
        ranks = [SEVERITIES[r.severity][0]
                 for p in device.ports if p.open and (r := _port_risk(p))]
        return min(ranks, default=len(SEVERITIES)), device.known

    ordered = sorted(devices, key=urgency)  # stable: most recently seen first
    shown = getattr(app, "security_devices_shown", FIRST_DEVICES)
    section.append(grid([_device_card(app, d, rooms) for d in ordered[:shown]]))
    if len(ordered) > shown:
        section.append(_show_more(app, "security_devices_shown", FIRST_DEVICES))
    return section


# --- Scanners --------------------------------------------------------------------


def _agent_address(app) -> tuple[str, str]:
    """The address to put in the scanner's settings, and what to know about it."""
    url = getattr(app.repo, "api_url", "").rstrip("/")
    local = re.match(r"http://(localhost|127\.0\.0\.1|\[::1\])(:\d+)?(/|$)", url)
    if url.startswith("https://") or local:
        return url, ""
    return "http://127.0.0.1:8000", tr(
        "The scanner only accepts HTTPS, or plain HTTP on the same computer as the server. "
        "Use the address above if both run on one computer."
    )


def _show_token(app, scanner: Scanner, token: str) -> None:
    """The only moment the token can be seen."""
    address, note = _agent_address(app)
    settings = (
        f"BASTION_API_URL={address}\n"
        f"BASTION_SCANNER_TOKEN={token}\n"
        "BASTION_RANGES=192.168.1.0/24"
    )
    copy_button = ft.OutlinedButton(tr("Copy settings"), icon=ft.Icons.COPY, height=TOUCH)

    async def copy(e):
        await ft.Clipboard().set(settings)
        copy_button.content = tr("Copied")
        app.page.update()

    copy_button.on_click = copy
    steps = [
        tr("1. On a computer at home, install Python 3.13 and Nmap (with Npcap)."),
        tr("2. Put the lines below in the file agent/.env."),
        tr("3. Change the range to the one of your home network, shown in your router."),
        tr("4. From the agent folder, run: {0}", r"..\.venv\Scripts\python -m bastion_scanner"),
        tr("5. To scan regularly, schedule that command in the Windows Task Scheduler."),
    ]
    warnings = [
        status_line(ft.Icons.KEY, tr(
            "Copy the token now. It is shown only once; if you lose it, revoke this scanner "
            "and create another."
        )),
        muted(tr("Keep it secret. Only scan networks you own or are allowed to scan.")),
    ]
    if app.repo.is_demo:
        warnings.insert(0, status_line(
            ft.Icons.SCIENCE_OUTLINED, tr("Demo: this token does not work.")
        ))
    app.page.show_dialog(ft.AlertDialog(
        modal=True,
        title=ft.Text(tr('Set up {0}', scanner.name)),
        scrollable=True,
        content=ft.Column(
            width=420, tight=True, spacing=S,
            horizontal_alignment=ft.CrossAxisAlignment.STRETCH,
            controls=[
                *warnings,
                *[ft.Text(step) for step in steps],
                ft.Text(settings, selectable=True, font_family="monospace"),
                *([muted(note)] if note else []),
                copy_button,
            ],
        ),
        actions=[
            ft.FilledButton(tr("I have saved the token"), height=TOUCH,
                            on_click=lambda e: app.close_dialog()),
        ],
    ))


def add_scanner(app) -> None:
    house_id = app.house.id
    name = ft.TextField(
        label=tr("Name (for example the computer it runs on)"), autofocus=True,
        max_length=MAX_LABEL,
    )

    def create(e):
        if not (name.value or "").strip():
            name.error = tr("Enter a name.")
            app.page.update()
            return
        try:
            scanner, token = app.repo.create_scanner(house_id, name.value)
        except RepositoryError as error:
            app.close_dialog()
            app.attempt(lambda: _raise(error))  # signs out when the session is over
            return
        app.close_dialog()
        app.render()
        _show_token(app, scanner, token)

    app.page.show_dialog(ft.AlertDialog(
        title=ft.Text(tr("Add scanner")),
        content=ft.Column(width=360, tight=True, controls=[name]),
        actions=[
            ft.TextButton(tr("Cancel"), height=TOUCH, on_click=lambda e: app.close_dialog()),
            ft.FilledButton(tr("Create"), height=TOUCH, on_click=create),
        ],
    ))


def _raise(error: Exception):
    raise error


def revoke_scanner(app, scanner: Scanner) -> None:
    def revoke(e):
        app.close_dialog()

        def act():
            app.repo.revoke_scanner(scanner.house_id, scanner.id)
            app.render()
            app.notify(tr("Scanner revoked."))

        app.attempt(act)

    app.page.show_dialog(ft.AlertDialog(
        title=ft.Text(tr('Revoke {0}?', scanner.name)),
        content=ft.Text(tr(
            "Its token stops working and this cannot be undone. What it already found is kept."
        )),
        actions=[
            ft.TextButton(tr("Cancel"), height=TOUCH, on_click=lambda e: app.close_dialog()),
            ft.FilledButton(tr("Revoke"), height=TOUCH, on_click=revoke),
        ],
    ))


def _scanners_card(app, scanners: list[Scanner]) -> ft.Control:
    rows: list[ft.Control] = [
        heading(tr("Scanners")),
        muted(tr("A scanner is a small program on a computer at home that looks for devices.")),
    ]
    for scanner in scanners:
        if scanner.revoked_at:
            state = tr('Revoked {0}', _moment(scanner.revoked_at))
        elif scanner.last_seen_at:
            state = tr('Last scan sent {0}', _moment(scanner.last_seen_at))
        else:
            state = tr("No scan received yet")
        rows.append(ft.Row(spacing=S, controls=[
            ft.Column(expand=True, spacing=0, controls=[ft.Text(scanner.name), muted(state)]),
            *([] if scanner.revoked_at else [ft.IconButton(
                ft.Icons.BLOCK, tooltip=tr('Revoke {0}', scanner.name), width=TOUCH,
                height=TOUCH, on_click=lambda e, s=scanner: revoke_scanner(app, s),
            )]),
        ]))
    rows.append(secondary_button(tr("Add scanner"), lambda e: add_scanner(app), ft.Icons.ADD))
    return card(*rows)


# --- The screen ------------------------------------------------------------------


def security_view(app) -> list[ft.Control]:
    repo, house_id = app.repo, app.house.id
    scanners = repo.list_scanners(house_id)
    devices = repo.list_devices(house_id)
    alerts = repo.list_alerts(house_id)
    rooms = {r.id: r.name for r in repo.list_rooms(house_id)}
    by_id = {d.id: d for d in devices}
    status = assess(scanners, devices, alerts, datetime.now(UTC))

    header = ft.Row(
        alignment=ft.MainAxisAlignment.SPACE_BETWEEN,
        controls=[
            title(tr("Security")),
            secondary_button(tr("Reload"), lambda e: app.reload(), ft.Icons.REFRESH),
        ],
    )
    body: list[ft.Control] = [header, _status_card(status, len(devices))]
    # Without any result, setting up the scanner is the thing to do.
    if status.last_scan is None:
        return [*body, _scanners_card(app, scanners)]
    return [
        *body,
        *_alerts_section(app, alerts, by_id, rooms),
        *_devices_section(app, devices, rooms),
        *_acknowledged_section(app, by_id),
        _scanners_card(app, scanners),
    ]


# --- Demo ------------------------------------------------------------------------


def seed_security(repo, house_id) -> None:
    """Invented devices and alerts for the demo. ``repo`` is a ``SecurityMemory``."""
    now = datetime.now(UTC)
    scanned, before = now - timedelta(hours=3), now - timedelta(days=20)
    rooms = {r.name: r.id for r in repo.list_rooms(house_id)}

    def device(last, name, hostname, vendor, known, ports=(), room=None):
        return Device(
            uuid4(), house_id, f"3c:52:82:00:00:{last:02x}", f"192.168.1.{last}", hostname,
            vendor, name, rooms.get(room), known, before, scanned,
            tuple(Port(n, "tcp", s, True, before, scanned) for n, s in ports),
        )

    router = device(1, "Router", "gateway", "Example Networks", True,
                    ((53, "domain"), (80, "http"), (443, "https")))
    camera = device(23, "Hall camera", "ipcam", "Example Cameras", True,
                    ((23, "telnet"), (554, "rtsp")), "Living room")
    stranger = device(57, None, "android-7f3a", None, False)

    def alert(found, kind, severity, message):
        return Alert(uuid4(), house_id, found.id, kind, severity, message, scanned)

    repo.add_security_data(
        scanners=[Scanner(uuid4(), house_id, "Office PC", None, scanned)],
        devices=[router, camera, stranger],
        alerts=[
            alert(camera, "risky_port", "critical",
                  f"Risky open port on {camera.ip} ({camera.mac}): 23/tcp."),
            alert(stranger, "new_device", "warning",
                  f"A new device joined your network: {stranger.ip} ({stranger.mac})."),
        ],
    )
