"""Purchase, payments, comparable houses and documents of a house."""

from datetime import date
from decimal import Decimal
from enum import StrEnum
from typing import Literal
from uuid import UUID

from pydantic import Field, model_validator

from app.schemas.common import Money, Name, PositiveMoney, RequestModel, ResponseModel, Text, VatRate


class DocumentKind(StrEnum):
    CONTRACT = "contract"
    DEED = "deed"
    FLOOR_PLAN = "floor_plan"
    ENERGY_CERTIFICATE = "energy_certificate"
    INSURANCE = "insurance"
    OTHER = "other"


class FinanceWrite(RequestModel):
    """All figures of a house at once. Zero means "not set"."""

    purchase_price: Money = Decimal(0)
    purchase_costs: Money = Decimal(0)
    area_m2: Money = Decimal(0)
    reference_price_m2: Money = Decimal(0)
    estimated_value: Money = Decimal(0)
    sale_fee_rate: VatRate = Decimal(0)


class FinanceRead(ResponseModel):
    purchase_price: Decimal = Decimal("0.00")
    purchase_costs: Decimal = Decimal("0.00")
    area_m2: Decimal = Decimal("0.00")
    reference_price_m2: Decimal = Decimal("0.00")
    estimated_value: Decimal = Decimal("0.00")
    sale_fee_rate: Decimal = Decimal("0.00")


class ProfileWrite(RequestModel):
    """What the house is and where it is. Empty text or zero means "not set"."""

    property_type: Literal["", "apartment", "house", "land", "other"] = ""
    typology: str = Field("", max_length=20)
    build_year: int = 0
    condition: Literal["", "new", "good", "needs_work", "renovating", "ruin"] = ""
    energy_class: Literal["", "A+", "A", "B", "B-", "C", "D", "E", "F"] = ""
    energy_year: int = 0
    address: str = Field("", max_length=300)
    postal_code: str = Field("", pattern=r"^(\d{4}-\d{3})?$")
    city: str = Field("", max_length=200)
    municipality: str = Field("", max_length=200)
    district: str = Field("", max_length=200)
    appraisal_value: Money = Decimal(0)
    appraisal_date: date | None = None

    @model_validator(mode="after")
    def _years(self):
        if self.build_year and not 1500 <= self.build_year <= 2200:
            raise ValueError("build_year is out of range")
        if self.energy_year and not 2000 <= self.energy_year <= 2200:
            raise ValueError("energy_year is out of range")
        return self


class ProfileRead(ResponseModel):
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


class CostCreate(RequestModel):
    kind: Literal["condominium", "home_insurance", "life_insurance", "mortgage", "property_tax",
                  "water", "electricity", "gas", "internet", "other"]
    amount: PositiveMoney
    frequency: Literal["monthly", "quarterly", "yearly"]
    note: Text = ""
    ends_on: date | None = None


class CostRead(ResponseModel):
    id: UUID
    kind: str
    amount: Decimal
    frequency: str
    note: str
    ends_on: date | None = None


class PaymentCreate(RequestModel):
    paid_on: date
    description: Text = ""
    amount: PositiveMoney


class PaymentRead(ResponseModel):
    id: UUID
    paid_on: date
    description: str
    amount: Decimal


class ComparableCreate(RequestModel):
    description: Name
    price: PositiveMoney
    area_m2: PositiveMoney
    sold: bool = False
    seen_on: date
    link: Text = ""
    location: str = Field("", max_length=300)


class ComparableRead(ResponseModel):
    id: UUID
    description: str
    price: Decimal
    area_m2: Decimal
    sold: bool
    seen_on: date
    link: str
    location: str = ""


class DocumentRead(ResponseModel):
    id: UUID
    kind: DocumentKind
    storage_path: str
    mime_type: str


class PropertyRead(ResponseModel):
    finance: FinanceRead
    profile: ProfileRead
    costs: list[CostRead]
    payments: list[PaymentRead]
    comparables: list[ComparableRead]
    documents: list[DocumentRead]
