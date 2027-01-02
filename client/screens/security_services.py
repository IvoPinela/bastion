"""Charts of known devices, open alerts and open services."""

import flet as ft

from data.security import Device
from i18n import tr
from screens import security_charts as charts
from screens.common import card, grid, heading, muted
from screens.security_rules import SEVERITIES, Risk, _port_risk
from screens.security_status import Status


MAX_SERVICE_BARS = 8


def exposed_services(devices: list[Device]) -> list[tuple[str, int, Risk | None]]:
    """(port and service, devices with it open, risk): risky first, then most common."""
    found: dict[tuple[int, str], list] = {}
    for device in devices:
        for port in device.ports:
            if not port.open:
                continue
            entry = found.setdefault((port.port, port.protocol), [port.service, set(), None])
            entry[0] = entry[0] or port.service
            entry[1].add(device.id)
            entry[2] = entry[2] or _port_risk(port)
    ordered = sorted(found.items(), key=lambda item: (
        SEVERITIES[item[1][2].severity][0] if item[1][2] else len(SEVERITIES),
        -len(item[1][1]), item[0],
    ))
    return [
        (f"{number}/{protocol}" + (f" ({service})" if service else ""), len(ids), risk)
        for (number, protocol), (service, ids, risk) in ordered
    ]


_SEVERITY_COLORS = {
    "critical": ft.Colors.ERROR, "warning": ft.Colors.TERTIARY, "info": ft.Colors.PRIMARY,
}


def _charts_section(
    app, status: Status, devices: list[Device], animate: bool
) -> list[ft.Control]:
    cards: list[ft.Control] = []
    if devices:
        cards.append(card(
            heading(tr("Known and unknown devices")),
            charts.donut(app.page, len(devices) - status.unknown, status.unknown, animate),
        ))
    cards.append(card(
        heading(tr("Open alerts by severity")),
        charts.bars([
            charts.Bar(icon, tr(word), status.counts[level], _SEVERITY_COLORS[level])
            for level, (_, word, icon) in SEVERITIES.items()
        ]),
    ))
    services = exposed_services(devices)
    if services:
        items = []
        for name, count, risk in services[:MAX_SERVICE_BARS]:
            if risk:
                _, word, icon = SEVERITIES[risk.severity]
                items.append(charts.Bar(
                    icon, f"{name} · {tr(word)}", count, _SEVERITY_COLORS[risk.severity]
                ))
            else:
                items.append(charts.Bar(ft.Icons.LAN_OUTLINED, name, count, ft.Colors.PRIMARY))
        rows = [
            heading(tr("Open services")),
            muted(tr("Number of devices with each port open on your network.")),
            charts.bars(items),
        ]
        if len(services) > MAX_SERVICE_BARS:
            rows.append(muted(tr('and {0} more', len(services) - MAX_SERVICE_BARS)))
        cards.append(card(*rows))
    return [grid(cards)]
