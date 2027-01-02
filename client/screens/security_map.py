"""The network diagram and what a tap on a device shows."""

import flet as ft

from data.security import Device
from i18n import tr
from screens import network_diagram
from screens import security_charts as charts
from screens.common import M, S, card, heading, muted, pair, secondary_button, status_line
from screens.security_common import _device_label
from screens.security_devices import _port_rows, edit_device
from screens.security_rules import SEVERITIES, _port_risk


# --- Network map -----------------------------------------------------------------


def device_level(device: Device) -> str:
    """The worst open risky port, else whether the owner knows the device."""
    risks = [r.severity for p in device.ports if p.open and (r := _port_risk(p))]
    if risks:
        return min(risks, key=lambda s: SEVERITIES[s][0])
    return "ok" if device.known else "new"


def find_router(devices: list[Device]) -> Device | None:
    """A guess: the API does not say which device is the router.

    Home routers usually take the address ending in .1, some .254.
    """
    for ending in (".1", ".254"):
        for device in devices:
            if (device.ip or "").endswith(ending):
                return device
    return None


def _map_detail(app, device: Device | None, rooms: dict) -> ft.Control:
    if device is None:
        return ft.Container(key="none")
    rows: list[ft.Control] = [
        heading(_device_label(device)),
        status_line(
            charts.LEVELS[device_level(device)][2], tr(charts.LEVELS[device_level(device)][3])
        ),
        pair(tr("IP address"), device.ip or "-"),
        pair(tr("MAC address"), device.mac),
        pair(tr("Room"), rooms.get(device.room_id) or "-"),
        *_port_rows(device),
        ft.Row(wrap=True, controls=[secondary_button(
            tr("Edit device"), lambda e: edit_device(app, device), ft.Icons.EDIT_OUTLINED
        )]),
    ]
    return ft.Container(
        key=str(device.id), padding=M, border_radius=8,
        bgcolor=ft.Colors.SURFACE_CONTAINER,
        content=ft.Column(tight=True, spacing=S, controls=rows,
                          horizontal_alignment=ft.CrossAxisAlignment.STRETCH),
    )


def _map_section(app, devices: list[Device], rooms: dict) -> list[ft.Control]:
    if not devices:
        return []
    return [card(
        heading(tr("Network diagram")),
        muted(tr(
            "A drawing, not the real wiring: the scan cannot see how devices connect. The "
            "device with an address ending in .1 or .254 is taken to be the router."
        )),
        *network_diagram.diagram(
            app, devices, find_router(devices), _device_label, device_level,
            lambda device: _map_detail(app, device, rooms),
        ),
    )]
