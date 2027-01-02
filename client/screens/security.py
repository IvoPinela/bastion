"""Home network security: status, alerts, devices and scanners (specification 003).

The status is words, not a score: a scan of common TCP ports cannot say that a
network is safe, only what it saw and when. The gauge only counts named checks
on that data (passed out of total), and the hardening list is what the owner says
was done, which the scanner cannot verify.

This module puts the screen together; each part is in a ``security_*`` module.
"""

from datetime import UTC, datetime

import flet as ft

from i18n import tr
from screens import security_extras as extras
from screens.common import secondary_button, title
from screens.security_alerts import _acknowledged_section, _alerts_section, explain
from screens.security_checklist import HARDENING, _checklist_section
from screens.security_demo import seed_security
from screens.security_devices import _devices_section
from screens.security_help import security_help
from screens.security_map import _map_section, find_router
from screens.security_rules import RISKS, SEVERITIES, alert_ports, find_risk
from screens.security_scanners import _scanners_card, _show_token
from screens.security_services import _charts_section, exposed_services
from screens.security_status import _gauge_part, _status_card, assess, posture_checks

__all__ = [
    "HARDENING", "RISKS", "SEVERITIES", "_show_token", "alert_ports", "assess", "explain", "exposed_services",
    "find_risk", "find_router", "posture_checks", "security_view", "seed_security",
]


# --- The screen ------------------------------------------------------------------


def security_view(app) -> list[ft.Control]:
    return [*_security_view(app), extras.guide_card(), *security_help()]


def _security_view(app) -> list[ft.Control]:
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
    # Without any result, setting up the scanner is the thing to do.
    if status.last_scan is None:
        return [
            header, _status_card(status, len(devices), []),
            _scanners_card(app, scanners), *_checklist_section(app),
        ]
    # The pictures grow once per session, not again after every action.
    animate = not getattr(app, "security_animated", False)
    app.security_animated = True
    return [
        header,
        _status_card(status, len(devices), _gauge_part(app, status, devices, animate)),
        *_map_section(app, devices, rooms),
        *extras.overview(app, devices, status, find_risk),
        *_charts_section(app, status, devices, animate),
        *_alerts_section(app, alerts, by_id, rooms),
        *_devices_section(app, devices, rooms),
        *_checklist_section(app),
        *_acknowledged_section(app, by_id),
        _scanners_card(app, scanners),
    ]
