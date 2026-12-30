"""Price per square metre with land, what is yours over time and condominium works.

Pure, Decimal. Zero means "not set". Every result is an estimate.
"""

from dataclasses import dataclass
from decimal import ROUND_HALF_UP, Decimal

ZERO = Decimal("0.00")
_CENT = Decimal("0.01")
YEARS = (0, 1, 2, 5, 10, 20)


def _cents(value: Decimal) -> Decimal:
    return value.quantize(_CENT, rounding=ROUND_HALF_UP)


def estimate(area: Decimal, price_m2: Decimal, adjustment: Decimal,
             land: Decimal, land_price_m2: Decimal, attic: Decimal = ZERO,
             attic_price_m2: Decimal = ZERO, outdoor: Decimal = ZERO,
             outdoor_price_m2: Decimal = ZERO) -> tuple[Decimal, Decimal]:
    """(building, land). ``adjustment`` is a percentage for what the median misses.

    The attic is part of the building and the outdoor area part of the land, each
    at its own price per m².
    """
    building = _cents(area * price_m2 * (1 + adjustment / 100))
    return (building + _cents(attic * attic_price_m2),
            _cents(land * land_price_m2) + _cents(outdoor * outdoor_price_m2))


def share_of(total: Decimal, rate: Decimal) -> Decimal:
    """The owner's part of a condominium cost, ``rate`` in percent."""
    return _cents(total * rate / 100)


def my_part(total_cost: Decimal, share_rate: Decimal, payers: int = 0) -> Decimal:
    """By the owner's share if it is known, else split evenly between the payers."""
    if share_rate > 0:
        return share_of(total_cost, share_rate)
    return _cents(total_cost / payers) if payers > 0 else ZERO


@dataclass(frozen=True)
class Year:
    number: int
    value: Decimal
    debt: Decimal

    @property
    def yours(self) -> Decimal:
        return self.value - self.debt


def equity(value_now: Decimal, rate: Decimal, balances: list[Decimal]) -> list[Year]:
    """Value growing at ``rate`` percent a year against the loan's monthly balances."""
    found = []
    for number in YEARS:
        month = number * 12
        debt = balances[month] if month < len(balances) else ZERO
        found.append(Year(number, _cents(value_now * (1 + rate / 100) ** number), debt))
    return found
