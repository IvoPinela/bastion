"""The home loan of a house, typed by the user from the bank statement."""

from decimal import Decimal
from typing import Annotated, Literal

from pydantic import Field, model_validator

from app.schemas.common import Money, RequestModel, ResponseModel

Rate = Annotated[Decimal, Field(ge=-10, le=100, decimal_places=3)]
Spread = Annotated[Decimal, Field(ge=0, le=100, decimal_places=3)]


class LoanWrite(RequestModel):
    capital: Money
    """Still owed. Zero means paid off."""
    rate_type: Literal["variable", "fixed"]
    rate: Rate
    """Annual percentage: the Euribor if variable, the whole rate if fixed."""
    spread: Spread = Decimal(0)
    months: int = Field(ge=0, le=600)
    insurance: Money = Decimal(0)

    @model_validator(mode="after")
    def _consistent(self):
        if (self.months == 0) != (self.capital == 0):
            raise ValueError("a paid off loan has no capital and no months")
        if self.rate_type == "fixed" and self.spread:
            raise ValueError("a fixed rate has no spread")
        return self


class LoanRead(ResponseModel):
    capital: Decimal
    rate_type: str
    rate: Decimal
    spread: Decimal
    months: int
    insurance: Decimal
