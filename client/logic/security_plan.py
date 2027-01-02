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


# What kind of door an open port is, for the breakdown on screen.
EXPOSURE = (
    ("remote", frozenset({22, 23, 2323, 3389, 5555, 5900, 5901, 5902, 5985})),
    ("files", frozenset({21, 69, 139, 445, 548, 2049})),
    ("web", frozenset({80, 443, 8000, 8080, 8443})),
    ("data", frozenset({1433, 2375, 3306, 5432, 6379, 27017})),
    ("smart", frozenset({161, 554, 1883, 8883, 9100})),
)


def exposure(devices) -> list[tuple[str, int, int]]:
    """(group, open ports, devices) for the groups that have any, most ports first."""
    ports: dict[str, int] = {}
    owners: dict[str, set] = {}
    for device in devices:
        for port in device.ports:
            if port.open:
                group = next((g for g, n in EXPOSURE if port.port in n), "other")
                ports[group] = ports.get(group, 0) + 1
                owners.setdefault(group, set()).add(device.mac)
    return sorted(((g, n, len(owners[g])) for g, n in ports.items()),
                  key=lambda t: (-t[1], t[0]))


def device_score(device, find_risk) -> int:
    """100 is nothing known against it. A guide to what to look at first."""
    found = {}
    for port in device.ports:
        if port.open and (risk := find_risk(port.port, port.protocol, port.service)):
            found[risk.why] = risk.severity
    score = 100 - sum(60 if s == "critical" else 25 for s in found.values())
    return max(score - (0 if device.known else 25), 0)


def score_level(score: int) -> str:
    return "good" if score >= 80 else "attention" if score >= 50 else "danger"
