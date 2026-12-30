"""Rooms drawn on the floor plan and what is recorded in them."""

from typing import Annotated, Literal, Self
from uuid import UUID

from pydantic import Field, StringConstraints, model_validator

from app.schemas.common import RequestModel, ResponseModel

RoomName = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=100)]
Detail = Annotated[str, StringConstraints(strip_whitespace=True, max_length=200)]
Start = Annotated[float, Field(ge=0, le=1, allow_inf_nan=False)]
Side = Annotated[float, Field(gt=0, le=1, allow_inf_nan=False)]
ItemKind = Literal[
    "water_heater", "central_heating", "window", "paint", "electrics", "plumbing", "other",
    "attic", "garage", "parking", "insulation", "roof", "lift", "facade",
]


class PlanRoomWrite(RequestModel):
    """Position and size are fractions of the floor plan image."""

    name: RoomName
    x: Start
    y: Start
    w: Side
    h: Side

    @model_validator(mode="after")
    def _inside(self) -> Self:
        # Rounded as the database stores them.
        self.x, self.y, self.w, self.h = (round(v, 4) for v in (self.x, self.y, self.w, self.h))
        if not (self.w > 0 and self.h > 0):
            raise ValueError("the room is too small")
        if round(self.x + self.w, 4) > 1 or round(self.y + self.h, 4) > 1:
            raise ValueError("the room is outside the plan")
        return self


class PlanRoomRead(ResponseModel):
    id: UUID
    name: str
    x: float
    y: float
    w: float
    h: float
    wall_color: str = ""
    floor_color: str = ""
    width_cm: int = 0


Color = Annotated[str, StringConstraints(pattern=r"^#[0-9A-Fa-f]{6}$", to_upper=True)]
RoomColor = Annotated[str, StringConstraints(pattern=r"^(#[0-9A-Fa-f]{6})?$", to_upper=True)]
FurnitureKind = Literal[
    "sofa", "bed", "table", "chair", "wardrobe", "counter", "fridge", "oven", "sink", "washer",
    "toilet", "bathtub", "shower", "tv_unit", "desk", "shelf", "rug", "plant", "box",
]
Centre = Annotated[float, Field(ge=0, le=1, allow_inf_nan=False)]
FloorSide = Annotated[int, Field(ge=10, le=600)]


class RoomStyleWrite(RequestModel):
    """Empty colours and a width of zero mean "not set"."""

    wall_color: RoomColor = ""
    floor_color: RoomColor = ""
    width_cm: int = 0

    @model_validator(mode="after")
    def _width(self) -> Self:
        if self.width_cm and not 100 <= self.width_cm <= 3000:
            raise ValueError("width is out of range")
        return self


class FurnitureWrite(RequestModel):
    """The centre is in fractions of the room, the sizes are centimetres."""

    room_id: UUID
    kind: FurnitureKind
    x: Centre
    y: Centre
    width: FloorSide
    depth: FloorSide
    height: Annotated[int, Field(ge=1, le=300)]
    rotation: Literal[0, 90, 180, 270] = 0
    color: Color


class FurnitureRead(ResponseModel):
    id: UUID
    room_id: UUID
    kind: str
    x: float
    y: float
    width: int
    depth: int
    height: int
    rotation: int
    color: str


class PlanItemWrite(RequestModel):
    """No room means the whole house. A year of zero means "not set"."""

    kind: ItemKind
    room_id: UUID | None = None
    detail: Detail = ""
    year: int = 0
    status: Literal["", "done", "planned"] = ""

    @model_validator(mode="after")
    def _year(self) -> Self:
        if self.year and not 1500 <= self.year <= 2200:
            raise ValueError("year is out of range")
        return self


class PlanItemRead(ResponseModel):
    id: UUID
    kind: str
    room_id: UUID | None = None
    detail: str
    year: int
    status: str


class PlanRead(ResponseModel):
    rooms: list[PlanRoomRead]
    items: list[PlanItemRead]


Wall = Literal["north", "east", "south", "west"]


class PhotoRead(ResponseModel):
    id: UUID
    room_id: UUID
    wall: str
