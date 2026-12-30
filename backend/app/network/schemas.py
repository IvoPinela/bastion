"""Request and response models for network monitoring.

Everything in a scan upload comes from the network and is untrusted: structure
and addresses are validated strictly, free text is cleaned and truncated so
that a hostile device name cannot get a whole scan rejected.
"""

import unicodedata
from datetime import UTC, datetime, timedelta
from enum import StrEnum
from ipaddress import IPv4Address, IPv4Network
from typing import Annotated, Literal, Self
from uuid import UUID

from pydantic import (
    AfterValidator,
    AwareDatetime,
    BeforeValidator,
    Field,
    StringConstraints,
    field_validator,
    model_validator,
)

from app.schemas.common import Name, RequestModel, ResponseModel

MAX_DEVICES = 1024
MAX_PORTS_PER_DEVICE = 1024
MAX_PORTS_PER_SCAN = 8192
MAX_CLOCK_SKEW = timedelta(minutes=5)
MAX_LABEL = 100  # length of scanner and device names in the database
PRIVATE_NETWORKS = tuple(  # RFC 1918
    IPv4Network(cidr) for cidr in ("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16")
)


def _clean(limit: int) -> BeforeValidator:
    """Drop control and format characters, truncate, and turn blank into None."""

    def clean(value: object) -> object:
        if not isinstance(value, str):
            return value
        printable = "".join(c for c in value if not unicodedata.category(c).startswith("C"))
        return printable.strip()[:limit] or None

    return BeforeValidator(clean)


def _normalise_mac(value: object) -> object:
    return value.lower().replace("-", ":") if isinstance(value, str) else value


def _require_private(value: IPv4Address) -> IPv4Address:
    if not any(value in network for network in PRIVATE_NETWORKS):
        raise ValueError("not a private (RFC 1918) address")
    return value


Label = Annotated[Name, Field(max_length=MAX_LABEL)]
Mac = Annotated[
    str,
    StringConstraints(pattern=r"^[0-9a-f]{2}(:[0-9a-f]{2}){5}$"),
    BeforeValidator(_normalise_mac),
]
PrivateIp = Annotated[IPv4Address, AfterValidator(_require_private)]
Hostname = Annotated[str | None, _clean(253)]
Vendor = Annotated[str | None, _clean(128)]
Service = Annotated[str | None, _clean(100)]


class ScannedPort(RequestModel):
    port: int = Field(ge=1, le=65535, strict=True)
    protocol: Literal["tcp", "udp"]
    service: Service = None


class ScannedDevice(RequestModel):
    mac: Mac
    ip: PrivateIp
    hostname: Hostname = None
    vendor: Vendor = None
    ports: list[ScannedPort] = Field(default=[], max_length=MAX_PORTS_PER_DEVICE)


class ScanUpload(RequestModel):
    scanned_at: AwareDatetime
    devices: list[ScannedDevice] = Field(max_length=MAX_DEVICES)

    @field_validator("scanned_at")
    @classmethod
    def _not_in_the_future(cls, value: datetime) -> datetime:
        if value > datetime.now(UTC) + MAX_CLOCK_SKEW:
            raise ValueError("scan time is in the future")
        return value

    @model_validator(mode="after")
    def _merge_duplicates(self) -> Self:
        """One entry per MAC and per port: the first one seen wins."""
        if sum(len(device.ports) for device in self.devices) > MAX_PORTS_PER_SCAN:
            raise ValueError(f"more than {MAX_PORTS_PER_SCAN} ports in one scan")
        devices: dict[str, ScannedDevice] = {}
        ports: dict[str, dict[tuple[int, str], ScannedPort]] = {}
        for device in self.devices:
            devices.setdefault(device.mac, device)
            for port in device.ports:
                ports.setdefault(device.mac, {}).setdefault((port.port, port.protocol), port)
        for mac, device in devices.items():
            device.ports = [port for _, port in sorted(ports.get(mac, {}).items())]
        self.devices = list(devices.values())
        return self


class ScanResult(ResponseModel):
    devices: int
    alerts: int


class ScannerCreate(RequestModel):
    name: Label


class ScannerRead(ResponseModel):
    id: UUID
    house_id: UUID
    name: str
    revoked_at: datetime | None
    last_seen_at: datetime | None


class ScannerCreated(ScannerRead):
    token: str
    """Returned by registration only; it cannot be recovered later."""


class PortRead(ResponseModel):
    port: int
    protocol: str
    service: str | None
    open: bool
    first_seen_at: datetime
    last_seen_at: datetime


class DeviceRead(ResponseModel):
    id: UUID
    house_id: UUID
    mac: str
    ip: str | None
    hostname: str | None
    """Reported by the network: untrusted."""
    vendor: str | None
    name: str | None
    room_id: UUID | None
    known: bool
    first_seen_at: datetime
    last_seen_at: datetime
    ports: list[PortRead] = []


class DeviceUpdate(RequestModel):
    """Only the fields that are sent change. A null name or room clears it."""

    name: Label | None = None
    room_id: UUID | None = None
    known: bool | None = None

    @model_validator(mode="after")
    def _check_fields(self) -> Self:
        if not self.model_fields_set:
            raise ValueError("nothing to update")
        if "known" in self.model_fields_set and self.known is None:
            raise ValueError("known cannot be null")
        return self


class Severity(StrEnum):
    INFO = "info"
    WARNING = "warning"
    CRITICAL = "critical"


class AlertKind(StrEnum):
    NEW_DEVICE = "new_device"
    NEW_PORT = "new_port"
    RISKY_PORT = "risky_port"


class AlertRead(ResponseModel):
    id: UUID
    house_id: UUID
    device_id: UUID
    kind: AlertKind
    severity: Severity
    message: str
    created_at: datetime
    acknowledged_at: datetime | None


class AlertUpdate(RequestModel):
    acknowledged: bool
