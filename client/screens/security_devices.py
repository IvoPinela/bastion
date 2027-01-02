"""The devices found on the network, and editing one."""

import flet as ft

from data.security import MAX_LABEL, Device, Port
from i18n import tr
from screens.common import (
    M, S, TOUCH, card, grid, heading, muted, pair, secondary_button, status_line,
)
from screens.security_common import _device_label, _moment, _show_more
from screens.security_rules import SEVERITIES, _port_risk


FIRST_DEVICES = 20
MAX_HARMLESS_PORTS = 12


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
        rows.append(muted(tr("What to do: {0}", tr(risk.todo))))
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
