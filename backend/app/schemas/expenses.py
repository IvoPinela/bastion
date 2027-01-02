from datetime import date
from decimal import Decimal
from enum import StrEnum
from typing import Self
from uuid import UUID

from pydantic import Field, model_validator

from app.schemas.common import (
    Money,
    Name,
    PositiveMoney,
    RequestModel,
    ResponseModel,
    Text,
    UpdateModel,
    VatRate,
)
from app.services.money import resolve_vat


class LineKind(StrEnum):
    MATERIAL = "material"
    LABOUR = "labour"
    EQUIPMENT = "equipment"
    LICENCE = "licence"
    OTHER = "other"


class ExpenseLineCreate(RequestModel):
    room_id: UUID | None = None
    kind: LineKind
    material_id: UUID | None = None
    description: Text = ""
    net_amount: PositiveMoney
    vat_rate: VatRate
    vat_amount: Money | None = None
    """Send only to match the invoice; otherwise computed from the rate.

    Always set once the model is validated.
    """

    @model_validator(mode="after")
    def _fill_vat(self) -> Self:
        self.vat_amount = resolve_vat(self.net_amount, self.vat_rate, self.vat_amount)
        return self


class ExpenseLineRead(ResponseModel):
    id: UUID
    house_id: UUID
    expense_id: UUID
    room_id: UUID | None
    kind: LineKind
    material_id: UUID | None
    description: str
    net_amount: Decimal
    vat_rate: Decimal
    vat_amount: Decimal


class ExpenseCreate(RequestModel):
    id: UUID | None = None
    """Chosen by the sender so that sending the same expense again creates nothing."""
    spent_on: date
    supplier: Name
    note: Text | None = None
    lines: list[ExpenseLineCreate] = Field(min_length=1, max_length=200)


class ExpenseUpdate(UpdateModel):
    NULLABLE = frozenset({"note"})

    spent_on: date | None = None
    supplier: Name | None = None
    note: Text | None = None
    lines: list[ExpenseLineCreate] | None = Field(default=None, min_length=1, max_length=200)


class SignedUrlRead(ResponseModel):
    url: str
    expires_in: int
    """Seconds until the URL stops working."""


class AttachmentRead(ResponseModel):
    id: UUID
    house_id: UUID
    expense_id: UUID
    storage_path: str
    mime_type: str


class ExpenseRead(ResponseModel):
    id: UUID
    house_id: UUID
    spent_on: date
    supplier: str
    note: str | None
    lines: list[ExpenseLineRead]
    attachments: list[AttachmentRead] = []
