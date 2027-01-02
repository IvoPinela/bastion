"""Open and recently closed alerts, explained in the user's language."""

import flet as ft

from data.security import Alert, Device
from i18n import tr
from screens.common import S, TOUCH, card, grid, heading, muted, secondary_button, status_line
from screens.security_common import _device_label, _moment, _show_more
from screens.security_devices import edit_device
from screens.security_rules import SEVERITIES, alert_ports, find_risk


FIRST_ALERTS = 10
RECENT_ACKNOWLEDGED = 5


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
