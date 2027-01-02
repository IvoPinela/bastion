"""Plain words for the backend's port rules, and how a port or alert matches them."""

import re
from dataclasses import dataclass

import flet as ft

from data.security import Alert, Port


@dataclass(frozen=True)
class Risk:
    """Plain words for one of the backend's port rules (app/security_rules/rules.py)."""

    severity: str
    ports: frozenset[tuple[int, str]]
    services: frozenset[str]
    why: str
    todo: str
    ignore_service_on: frozenset[int] = frozenset()


def _tcp(*numbers: int) -> frozenset[tuple[int, str]]:
    return frozenset((number, "tcp") for number in numbers)


RISKS = (
    Risk("critical", _tcp(23, 2323), frozenset({"telnet"}),
         "Telnet lets someone control the device, and sends passwords that others can read.",
         "Turn Telnet off in the device settings. If you need remote access, use SSH."),
    Risk("critical", _tcp(5555), frozenset({"adb"}),
         "Android debugging (ADB) is open: anyone on your network may get full control.",
         "In the developer options of the device, turn off wireless or network debugging."),
    Risk("critical", _tcp(2375), frozenset({"docker"}),
         "The Docker API is open: it can give full control of that computer.",
         "Stop exposing it on the network. Use the local socket or require TLS certificates."),
    Risk("warning", _tcp(21), frozenset({"ftp"}),
         "FTP sends passwords and files that others on the network can read.",
         "Turn FTP off, or use SFTP instead."),
    Risk("warning", frozenset({(69, "udp")}), frozenset({"tftp"}),
         "TFTP hands out files without asking for a password.",
         "Turn it off unless a device needs it to start or update."),
    Risk("warning", _tcp(139, 445), frozenset({"microsoft-ds", "netbios-ssn"}),
         "Windows file sharing is a common way for malware to spread between computers.",
         "Turn sharing off if you do not use it. Otherwise use passwords and install updates."),
    Risk("warning", _tcp(3389), frozenset({"ms-wbt-server"}),
         "Remote Desktop lets someone control the computer and is often attacked.",
         "Turn it off if unused. Otherwise use a strong password and never open it to the internet."),
    Risk("warning", _tcp(5900, 5901, 5902), frozenset({"vnc"}),
         "Screen sharing (VNC) is often unprotected or weakly protected.",
         "Turn it off if unused. Otherwise set a strong password."),
    Risk("warning", _tcp(1883), frozenset({"mqtt"}),
         "MQTT without encryption lets others on the network read smart home messages.",
         "Require a password and use the encrypted port 8883.", frozenset({8883})),
    Risk("warning", frozenset({(161, "udp")}), frozenset({"snmp"}),
         "SNMP can reveal details of the device and often keeps a default password.",
         "Turn it off, or use SNMP version 3."),
)

SEVERITIES = {  # rank, word, icon
    "critical": (0, "Critical", ft.Icons.DANGEROUS_OUTLINED),
    "warning": (1, "Warning", ft.Icons.WARNING_AMBER),
    "info": (2, "Information", ft.Icons.INFO_OUTLINE),
}


def find_risk(number: int, protocol: str, service: str | None) -> Risk | None:
    """The same matching as the backend: port number first, then service name."""
    for risk in RISKS:
        if (number, protocol) in risk.ports:
            return risk
    service = (service or "").lower()
    for risk in RISKS:
        if (service in risk.services and number not in risk.ignore_service_on
                and any(protocol == expected for _, expected in risk.ports)):
            return risk
    return None


def _port_risk(port: Port) -> Risk | None:
    return find_risk(port.port, port.protocol, port.service)


def alert_ports(alert: Alert) -> list[tuple[int, str]]:
    """The ports named in the backend's message, which holds only fixed text and numbers."""
    return [(int(n), p) for n, p in re.findall(r"\b(\d{1,5})/(tcp|udp)\b", alert.message)]
