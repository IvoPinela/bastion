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
