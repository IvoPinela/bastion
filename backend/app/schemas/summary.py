"""Response shape of ``app.services.summary.Summary``."""

from decimal import Decimal
from typing import Any
from uuid import UUID

from pydantic import field_validator

from app.schemas.common import ResponseModel


class TotalsRead(ResponseModel):
    net: Decimal
    vat: Decimal
    total: Decimal


class HouseSummaryRead(ResponseModel):
    budget: Decimal
    spent: TotalsRead
    variance: Decimal
    """Budget minus spent (VAT included). Negative means over budget."""


class RoomSummaryRead(HouseSummaryRead):
    room_id: UUID
    name: str


class KindTotalsRead(TotalsRead):
    kind: str


class MaterialTotalsRead(TotalsRead):
    material_id: UUID | None


def _rows(key: str, value: Any) -> Any:
    if not isinstance(value, dict):
        return value
    return [
        {key: item, "net": t.net, "vat": t.vat, "total": t.total} for item, t in value.items()
    ]


class SummaryRead(ResponseModel):
    house: HouseSummaryRead
    rooms: list[RoomSummaryRead]
    unassigned: TotalsRead
    by_kind: list[KindTotalsRead]
    by_material: list[MaterialTotalsRead]

    @field_validator("by_kind", mode="before")
    @classmethod
    def _kind_rows(cls, value: Any) -> Any:
        return _rows("kind", value)

    @field_validator("by_material", mode="before")
    @classmethod
    def _material_rows(cls, value: Any) -> Any:
        return _rows("material_id", value)
