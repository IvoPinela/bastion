"""The personal budget. No field for account or card numbers, and long runs of
digits are refused in the two free texts."""

import re
from datetime import date
from decimal import Decimal
from typing import Annotated, Literal
from uuid import UUID

from pydantic import AfterValidator, Field, StringConstraints

from app.schemas.common import Money, RequestModel
from app.services.money import MAX_AMOUNT

_NUMBER = re.compile(r"(\d[ -]?){9,}")


def _no_numbers(value: str) -> str:
    if _NUMBER.search(value):
        raise ValueError("account and card numbers are not stored")
    return value


Balance = Annotated[Decimal, Field(ge=-MAX_AMOUNT, le=MAX_AMOUNT, decimal_places=2)]
Series = Annotated[str, StringConstraints(strip_whitespace=True, max_length=20),
                   AfterValidator(_no_numbers)]
Label = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=60),
                  AfterValidator(_no_numbers)]
MonthNumber = Annotated[int, Field(ge=1, le=12)]


class Account(RequestModel):
    kind: Literal["main", "savings", "meal", "flex"]
    balance: Balance


class Certificate(RequestModel):
    kind: Literal["aforro", "tesouro"]
    series: Series
    amount: Money
    bought: date
    rate: Annotated[Decimal, Field(ge=0, le=100, decimal_places=4)]


class Due(RequestModel):
    name: Label
    amount: Money
    day: int = Field(ge=1, le=31)
    month: int = Field(0, ge=0, le=12)


class Investment(RequestModel):
    kind: Literal["deposit", "ppr", "funds", "shares", "crypto", "other"]
    name: Label
    invested: Money
    value: Money
    updated: date


class Movement(RequestModel):
    on: date
    amount: Money
    category: Literal["food", "house", "bills", "transport", "health", "leisure",
                      "shopping", "other"]
    description: Annotated[str, StringConstraints(strip_whitespace=True, max_length=60),
                           AfterValidator(_no_numbers)] = ""


class Snapshot(RequestModel):
    month: str = Field(pattern=r"^\d{4}-\d{2}$")
    total: Balance


class Limit(RequestModel):
    category: Literal["food", "house", "bills", "transport", "health", "leisure",
                      "shopping", "other", "electricity", "water", "gas", "internet",
                      "gym", "netflix", "spotify", "ai"]
    amount: Money


class BudgetData(RequestModel):
    salary: Money = Decimal(0)
    holiday: Money = Decimal(0)
    holiday_month: MonthNumber = 6
    christmas: Money = Decimal(0)
    christmas_month: MonthNumber = 11
    meal_day: Money = Decimal(0)
    meal_days: int = Field(22, ge=0, le=31)
    meal_mode: Literal["card", "cash"] = "card"
    flex: Money = Decimal(0)
    food: Money = Decimal(0)
    flex_spending: Money = Decimal(0)
    other: Money = Decimal(0)
    save_rate: int = Field(20, ge=0, le=100)
    confirmed: str = Field("", pattern=r"^(\d{4}-\d{2})?$")
    accounts: list[Account] = Field(default_factory=list, max_length=100)
    certificates: list[Certificate] = Field(default_factory=list, max_length=100)
    payments: list[Due] = Field(default_factory=list, max_length=100)
    investments: list[Investment] = Field(default_factory=list, max_length=100)
    movements: list[Movement] = Field(default_factory=list, max_length=500)
    history: list[Snapshot] = Field(default_factory=list, max_length=120)
    limits: list[Limit] = Field(default_factory=list, max_length=20)


class BudgetDocument(BudgetData):
    """The budget as it travels. ``version`` is the one a save is based on, 0 when
    nothing was saved yet; it is kept in its own column, not in the document."""

    version: int = Field(0, ge=0)
    applied: list[UUID] | None = Field(None, max_length=100)
    """Ids of the expenses a phone has already added, so that one sent again after
    a lost answer is not counted twice. Kept as it was when a sender omits it."""
