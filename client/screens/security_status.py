"""The status in words, the named checks behind the gauge and the card that shows both."""

from dataclasses import dataclass
from datetime import datetime, timedelta

import flet as ft

from data.security import Alert, Device, Scanner
from i18n import tr
from screens import security_charts as charts
from screens.common import S, card, muted, pair, status_line
from screens.security_common import _moment
from screens.security_rules import SEVERITIES, _port_risk


STALE_AFTER = timedelta(days=7)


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


def _status_card(status: Status, total: int, picture: list[ft.Control]) -> ft.Control:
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
            pair(tr("Risky ports still open"), str(status.risky_open)),
            pair(tr("Devices found"), str(total)),
            pair(tr("Not yet marked as known"), str(status.unknown)),
        ]
    rows += picture
    rows.append(muted(tr(
        "Limits: only the 1000 most common TCP ports are checked. Passwords, software updates "
        "and access from the internet are not checked, so this is not a guarantee of security."
    )))
    return card(*rows)


# --- Posture checks and pictures -------------------------------------------------


def posture_checks(status: Status, devices: list[Device]) -> list[tuple[str, bool | None]]:
    """The gauge: (check, passed). ``None`` means the data cannot tell, which does not pass.

    Every check counts the same, so the gauge reads passed / total.
    """
    seen = bool(devices)

    def open_risk(severity: str) -> bool:
        return any(
            (risk := _port_risk(p)) and risk.severity == severity
            for d in devices for p in d.ports if p.open
        )

    return [
        ("A scan arrived in the last 7 days", status.last_scan is not None and not status.stale),
        ("No port with a critical risk is open", not open_risk("critical") if seen else None),
        ("No other risky port is open", not open_risk("warning") if seen else None),
        ("Every device is marked as known", status.unknown == 0 if seen else None),
        ("No alert is waiting for you", not any(status.counts.values()) if seen else None),
    ]


def _gauge_part(app, status: Status, devices: list[Device], animate: bool) -> list[ft.Control]:
    checks = posture_checks(status, devices)
    passed = sum(bool(ok) for _, ok in checks)
    color = ft.Colors.ERROR if status.level == "critical" else ft.Colors.PRIMARY
    rows: list[ft.Control] = [
        ft.Row(
            alignment=ft.MainAxisAlignment.CENTER,
            controls=[charts.gauge(app.page, passed, len(checks), color, animate)],
        ),
    ]
    for text, ok in checks:
        if ok is None:
            rows.append(status_line(ft.Icons.HELP_OUTLINE, tr("Cannot tell: {0}", tr(text))))
        elif ok:
            rows.append(status_line(ft.Icons.CHECK_CIRCLE_OUTLINE, tr("Passed: {0}", tr(text))))
        else:
            rows.append(status_line(ft.Icons.CANCEL_OUTLINED, tr("Not passed: {0}", tr(text))))
    rows.append(muted(tr(
        "How the gauge is counted: checks passed out of {0}, all with the same weight. "
        "It is not a security rating: one critical port matters more than all the rest.",
        len(checks),
    )))
    return rows
