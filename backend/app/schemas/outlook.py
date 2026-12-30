"""Factors of the property and condominium works."""

from decimal import Decimal
from typing import Annotated
from uuid import UUID

from pydantic import Field, StringConstraints

from app.schemas.common import Money, RequestModel, ResponseModel

Title = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=120)]
Percent = Annotated[Decimal, Field(ge=0, le=100, decimal_places=4)]
Adjustment = Annotated[Decimal, Field(ge=-90, le=200, decimal_places=2)]


class FactorsWrite(RequestModel):
    land_m2: Money = Decimal(0)
    land_price_m2: Money = Decimal(0)
    median_price_m2: Money = Decimal(0)
    median_source: str = Field("", max_length=200)
    adjustment: Adjustment = Decimal(0)
    attic_m2: Money = Decimal(0)
    attic_price_m2: Money = Decimal(0)
    outdoor_m2: Money = Decimal(0)
    outdoor_price_m2: Money = Decimal(0)


class FactorsRead(ResponseModel):
    land_m2: Decimal
    land_price_m2: Decimal
    median_price_m2: Decimal
    median_source: str
    adjustment: Decimal
    attic_m2: Decimal = Decimal(0)
    attic_price_m2: Decimal = Decimal(0)
    outdoor_m2: Decimal = Decimal(0)
    outdoor_price_m2: Decimal = Decimal(0)


class WorkWrite(RequestModel):
    title: Title
    year: int = Field(ge=1900, le=2200)
    done: bool = False
    total_cost: Money
    share_rate: Percent
    month: int = Field(0, ge=0, le=12)
    payers: int = Field(0, ge=0, le=10000)


class WorkRead(ResponseModel):
    id: UUID
    title: str
    year: int
    done: bool
    total_cost: Decimal
    share_rate: Decimal
    month: int = 0
    payers: int = 0
