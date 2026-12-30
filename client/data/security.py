"""Network monitoring data (specification 003): scanners, devices, ports and alerts.

``SecurityMemory`` and ``SecurityHttp`` are mixins that ``InMemoryRepository`` and
``HttpRepository`` inherit. Importing this module also adds the texts of
``i18n/security.txt`` to the catalog, so API refusals are translated too.

Host names, vendors and service names come from the network: untrusted text, only
ever shown as plain text.
"""

import secrets
from dataclasses import dataclass, replace
from datetime import UTC, datetime
from pathlib import Path
from uuid import UUID, uuid4

import i18n
from data.repository import RepositoryError
from i18n import tr

MAX_LABEL = 100  # length of scanner and device names accepted by the API
PAGE_SIZE = 500  # the most the API returns at once


def _load_texts() -> None:
    """Texts already in the main catalog keep their translation."""
    path = Path(i18n.__file__).parent / "security.txt"
    for line in path.read_text(encoding="utf-8").splitlines():
        if line:
            english, *others = line.split("|")
            for code, value in zip(i18n.CATALOG, others, strict=True):
                i18n.CATALOG[code].setdefault(english, value)


_load_texts()


@dataclass(frozen=True)
class Scanner:
    id: UUID
    house_id: UUID
    name: str
    revoked_at: datetime | None = None
    last_seen_at: datetime | None = None


@dataclass(frozen=True)
class Port:
    port: int
    protocol: str
    service: str | None
    open: bool
    first_seen_at: datetime
    last_seen_at: datetime


@dataclass(frozen=True)
class Device:
    id: UUID
    house_id: UUID
    mac: str
    ip: str | None
    hostname: str | None
    vendor: str | None
    name: str | None
    room_id: UUID | None
    known: bool
    first_seen_at: datetime
    last_seen_at: datetime
    ports: tuple[Port, ...] = ()


@dataclass(frozen=True)
class Alert:
    id: UUID
    house_id: UUID
    device_id: UUID
    kind: str
    severity: str
    message: str
    created_at: datetime
    acknowledged_at: datetime | None = None


def _when(value: str | None) -> datetime | None:
    return datetime.fromisoformat(value) if value else None


def _scanner(row: dict) -> Scanner:
    return Scanner(
        UUID(row["id"]), UUID(row["house_id"]), row["name"],
        _when(row["revoked_at"]), _when(row["last_seen_at"]),
    )


def _port(row: dict) -> Port:
    return Port(
        row["port"], row["protocol"], row["service"], row["open"],
        _when(row["first_seen_at"]), _when(row["last_seen_at"]),
    )


def _device(row: dict) -> Device:
    return Device(
        UUID(row["id"]), UUID(row["house_id"]), row["mac"], row["ip"], row["hostname"],
        row["vendor"], row["name"], UUID(row["room_id"]) if row["room_id"] else None,
        row["known"], _when(row["first_seen_at"]), _when(row["last_seen_at"]),
        tuple(sorted((_port(p) for p in row["ports"]), key=lambda p: (p.port, p.protocol))),
    )


def _alert(row: dict) -> Alert:
    return Alert(
        UUID(row["id"]), UUID(row["house_id"]), UUID(row["device_id"]), row["kind"],
        row["severity"], row["message"], _when(row["created_at"]),
        _when(row["acknowledged_at"]),
    )


def _label(name: str) -> str:
    name = name.strip()
    if not name:
        raise RepositoryError(tr("Enter a name."))
    if len(name) > MAX_LABEL:
        raise RepositoryError(tr('Use at most {0} characters.', MAX_LABEL))
    return name


class SecurityMemory:
    """For ``InMemoryRepository``. The state is created on first use."""

    def _security(self) -> dict[str, dict]:
        if not hasattr(self, "_security_state"):
            self._security_state = {"scanners": {}, "devices": {}, "alerts": {}}
        return self._security_state

    def _of_house(self, kind: str, house_id: UUID) -> list:
        return [item for item in self._security()[kind].values() if item.house_id == house_id]

    def _found(self, kind: str, house_id: UUID, item_id: UUID, message: str):
        item = self._security()[kind].get(item_id)
        if item is None or item.house_id != house_id:
            raise RepositoryError(tr(message))
        return item

    def add_security_data(self, scanners=(), devices=(), alerts=()) -> None:
        """For the demo and tests: what only a scanner can create."""
        state = self._security()
        for kind, items in (("scanners", scanners), ("devices", devices), ("alerts", alerts)):
            state[kind].update({item.id: item for item in items})

    def list_scanners(self, house_id: UUID) -> list[Scanner]:
        return sorted(self._of_house("scanners", house_id), key=lambda s: s.name)

    def create_scanner(self, house_id: UUID, name: str) -> tuple[Scanner, str]:
        self._house(house_id)
        scanner = Scanner(uuid4(), house_id, _label(name))
        self.add_security_data(scanners=[scanner])
        return scanner, secrets.token_urlsafe(32)

    def revoke_scanner(self, house_id: UUID, scanner_id: UUID) -> None:
        scanner = self._found("scanners", house_id, scanner_id, "Active scanner not found")
        if scanner.revoked_at:
            raise RepositoryError(tr("Active scanner not found"))
        self.add_security_data(scanners=[replace(scanner, revoked_at=datetime.now(UTC))])

    def list_devices(self, house_id: UUID) -> list[Device]:
        found = self._of_house("devices", house_id)
        return sorted(found, key=lambda d: d.last_seen_at, reverse=True)

    def update_device(self, house_id: UUID, device_id: UUID, changes: dict) -> Device:
        """``changes`` may hold name, room_id and known; None clears a name or room."""
        device = self._found("devices", house_id, device_id, "Device not found")
        changes = dict(changes)
        if changes.get("name") is not None:
            changes["name"] = _label(changes["name"])
        if changes.get("room_id") is not None:
            self._room(house_id, changes["room_id"])
        device = replace(device, **changes)
        self.add_security_data(devices=[device])
        return device

    def list_alerts(
        self, house_id: UUID, acknowledged: bool = False, limit: int | None = None
    ) -> list[Alert]:
        """Newest first."""
        found = [
            a for a in self._of_house("alerts", house_id)
            if (a.acknowledged_at is not None) == acknowledged
        ]
        return sorted(found, key=lambda a: a.created_at, reverse=True)[:limit]

    def set_alert(self, house_id: UUID, alert_id: UUID, acknowledged: bool) -> None:
        alert = self._found("alerts", house_id, alert_id, "Alert not found")
        when = datetime.now(UTC) if acknowledged else None
        self.add_security_data(alerts=[replace(alert, acknowledged_at=when)])


class SecurityHttp:
    """For ``HttpRepository``: uses its ``_cache``, ``_send`` and ``_write``."""

    def _pages(self, path: str, build, limit: int | None = None) -> list:
        """Every row, or the first ``limit``, kept until something is written."""
        key = f"{path}#{limit}"
        if key not in self._cache:
            join = "&" if "?" in path else "?"
            size = min(limit or PAGE_SIZE, PAGE_SIZE)
            found: list = []
            while True:
                url = f"{path}{join}limit={size}&offset={len(found)}"
                rows = self._send("GET", url).json()
                found += [build(row) for row in rows]
                if len(rows) < size or (limit and len(found) >= limit):
                    break
            self._cache[key] = found[:limit]
        return list(self._cache[key])

    def list_scanners(self, house_id: UUID) -> list[Scanner]:
        return self._list(f"/houses/{house_id}/scanners", _scanner)

    def create_scanner(self, house_id: UUID, name: str) -> tuple[Scanner, str]:
        """The token is returned once and is not kept by the repository."""
        body = {"name": _label(name)}
        row = self._write("POST", f"/houses/{house_id}/scanners", json=body).json()
        return _scanner(row), row["token"]

    def revoke_scanner(self, house_id: UUID, scanner_id: UUID) -> None:
        self._write("DELETE", f"/houses/{house_id}/scanners/{scanner_id}")

    def list_devices(self, house_id: UUID) -> list[Device]:
        return self._pages(f"/houses/{house_id}/devices", _device)

    def update_device(self, house_id: UUID, device_id: UUID, changes: dict) -> Device:
        body = dict(changes)
        if body.get("name") is not None:
            body["name"] = _label(body["name"])
        if body.get("room_id") is not None:
            body["room_id"] = str(body["room_id"])
        path = f"/houses/{house_id}/devices/{device_id}"
        return _device(self._write("PATCH", path, json=body).json())

    def list_alerts(
        self, house_id: UUID, acknowledged: bool = False, limit: int | None = None
    ) -> list[Alert]:
        flag = "true" if acknowledged else "false"
        return self._pages(f"/houses/{house_id}/alerts?acknowledged={flag}", _alert, limit)

    def set_alert(self, house_id: UUID, alert_id: UUID, acknowledged: bool) -> None:
        self._write(
            "PATCH", f"/houses/{house_id}/alerts/{alert_id}", json={"acknowledged": acknowledged}
        )
