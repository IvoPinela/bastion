"""Small pieces shared by the parts of the Security screen."""

from datetime import datetime

import flet as ft

from data.security import Device
from i18n import tr
from logic.formatting import day
from screens.common import secondary_button


def _moment(value: datetime) -> str:
    local = value.astimezone()
    return f"{day(local.date())}, {local:%H:%M}"


def _device_label(device: Device) -> str:
    return device.name or device.hostname or device.vendor or device.ip or device.mac


def _show_more(app, name: str, step: int) -> ft.Control:
    def more(e):
        setattr(app, name, getattr(app, name, step) + step)
        app.render()

    return secondary_button(tr("Show more"), more, ft.Icons.EXPAND_MORE)
