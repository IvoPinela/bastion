"""Compare a scan with what is already stored and describe what changed.

``state`` is the only memory, so an alert is raised on a change and never for
something already stored:

* First scan (no stored devices): a baseline. Only risky ports are reported.
* New device: one ``new_device`` alert.
* Newly open ports: at most one ``new_port`` alert per device for harmless
  ports and one ``risky_port`` alert for risky ones. A port is in only one.
* A port that closed and opened again is reported only if it is risky.
* At most ``MAX_ALERTS`` per scan, most severe first.

Everything in ``scan`` is untrusted. Only validated MAC addresses, IPv4
addresses and port numbers are ever put into a message; hostname, vendor and
service name are not.
"""

import re
from ipaddress import AddressValueError, IPv4Address

from app.security_rules.rules import SEVERITY_ORDER, Rule, find_rule

MAX_ALERTS = 50
MAX_LISTED_PORTS = 10
MAX_EXPLANATIONS = 3
PROTOCOLS = ("tcp", "udp")

_MAC = re.compile(r"[0-9a-f]{2}(?:([:-])[0-9a-f]{2})(?:\1[0-9a-f]{2}){4}", re.IGNORECASE)

Port = tuple[int, str]


def analyse(state: dict, scan: dict) -> list[dict]:
    """Return ``{"mac", "kind", "severity", "message"}`` alerts for a scan."""
    stored = {
        key: _stored_ports(device)
        for device in _dicts(state, "devices")
        if (key := _mac_key(device.get("mac")))
    }
    first_scan = not stored

    alerts: list[dict] = []
    for key, device in _scanned_devices(scan).items():
        mac, ip = device["mac"], device["ip"]
        previous = stored.get(key)
        if previous is None and not first_scan:
            alerts.append(_new_device(mac, ip, key))

        previous = previous or {}
        risky: dict[Port, Rule] = {}
        harmless: list[Port] = []
        for port, service in device["ports"].items():
            if previous.get(port):
                continue  # already open
            if rule := find_rule(*port, service):
                risky[port] = rule
            elif port not in previous and not first_scan:
                harmless.append(port)

        if risky:
            alerts.append(_risky_ports(mac, ip, risky))
        # A new device is already reported; its harmless ports add only noise.
        if harmless and key in stored:
            alerts.append(_new_ports(mac, ip, harmless))

    return _limit(alerts)


def _dicts(container: object, field: str) -> list[dict]:
    items = container.get(field) if isinstance(container, dict) else None
    return [item for item in items if isinstance(item, dict)] if isinstance(items, list) else []


def _mac_key(mac: object) -> str | None:
    if isinstance(mac, str) and len(mac) == 17 and _MAC.fullmatch(mac):
        return mac.lower().replace("-", ":")
    return None


def _port_key(item: dict) -> Port | None:
    number, protocol = item.get("port"), item.get("protocol")
    if type(number) is not int or not 0 < number <= 65535 or protocol not in PROTOCOLS:
        return None
    return number, protocol


def _stored_ports(device: dict) -> dict[Port, bool]:
    return {key: bool(item.get("open"))
            for item in _dicts(device, "ports") if (key := _port_key(item))}


def _scanned_devices(scan: dict) -> dict[str, dict]:
    """Validated devices by normalised MAC, merging repeated entries."""
    devices: dict[str, dict] = {}
    for item in _dicts(scan, "devices"):
        key = _mac_key(item.get("mac"))
        if key is None:
            continue
        device = devices.setdefault(key, {"mac": item["mac"], "ip": None, "ports": {}})
        device["ip"] = device["ip"] or _ipv4(item.get("ip"))
        for port in _dicts(item, "ports"):
            if port_key := _port_key(port):
                service = port.get("service")
                service = service.lower() if isinstance(service, str) else ""
                if find_rule(*port_key, service) or port_key not in device["ports"]:
                    device["ports"][port_key] = service
    return devices


# The database cuts alert messages at this length.
MAX_MESSAGE = 500


def _ipv4(value: object) -> str | None:
    if not isinstance(value, str):
        return None
    try:
        return str(IPv4Address(value))
    except AddressValueError:
        return None


def _name(mac: str, ip: str | None) -> str:
    return f"{ip} ({mac})" if ip else mac


def _listing(ports: list[Port]) -> str:
    text = ", ".join(f"{number}/{protocol}" for number, protocol in ports[:MAX_LISTED_PORTS])
    extra = len(ports) - MAX_LISTED_PORTS
    return f"{text} and {extra} more" if extra > 0 else text


def _alert(mac: str, kind: str, severity: str, message: str) -> dict:
    return {"mac": mac, "kind": kind, "severity": severity, "message": message}


def _new_device(mac: str, ip: str | None, key: str) -> dict:
    message = (f"A new device joined your network: {_name(mac, ip)}. "
               "If you recognise it, mark it as known. If not, "
               "remove it from your router and change the Wi-Fi password.")
    if int(key[:2], 16) & 0b10:  # locally administered address
        message += (" Its address looks private (randomised), which phones and "
                    "laptops do, so it may be a device you already have.")
    return _alert(mac, "new_device", "warning", message)


def _risky_ports(mac: str, ip: str | None, risky: dict[Port, Rule]) -> dict:
    ports = sorted(risky, key=lambda port: (SEVERITY_ORDER[risky[port].severity], port))
    rules = list(dict.fromkeys(risky[port] for port in ports))
    plural = "s" if len(ports) > 1 else ""
    parts = [f"Risky open port{plural} on {_name(mac, ip)}: {_listing(ports)}."]
    more = "Review the other ports of this device too; there are more risks."
    for index, rule in enumerate(rules):
        sentence = f"{rule.explanation} {rule.advice}"
        # Keep room for the closing sentence while further risks remain.
        reserve = len(more) + 1 if index + 1 < len(rules) else 0
        fits = len(" ".join([*parts, sentence])) + reserve <= MAX_MESSAGE
        if index >= MAX_EXPLANATIONS or not fits:
            parts.append(more)
            break
        parts.append(sentence)
    return _alert(mac, "risky_port", rules[0].severity, " ".join(parts))


def _new_ports(mac: str, ip: str | None, ports: list[Port]) -> dict:
    plural = "s" if len(ports) > 1 else ""
    return _alert(mac, "new_port", "info", (
        f"Newly open port{plural} on {_name(mac, ip)}: {_listing(sorted(ports))}. "
        "This is expected after installing an app or turning on a feature. "
        "If you did neither, check the device's settings."))


def _limit(alerts: list[dict]) -> list[dict]:
    alerts.sort(key=lambda a: (SEVERITY_ORDER[a["severity"]], a["mac"].lower(), a["kind"]))
    omitted = len(alerts) - MAX_ALERTS
    if omitted <= 0:
        return alerts
    alerts = alerts[:MAX_ALERTS]
    note = f" This scan produced {omitted} more alerts that are not shown; check the device list."
    alerts[-1]["message"] = alerts[-1]["message"][:MAX_MESSAGE - len(note)] + note
    return alerts
