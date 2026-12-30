from typing import Literal

from pydantic import StrictBool

from app.schemas.common import RequestModel, ResponseModel


class SmartDeviceRead(ResponseModel):
    entity_id: str
    name: str
    kind: Literal["light", "switch", "fan", "input_boolean", "sensor", "binary_sensor"]
    state: str
    unit: str | None
    device_class: str | None
    area: str | None
    available: bool
    controllable: bool


class SmartHomeRead(ResponseModel):
    status: Literal["ok", "not_configured", "unreachable", "token_refused"]
    areas_known: bool = False
    devices: list[SmartDeviceRead] = []


class SmartSwitch(RequestModel):
    on: StrictBool
