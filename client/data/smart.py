"""Smart home devices, read and switched through the Bastion API.

``SmartMemory`` and ``SmartHttp`` are mixins that ``InMemoryRepository`` and
``HttpRepository`` inherit. The client never sees the Home Assistant token.

Names, states and areas come from Home Assistant: untrusted text, only ever shown
as plain text.
"""

import time
from dataclasses import dataclass, replace
from urllib.parse import quote
from uuid import UUID

from i18n import tr

FRESH_SECONDS = 10  # lights are switched elsewhere too


@dataclass(frozen=True)
class SmartDevice:
    entity_id: str
    name: str
    kind: str
    state: str
    unit: str | None = None
    device_class: str | None = None
    area: str | None = None
    available: bool = True
    controllable: bool = False

    @property
    def on(self) -> bool:
        return self.state == "on"


@dataclass(frozen=True)
class SmartHome:
    status: str
    """ok, not_configured, unreachable or token_refused."""
    devices: tuple[SmartDevice, ...] = ()
    areas_known: bool = True


def _demo_devices() -> dict[str, SmartDevice]:
    def device(entity_id, name, area, state, unit=None, device_class=None):
        kind = entity_id.partition(".")[0]
        return SmartDevice(
            entity_id, name, kind, state, unit, device_class, area,
            state != "unavailable", kind in ("light", "switch", "fan", "input_boolean"),
        )

    devices = (
        device("light.kitchen_ceiling", "Ceiling light", "Kitchen", "on"),
        device("switch.coffee_machine", "Coffee machine", "Kitchen", "off"),
        device("sensor.kitchen_temperature", "Temperature", "Kitchen", "21.4", "°C"),
        device("light.living_room_lamp", "Floor lamp", "Living room", "off"),
        device("fan.living_room", "Ceiling fan", "Living room", "off"),
        device("binary_sensor.front_window", "Front window", "Living room", "off",
               device_class="window"),
        device("fan.bathroom_extractor", "Extractor fan", "Bathroom", "off"),
        device("sensor.bathroom_humidity", "Humidity", "Bathroom", "58", "%"),
        device("light.bedroom", "Bedside light", "Bedroom", "unavailable"),
        device("input_boolean.holiday_mode", "Holiday mode", None, "off"),
    )
    return {d.entity_id: d for d in devices}


class SmartMemory:
    """For ``InMemoryRepository``. Only the demo has devices, in its first house."""

    def _smart_devices(self, house_id: UUID) -> dict[str, SmartDevice] | None:
        self._house(house_id)
        if not self.is_demo or self.list_houses()[0].id != house_id:
            return None
        # Created on first use, so the repository's __init__ needs no change.
        if "_smart" not in self.__dict__:
            self._smart = _demo_devices()
        return self._smart

    def smart_home(self, house_id: UUID) -> SmartHome:
        devices = self._smart_devices(house_id)
        if devices is None:
            return SmartHome("not_configured")
        return SmartHome("ok", tuple(devices.values()))

    def set_smart_device(self, house_id: UUID, entity_id: str, on: bool) -> None:
        devices = self._smart_devices(house_id) or {}
        device = devices.get(entity_id)
        if device is None or not device.controllable or not device.available:
            # Imported here: data.repository may import modules that import this one.
            from data.repository import RepositoryError

            raise RepositoryError(tr("Home Assistant device not found"))
        devices[entity_id] = replace(device, state="on" if on else "off")


def _device(row: dict) -> SmartDevice:
    return SmartDevice(**{key: row[key] for key in SmartDevice.__dataclass_fields__})


class SmartHttp:
    """For ``HttpRepository``: uses its ``_cache`` and ``_send``."""

    def smart_home(self, house_id: UUID) -> SmartHome:
        path = f"/houses/{house_id}/smart"
        kept = self._cache.get(path)
        if kept and time.monotonic() - kept[0] < FRESH_SECONDS:
            return kept[1]
        body = self._send("GET", path).json()
        found = SmartHome(
            body["status"], tuple(_device(row) for row in body["devices"]), body["areas_known"]
        )
        self._cache[path] = (time.monotonic(), found)
        return found

    def set_smart_device(self, house_id: UUID, entity_id: str, on: bool) -> None:
        path = f"/houses/{house_id}/smart"
        try:
            self._send("PUT", f"{path}/devices/{quote(entity_id, safe='')}", json={"on": on})
        finally:
            # Nothing else Bastion holds changes when a light is switched.
            self._cache.pop(path, None)
