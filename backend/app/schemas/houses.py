from datetime import datetime
from decimal import Decimal
from enum import StrEnum
from uuid import UUID

from app.schemas.common import Money, Name, RequestModel, ResponseModel, UpdateModel


class MemberRole(StrEnum):
    OWNER = "owner"
    EDITOR = "editor"
    VIEWER = "viewer"


class HouseCreate(RequestModel):
    name: Name
    budget: Money
    """Total budget, VAT included."""


class HouseUpdate(UpdateModel):
    name: Name | None = None
    budget: Money | None = None


class HouseRead(ResponseModel):
    id: UUID
    name: str
    budget: Decimal
    created_by: UUID | None
    """Null once the creator's account has been removed."""
    created_at: datetime


class MemberRead(ResponseModel):
    house_id: UUID
    user_id: UUID
    role: MemberRole


class RoomCreate(RequestModel):
    name: Name
    budget: Money
    """Room budget, VAT included."""


class RoomUpdate(UpdateModel):
    name: Name | None = None
    budget: Money | None = None


class RoomRead(ResponseModel):
    id: UUID
    house_id: UUID
    name: str
    budget: Decimal


class MaterialCreate(RequestModel):
    name: Name


class MaterialRead(ResponseModel):
    id: UUID
    house_id: UUID
    name: str
