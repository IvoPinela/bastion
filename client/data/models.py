"""Records shared by the repository and the UI. Amounts are euros in Decimal."""

from dataclasses import dataclass
from datetime import date
from decimal import Decimal
from enum import StrEnum
from uuid import UUID

from attachment import Attachment


class LineKind(StrEnum):
    MATERIAL = "material"
    LABOUR = "labour"
    EQUIPMENT = "equipment"
    LICENCE = "licence"
    OTHER = "other"


@dataclass(frozen=True)
class House:
    id: UUID
    name: str
    budget: Decimal
    """VAT included. Zero means not set yet."""


@dataclass(frozen=True)
class Room:
    id: UUID
    house_id: UUID
    name: str
    budget: Decimal
    """VAT included. Zero means not set yet."""


@dataclass(frozen=True)
class Material:
    id: UUID
    house_id: UUID
    name: str


@dataclass(frozen=True)
class NewLine:
    net_amount: Decimal
    vat_rate: Decimal
    vat_amount: Decimal
    kind: LineKind = LineKind.MATERIAL
    room_id: UUID | None = None
    material_id: UUID | None = None
    new_material: str | None = None
    """Name of a material to create when the expense is stored."""
    description: str = ""


@dataclass(frozen=True)
class NewExpense:
    spent_on: date
    supplier: str
    lines: tuple[NewLine, ...]
    note: str | None = None
    attachments: tuple[Attachment, ...] = ()


@dataclass(frozen=True)
class Expense(NewExpense):
    id: UUID = None  # type: ignore[assignment]  # always set by the repository
    house_id: UUID = None  # type: ignore[assignment]

    @property
    def net(self) -> Decimal:
        return sum((line.net_amount for line in self.lines), Decimal("0.00"))

    @property
    def vat(self) -> Decimal:
        return sum((line.vat_amount for line in self.lines), Decimal("0.00"))

    @property
    def total(self) -> Decimal:
        return self.net + self.vat
