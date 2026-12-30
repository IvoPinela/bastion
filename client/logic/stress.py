"""What if the Euribor moves, and the value and debt year by year.

Pure, Decimal. These are scenarios chosen by the owner, never a forecast.
"""

from dataclasses import dataclass
from decimal import ROUND_HALF_UP, Decimal

from logic.loan import instalment, plan
from logic.outlook import Year

ZERO = Decimal("0.00")
HORIZON = 30
STEPS = tuple(Decimal(s) for s in ("-1", "0", "0.5", "1", "2", "3"))


@dataclass(frozen=True)
class Stress:
    delta: Decimal
    """Percentage points added to the Euribor."""
    annual_rate: Decimal
    instalment: Decimal
    month_difference: Decimal

    @property
    def year_difference(self) -> Decimal:
        return self.month_difference * 12


def stress(capital: Decimal, rate: Decimal, spread: Decimal, months: int,
           delta: Decimal) -> Stress:
    """A new Euribor of ``rate + delta`` over the capital and months left."""
    new = max(rate + delta + spread, Decimal("0"))
    now = instalment(capital, max(rate + spread, Decimal("0")), months)
    paid = instalment(capital, new, months)
    return Stress(delta, new, paid, paid - now)


def timeline(value_now: Decimal, rate: Decimal, balances: list[Decimal],
             years: int = HORIZON) -> list[Year]:
    """One entry for today and for each year, ``rate`` in percent a year."""
    return [
        Year(
            number,
            (value_now * (1 + rate / 100) ** number).quantize(
                Decimal("0.01"), rounding=ROUND_HALF_UP),
            balances[number * 12] if number * 12 < len(balances) else ZERO,
        )
        for number in range(years + 1)
    ]


def balances_of(loan) -> list[Decimal]:
    if not loan or not loan.capital:
        return [ZERO]
    return plan(loan.capital, loan.annual_rate, loan.months).balances()
