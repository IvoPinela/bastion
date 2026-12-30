"""Smart home mode: Home Assistant devices by area.

Lights, switches, fans and on/off helpers can be switched. Sensors are read-only.
"""

import flet as ft

from data.repository import RepositoryError, SignedOutError
from data.smart import SmartDevice
from i18n import tr
from screens.common import (
    S, card, empty_state, grid, heading, muted, secondary_button, title,
)

SENSORS_SHOWN = 6  # more than this are folded away

ICONS = {
    "light": ft.Icons.LIGHTBULB_OUTLINE,
    "switch": ft.Icons.POWER_SETTINGS_NEW,
    "fan": ft.Icons.AIR,
    "input_boolean": ft.Icons.TOGGLE_ON_OUTLINED,
    "sensor": ft.Icons.SENSORS,
    "binary_sensor": ft.Icons.SENSORS,
}
OPENINGS = ("door", "window", "opening", "garage_door")
PRESENCE = ("motion", "occupancy", "presence")


def state_text(device: SmartDevice) -> str:
    if not device.available:
        return tr("Unavailable")
    if device.kind == "sensor":
        return f"{device.state} {device.unit or ''}".strip()
    if device.kind == "binary_sensor":
        if device.device_class in OPENINGS:
            return tr("Open (sensor)") if device.on else tr("Closed (sensor)")
        if device.device_class in PRESENCE:
            return tr("Detected") if device.on else tr("Clear")
    return tr("On") if device.on else tr("Off")


def _switch(app, device: SmartDevice) -> ft.Switch:
    house_id = app.house.id

    def changed(e):
        wanted = e.control.value

        def run():
            try:
                app.repo.set_smart_device(house_id, device.entity_id, wanted)
            except SignedOutError:
                raise
            except RepositoryError as error:
                app.render()  # the switch goes back to what is true
                app.notify(str(error))
                return
            app.render()

        app.attempt(run)

    return ft.Switch(
        value=device.on, disabled=not device.available, on_change=changed,
        tooltip=device.name,
    )


def _row(app, device: SmartDevice) -> ft.Row:
    lit = device.controllable and device.available and device.on
    controls: list[ft.Control] = [
        ft.Icon(ICONS.get(device.kind, ft.Icons.DEVICES_OTHER), size=20,
                color=ft.Colors.PRIMARY if lit else ft.Colors.ON_SURFACE_VARIANT),
        ft.Column(
            spacing=0, tight=True, expand=True,
            controls=[ft.Text(device.name), muted(state_text(device))],
        ),
    ]
    if device.controllable:
        controls.append(_switch(app, device))
    return ft.Row(spacing=S, controls=controls)


def _area_card(app, area: str, devices: list[SmartDevice]) -> ft.Control:
    switches = [_row(app, d) for d in devices if d.controllable]
    sensors = [_row(app, d) for d in devices if not d.controllable]
    if len(sensors) > SENSORS_SHOWN:
        sensors = [ft.ExpansionTile(
            title=ft.Text(tr("Sensors ({0})", len(sensors))), controls=sensors,
        )]
    return card(heading(area), *switches, *sensors)


def _retry(app) -> ft.Control:
    return secondary_button(tr("Try again"), lambda e: app.reload(), ft.Icons.REFRESH)


def _setup(house_id) -> ft.Control:
    lines = (
        "HA_URL=http://homeassistant.local:8123\n"
        "HA_TOKEN=\n"
        f"HA_HOUSE_ID={house_id}"
    )
    return card(
        heading(tr("Connect Home Assistant")),
        muted(tr("Smart home is not connected for this house. One house can be connected.")),
        ft.Text(tr("1. In Home Assistant, open your profile, then Security, and create a "
                   "long-lived access token.")),
        ft.Text(tr("2. On the computer that runs the Bastion API, add these lines to its .env "
                   "file, with your address and token.")),
        ft.Text(lines, selectable=True, font_family="monospace"),
        ft.Text(tr("3. Restart the Bastion API, then come back here.")),
        muted(tr("The token gives control of your home. Keep it in that file only, never type "
                 "it into this app. Use HTTPS if the connection leaves your home network.")),
    )


def smart_view(app) -> list[ft.Control]:
    house_id = app.house.id
    head: list[ft.Control] = [title(tr("Smart home"))]
    try:
        home = app.repo.smart_home(house_id)
    except SignedOutError:
        raise
    except RepositoryError as error:
        return head + [empty_state(ft.Icons.LOCK_OUTLINE, str(error), _retry(app))]

    if home.status == "not_configured":
        return head + [_setup(house_id), _retry(app)]
    if home.status == "token_refused":
        return head + [empty_state(ft.Icons.KEY_OFF, tr(
            "Home Assistant refused the token. Create a new one, put it in the .env file of "
            "the Bastion API and restart it."), _retry(app))]
    if home.status != "ok":
        return head + [empty_state(ft.Icons.CLOUD_OFF_OUTLINED, tr(
            "Home Assistant is not answering. Check that it is on and that HA_URL is right."),
            _retry(app))]
    if not home.devices:
        return head + [empty_state(ft.Icons.DEVICES_OTHER, tr(
            "Home Assistant has no lights, switches, fans, helpers or sensors yet."), _retry(app))]

    areas: dict[str | None, list[SmartDevice]] = {}
    for device in home.devices:
        areas.setdefault(device.area, []).append(device)
    ordered = sorted(areas.items(), key=lambda item: (item[0] is None, item[0] or ""))
    cards = [
        _area_card(app, area or (tr("No area") if home.areas_known else tr("All devices")), found)
        for area, found in ordered
    ]
    if not home.areas_known:
        head.append(muted(tr(
            "Areas could not be read. Home Assistant only gives them to an administrator's "
            "token.")))
    refresh = secondary_button(tr("Refresh"), lambda e: app.reload(), ft.Icons.REFRESH)
    return head + [grid(cards)] + ([] if app.repo.is_demo else [refresh])
