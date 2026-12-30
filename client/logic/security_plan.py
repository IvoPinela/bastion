"""What to do first on the home network, and what changed lately. Pure functions.

Everything comes from what the scanner already sent; nothing is looked up or probed.
Host and vendor names are untrusted network text and are only copied as text.
"""

from dataclasses import dataclass
from datetime import datetime, timedelta

WEEK = timedelta(days=7)
_RANK = {"critical": 0, "warning": 1, "info": 2}


@dataclass(frozen=True)
class Action:
    """``why`` and ``todo`` are English catalog keys; ``subject`` is shown as it is."""

    severity: str
    subject: str
    why: str
    todo: str


def device_label(device) -> str:
    return device.name or device.hostname or device.vendor or device.ip or device.mac


def actions(devices, stale: bool, scanned: bool, find_risk) -> list[Action]:
    """Most urgent first. ``find_risk`` is the screen's port rule lookup."""
    found: list[Action] = []
    for device in devices:
        seen: set[str] = set()
        for port in device.ports:
            if not port.open:
                continue
            risk = find_risk(port.port, port.protocol, port.service)
            if risk and risk.why not in seen:  # 139 and 445 are one thing to do
                seen.add(risk.why)
                found.append(Action(risk.severity, device_label(device), risk.why, risk.todo))
        if not device.known:
            found.append(Action(
                "warning", device_label(device),
                "You have not said you recognise this device.",
                "If it is yours, mark it as known. If not, remove it in your router and "
                "change the Wi-Fi password.",
            ))
    if scanned and stale:
        found.append(Action(
            "warning", "",
            "The last scan is more than 7 days old.",
            "Turn on the computer with the scanner and run it again.",
        ))
    return sorted(found, key=lambda a: _RANK.get(a.severity, 2))  # stable


def recent_changes(devices, now: datetime) -> tuple[int, int]:
    """(new devices, ports newly open) first seen in the last week.

    Ports of a new device are not counted: the device already is.
    """
    since = now - WEEK
    new = [d for d in devices if d.first_seen_at >= since]
    ports = sum(
        p.open and p.first_seen_at >= since
        for d in devices if d.first_seen_at < since for p in d.ports
    )
    return len(new), ports
