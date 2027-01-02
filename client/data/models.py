"""Records shared by the repository and the UI. Amounts are euros in Decimal."""

from dataclasses import dataclass
from datetime import date
from decimal import Decimal
from enum import StrEnum
from uuid import UUID

from attachment import Attachment
from core.finance import Finance, Valuation, valuate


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


DOCUMENT_KINDS = {
    "contract": "Purchase contract",
    "deed": "Deed",
    "floor_plan": "Floor plan",
    "energy_certificate": "Energy certificate",
    "insurance": "Insurance policy",
    "other": "Other document",
}


PROPERTY_TYPES = {"apartment": "Apartment", "house": "House", "land": "Land", "other": "Other"}
CONDITIONS = {
    "new": "New",
    "good": "Good",
    "needs_work": "Needs work",
    "renovating": "Being renovated",
    "ruin": "Ruin",
}
ENERGY_CLASSES = ("A+", "A", "B", "B-", "C", "D", "E", "F")
COST_KINDS = {
    "condominium": "Condominium",
    "home_insurance": "Home insurance",
    "life_insurance": "Life insurance",
    "mortgage": "Mortgage",
    "property_tax": "Property tax (IMI)",
    "water": "Water",
    "electricity": "Electricity",
    "gas": "Gas",
    "internet": "Internet and TV",
    "other": "Other",
}
FREQUENCIES = {"monthly": ("Monthly", 12), "quarterly": ("Quarterly", 4), "yearly": ("Yearly", 1)}
CERTIFICATE_YEARS = 10
"""How long a home's energy certificate is normally valid."""


@dataclass(frozen=True)
class Profile:
    """What the house is and where it is. Empty text or zero means "not set"."""

    property_type: str = ""
    typology: str = ""
    build_year: int = 0
    condition: str = ""
    energy_class: str = ""
    energy_year: int = 0
    address: str = ""
    postal_code: str = ""
    city: str = ""
    municipality: str = ""
    district: str = ""
    appraisal_value: Decimal = Decimal("0.00")
    appraisal_date: date | None = None

    def age(self, today: date) -> int | None:
        return max(today.year - self.build_year, 0) if self.build_year else None

    def certificate_until(self) -> int | None:
        return self.energy_year + CERTIFICATE_YEARS if self.energy_year else None


@dataclass(frozen=True)
class FixedCost:
    id: UUID
    kind: str
    amount: Decimal
    frequency: str
    note: str = ""
    ends_on: date | None = None

    @property
    def yearly(self) -> Decimal:
        return self.amount * FREQUENCIES[self.frequency][1]


@dataclass(frozen=True)
class Payment:
    id: UUID
    paid_on: date
    description: str
    amount: Decimal


@dataclass(frozen=True)
class Comparable:
    id: UUID
    description: str
    price: Decimal
    area_m2: Decimal
    sold: bool
    seen_on: date
    link: str = ""
    location: str = ""


@dataclass(frozen=True)
class Document:
    id: UUID
    kind: str
    name: str


@dataclass(frozen=True)
class Property:
    finance: Finance = Finance()
    payments: tuple[Payment, ...] = ()
    comparables: tuple[Comparable, ...] = ()
    documents: tuple[Document, ...] = ()
    profile: Profile = Profile()
    costs: tuple[FixedCost, ...] = ()

    def yearly_costs(self) -> Decimal:
        return sum((c.yearly for c in self.costs), Decimal("0.00"))

    def monthly_costs(self) -> Decimal:
        return (self.yearly_costs() / 12).quantize(Decimal("0.01"))

    def valuation(self, works: Decimal) -> Valuation:
        return valuate(
            self.finance,
            [p.amount for p in self.payments],
            [(c.price, c.area_m2, c.sold) for c in self.comparables],
            works,
        )
