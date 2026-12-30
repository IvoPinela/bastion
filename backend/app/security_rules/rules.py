"""Which open ports are risky, why, and what to do about them.

All text here is fixed. Nothing reported by the network is ever part of it.
"""

from dataclasses import dataclass

SEVERITY_ORDER = {"critical": 0, "warning": 1, "info": 2}


@dataclass(frozen=True)
class Rule:
    severity: str
    explanation: str
    advice: str
    ports: frozenset[tuple[int, str]]
    services: frozenset[str] = frozenset()
    """Nmap service names that reveal the same thing on any other port."""
    ignore_service_on: frozenset[int] = frozenset()


def _tcp(*numbers: int) -> frozenset[tuple[int, str]]:
    return frozenset((number, "tcp") for number in numbers)


RULES = (
    Rule("critical",
         "Telnet gives remote control and sends passwords unencrypted.",
         "Turn Telnet off and use SSH if you need remote access.",
         _tcp(23, 2323), frozenset({"telnet"})),
    Rule("critical",
         "ADB (Android debugging) can give full control of the device over the network.",
         "Turn off network or wireless debugging in the developer options.",
         _tcp(5555), frozenset({"adb"})),
    Rule("critical",
         "The Docker API can give full control of the computer running it.",
         "Do not expose it on the network; use the local socket or require TLS certificates.",
         _tcp(2375), frozenset({"docker"})),
    Rule("warning",
         "FTP sends passwords and files unencrypted.",
         "Turn it off or use SFTP instead.",
         _tcp(21), frozenset({"ftp"})),
    Rule("warning",
         "TFTP hands out files without any password.",
         "Turn it off unless a device needs it to start up or update.",
         frozenset({(69, "udp")}), frozenset({"tftp"})),
    Rule("warning",
         "SMB file sharing is a common way for malware to spread between computers.",
         "Turn off sharing if unused; otherwise require passwords and keep the device updated.",
         _tcp(139, 445), frozenset({"microsoft-ds", "netbios-ssn"})),
    Rule("warning",
         "Remote Desktop lets someone control the computer and is often attacked.",
         "Turn it off if unused; otherwise use a strong password and never forward it to the internet.",
         _tcp(3389), frozenset({"ms-wbt-server"})),
    Rule("warning",
         "VNC screen sharing is often unencrypted or weakly protected.",
         "Turn it off if unused; otherwise set a strong password.",
         _tcp(5900, 5901, 5902), frozenset({"vnc"})),
    Rule("warning",
         "MQTT without encryption lets others on the network read smart home messages.",
         "Require a password and use TLS (port 8883).",
         _tcp(1883), frozenset({"mqtt"}), frozenset({8883})),
    Rule("warning",
         "SNMP can reveal device details and is often left with a default password.",
         "Turn it off, or use SNMPv3.",
         frozenset({(161, "udp")}), frozenset({"snmp"})),
)


def find_rule(number: int, protocol: str, service: str) -> Rule | None:
    """Match by port number first, then by service name on the same protocol."""
    for rule in RULES:
        if (number, protocol) in rule.ports:
            return rule
    for rule in RULES:
        if (service in rule.services
                and number not in rule.ignore_service_on
                and any(protocol == expected for _, expected in rule.ports)):
            return rule
    return None
