"""The renting scenario of a house: the user's figures and assumptions."""

from datetime import date
from decimal import Decimal
from typing import Annotated, Literal

from pydantic import Field

from app.schemas.common import Money, RequestModel, ResponseModel

Percent = Annotated[Decimal, Field(ge=0, le=100, decimal_places=3)]
Change = Annotated[Decimal, Field(ge=-50, le=50, decimal_places=3)]
"""A yearly change, which can be a fall."""


class RentalWrite(RequestModel):
    purchase_date: date | None = None
    rent: Money = Decimal(0)
    empty_months: Annotated[Decimal, Field(ge=0, le=12, decimal_places=3)] = Decimal(0)
    rent_growth: Change = Decimal(0)
    condominium: Money = Decimal(0)
    """A month. The next three are a year."""
    imi: Money = Decimal(0)
    insurance: Money = Decimal(0)
    maintenance: Money = Decimal(0)
    management_rate: Percent = Decimal(0)
    contract: Literal["standard", "years5", "years10", "years20", "moderate"] = "standard"
    tax_rate: Percent
    appreciation_low: Change
    appreciation_base: Change
    appreciation_high: Change
    years: int = Field(ge=1, le=40)
    sale_tax_rate: Percent
    other_return: Change


class RentalRead(ResponseModel):
    purchase_date: date | None
    rent: Decimal
    empty_months: Decimal
    rent_growth: Decimal
    condominium: Decimal
    imi: Decimal
    insurance: Decimal
    maintenance: Decimal
    management_rate: Decimal
    contract: str
    tax_rate: Decimal
    appreciation_low: Decimal
    appreciation_base: Decimal
    appreciation_high: Decimal
    years: int
    sale_tax_rate: Decimal
    other_return: Decimal
