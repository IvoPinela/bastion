"""Run Nmap and turn its XML into the scan upload.

Everything in the XML that comes from the network (names, vendors, services) is untrusted.
"""

import os
import re
import shutil
import subprocess
import unicodedata
from dataclasses import dataclass
from datetime import datetime, timezone
from ipaddress import IPv4Address, IPv4Network
from pathlib import Path
from xml.etree.ElementTree import Element, TreeBuilder
from xml.parsers import expat

from .guard import validate_ranges

MAX_XML_BYTES = 10 * 1024 * 1024
TIMEOUT_SECONDS = 30 * 60
MAC_PATTERN = re.compile(r"(?:[0-9A-F]{2}:){5}[0-9A-F]{2}")


class ScanError(RuntimeError):
    pass


@dataclass
class ScanResult:
    payload: dict
    without_mac: int
    timed_out: int


def find(configured: str | None) -> str:
    """Locate the Nmap executable without ever searching the current directory."""
    if configured:
        path = Path(configured)
        if not (path.is_absolute() and path.is_file()):
            raise ScanError("BASTION_NMAP_PATH must be the absolute path of an existing file")
        return str(path)
    folders = [Path(p) for p in os.environ.get("PATH", "").split(os.pathsep) if p]
    folders += [Path(os.environ[v]) / "Nmap" for v in ("ProgramFiles(x86)", "ProgramFiles") if v in os.environ]
    name = "nmap.exe" if os.name == "nt" else "nmap"
    for folder in folders:
        if folder.is_absolute() and folder != Path.cwd():
            candidate = folder / name
            if candidate.is_file() and shutil.which(str(candidate)):
                return str(candidate)
    raise ScanError("Nmap was not found. Install it or set BASTION_NMAP_PATH")


def run(executable: str, ranges: list[IPv4Network]) -> bytes:
    """Discover hosts and check TCP ports. No scripts, version probes or OS detection."""
    targets = [str(n) for n in validate_ranges(str(r) for r in ranges)]
    command = [executable, "-sT", "--top-ports", "1000", "-T3", "--max-retries", "2",
               "--host-timeout", "5m", "-oX", "-", *targets]
    env = {k: v for k, v in os.environ.items() if not k.upper().startswith("BASTION_")}
    try:
        done = subprocess.run(command, capture_output=True, timeout=TIMEOUT_SECONDS, env=env,
                              stdin=subprocess.DEVNULL, check=False)
    except subprocess.TimeoutExpired:
        raise ScanError("Nmap took too long and was stopped") from None
    except OSError as error:
        raise ScanError(f"Could not start Nmap: {error.strerror or error}") from None
    if done.returncode != 0:
        raise ScanError(f"Nmap failed with exit code {done.returncode}")
    return done.stdout


def _read_xml(data: bytes) -> Element:
    if len(data) > MAX_XML_BYTES:
        raise ScanError("Nmap output is too large")

    def forbid(*_):
        raise ScanError("Nmap output contains DTD declarations")

    def doctype(_name, _system, _public, has_internal_subset):
        if has_internal_subset:
            forbid()

    builder = TreeBuilder()
    parser = expat.ParserCreate()
    parser.StartDoctypeDeclHandler = doctype
    parser.EntityDeclHandler = forbid
    parser.StartElementHandler = builder.start
    parser.EndElementHandler = builder.end
    try:
        parser.Parse(data, True)
        return builder.close()
    except expat.ExpatError:
        raise ScanError("Nmap output is not valid XML") from None


def _clean(value: str | None, limit: int) -> str | None:
    """Drop control and formatting characters (terminal escapes, bidi overrides) and truncate."""
    text = "".join(c for c in value or "" if not unicodedata.category(c).startswith("C"))
    return text.strip()[:limit] or None


def _open_ports(host: Element) -> dict[tuple[str, int], str | None]:
    ports = {}
    for port in host.iterfind("ports/port"):
        state, service = port.find("state"), port.find("service")
        number = port.get("portid", "")
        if state is None or state.get("state") != "open" or port.get("protocol") != "tcp":
            continue
        if not (number.isascii() and number.isdigit() and len(number) <= 5 and 0 < int(number) <= 65535):
            continue
        ports[("tcp", int(number))] = None if service is None else _clean(service.get("name"), 64)
    return ports


def parse(data: bytes, ranges: list[IPv4Network]) -> ScanResult:
    root = _read_xml(data)
    finished = root.find("runstats/finished")
    if root.tag != "nmaprun" or finished is None or finished.get("exit", "success") != "success":
        raise ScanError("Nmap did not report a complete scan")
    try:
        scanned_at = datetime.fromtimestamp(int(finished.get("time", "")), timezone.utc)
    except (ValueError, OverflowError, OSError):
        raise ScanError("Nmap output has no valid finish time") from None

    devices: dict[str, dict] = {}
    without_mac = timed_out = 0
    for host in root.iterfind("host"):
        status = host.find("status")
        if status is None or status.get("state") != "up":
            continue
        addresses = {a.get("addrtype"): a for a in host.iterfind("address")}
        try:
            ip = IPv4Address(addresses["ipv4"].get("addr", ""))
        except (KeyError, ValueError):
            continue
        if not any(ip in network for network in ranges):
            continue
        # A timed out host has no port list; uploading it would mark all its ports closed.
        if host.get("timedout") == "true":
            timed_out += 1
            continue
        mac_address = addresses.get("mac")
        mac = "" if mac_address is None else mac_address.get("addr", "").upper()
        if not MAC_PATTERN.fullmatch(mac):
            without_mac += 1
            continue
        name = host.find("hostnames/hostname")
        device = devices.setdefault(mac, {
            "mac": mac,
            "ip": str(ip),
            "hostname": None if name is None else _clean(name.get("name"), 253),
            "vendor": _clean(mac_address.get("vendor"), 128),
            "ports": {},
        })
        device["ports"].update(_open_ports(host))

    for device in devices.values():
        device["ports"] = [
            {"port": number, "protocol": protocol, "service": service}
            for (protocol, number), service in sorted(device["ports"].items())
        ]
    payload = {"scanned_at": scanned_at.isoformat(), "devices": list(devices.values())}
    return ScanResult(payload, without_mac, timed_out)
