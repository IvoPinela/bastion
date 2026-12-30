"""Home loan arithmetic in Decimal: instalments, schedules and early repayment.

Constant instalment (French method) with a monthly rate of one twelfth of the
annual rate. Interest is rounded half up to cents every month and the last
instalment absorbs the rounding. A bank may round or count days differently, so
everything here is an estimate.
"""

import re
from dataclasses import dataclass
from datetime import date
from decimal import ROUND_HALF_UP, Decimal, localcontext

CENT = Decimal("0.01")
ZERO = Decimal("0.00")
MAX_MONTHS = 600

VARIABLE, FIXED = "variable", "fixed"

# Legal maximum early repayment fee, percent of the capital repaid.
# Decree-Law 74-A/2017, as published by Banco de Portugal.
MAX_FEE = {VARIABLE: Decimal("0.5"), FIXED: Decimal("2")}
# The 2027 State Budget removes the fee on variable-rate periods from this day.
VARIABLE_FEE_ENDS = date(2027, 1, 1)
# Stamp duty on the bank's commission, percent of the commission (not of the capital).
FEE_STAMP = Decimal("4")

_RATE = re.compile(r"-?\d{1,3}([.,]\d{1,3})?")


@dataclass(frozen=True)
class Month:
    number: int
    interest: Decimal
    principal: Decimal
    balance: Decimal

    @property
    def payment(self) -> Decimal:
        return self.interest + self.principal


@dataclass(frozen=True)
class Plan:
    """A loan from today until it is paid off."""

    capital: Decimal
    instalment: Decimal
    schedule: tuple[Month, ...]

    @property
    def months(self) -> int:
        return len(self.schedule)

    @property
    def interest(self) -> Decimal:
        return sum((m.interest for m in self.schedule), ZERO)

    def balances(self) -> list[Decimal]:
        """Capital owed today and after each month."""
        return [self.capital, *(m.balance for m in self.schedule)]


@dataclass(frozen=True)
class Option:
    plan: Plan
    interest_saved: Decimal
    net_saving: Decimal
    """Interest saved minus the fee."""
    insurance_saved: Decimal
    """Premiums not paid because the loan ends sooner, at today's premium."""


@dataclass(frozen=True)
class Comparison:
    amount: Decimal
    fee: Decimal
    """The commission plus its stamp duty."""
    current: Plan
    shorter_term: Option
    lower_instalment: Option


def _cents(value: Decimal) -> Decimal:
    return value.quantize(CENT, rounding=ROUND_HALF_UP)


def parse_rate(text: str) -> Decimal | None:
    """Read a percentage with up to 3 decimals. Euribor can be negative."""
    text = (text or "").strip().replace("%", "").replace(" ", "")
    if not _RATE.fullmatch(text):
        return None
    return Decimal(text.replace(",", "."))


def instalment(capital: Decimal, annual_rate: Decimal, months: int) -> Decimal:
    """Monthly instalment, capital and interest only."""
    if capital < 0 or annual_rate < 0 or not 0 <= months <= MAX_MONTHS:
        raise ValueError("capital, rate or months out of range")
    if not capital or not months:
        return ZERO
    with localcontext() as context:
        context.prec = 34
        rate = annual_rate / 1200
        if not rate:
            return _cents(capital / months)
        return _cents(capital * rate / (1 - (1 + rate) ** -months))


def plan(
    capital: Decimal, annual_rate: Decimal, months: int, payment: Decimal | None = None
) -> Plan:
    """Schedule over at most ``months``; fewer if ``payment`` is above the usual one."""
    if payment is None:
        payment = instalment(capital, annual_rate, months)
    rows: list[Month] = []
    balance = capital
    for number in range(1, months + 1):
        if not balance:
            break
        interest = _cents(balance * annual_rate / 1200)
        principal = payment - interest
        if principal >= balance or number == months:
            principal = balance
        if principal < 0:
            raise ValueError("the instalment does not cover the interest")
        balance -= principal
        rows.append(Month(number, interest, principal, balance))
    return Plan(capital, payment, tuple(rows))


def default_fee_rate(rate_type: str, on: date) -> Decimal:
    """The legal maximum on that day; the user can lower it to the contract's."""
    if rate_type == VARIABLE and on >= VARIABLE_FEE_ENDS:
        return Decimal("0")
    return MAX_FEE[rate_type]


def compare(
    capital: Decimal,
    annual_rate: Decimal,
    months: int,
    amount: Decimal,
    fee_rate: Decimal,
    insurance: Decimal = ZERO,
) -> Comparison:
    """Repaying ``amount`` today: keep the instalment, or keep the term."""
    if not 0 < amount <= capital:
        raise ValueError("amount must be above zero and at most the capital")
    if not 0 <= fee_rate <= 100:
        raise ValueError("fee_rate must be between 0 and 100")
    current = plan(capital, annual_rate, months)
    left = capital - amount
    fee = _cents(_cents(amount * fee_rate / 100) * (1 + FEE_STAMP / 100))

    def option(new: Plan) -> Option:
        saved = current.interest - new.interest
        return Option(new, saved, saved - fee, insurance * (current.months - new.months))

    return Comparison(
        amount,
        fee,
        current,
        option(plan(left, annual_rate, months, current.instalment)),
        option(plan(left, annual_rate, months)),
    )


def progress(found: Plan, months: int) -> tuple[Decimal, Decimal, Decimal]:
    """Capital repaid, interest paid and capital still owed after ``months``."""
    done = found.schedule[:max(0, months)]
    repaid = sum((m.principal for m in done), ZERO)
    return repaid, sum((m.interest for m in done), ZERO), found.capital - repaid


def add_months(start: date, months: int) -> tuple[int, int]:
    """(month, year) that many months after ``start``."""
    year, month = divmod(start.year * 12 + start.month - 1 + months, 12)
    return month + 1, year
