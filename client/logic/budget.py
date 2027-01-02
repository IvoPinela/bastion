"""A personal budget: pockets, savings certificates, simulations and dates.

Pure, Decimal. Everything is typed by the owner; nothing comes from a bank, and
no rate of a savings product is built in. Results are estimates.
"""

import calendar
import re
from dataclasses import dataclass, replace
from datetime import date, timedelta
from decimal import ROUND_CEILING, ROUND_HALF_UP, Decimal

from logic.loan import compare, default_fee_rate, instalment

ZERO = Decimal("0.00")
_CENT = Decimal("0.01")
WITHHOLDING = Decimal("28")
"""Percent of IRS kept from the interest of savings certificates."""
ACCOUNT_KINDS = ("main", "savings", "meal", "flex")
CERTIFICATE_KINDS = ("aforro", "tesouro")
MEAL_MODES = ("card", "cash")
# Days a certificate cannot be cashed in. The Treasury figure is a cautious guess.
_LOCKED = {"aforro": 90, "tesouro": 365}
WARN_DAYS = 7
MAX_ITEMS = 100
# Nine digits in a row, spaces or dashes apart, look like an account or card number.
_NUMBER = re.compile(r"(\d[ -]?){9,}")


def cents(value: Decimal) -> Decimal:
    return value.quantize(_CENT, rounding=ROUND_HALF_UP)


def looks_like_number(text: str) -> bool:
    return bool(_NUMBER.search(text))


@dataclass(frozen=True)
class Account:
    kind: str
    balance: Decimal


@dataclass(frozen=True)
class Certificate:
    kind: str
    series: str
    amount: Decimal
    bought: date
    rate: Decimal
    """Gross annual percentage, typed by the owner."""


@dataclass(frozen=True)
class Due:
    name: str
    amount: Decimal
    day: int
    month: int = 0
    """1 to 12 for once a year, 0 for every month."""


@dataclass(frozen=True)
class Investment:
    kind: str
    name: str
    invested: Decimal
    value: Decimal
    """What it is worth now, as the owner last saw it."""
    updated: date


@dataclass(frozen=True)
class Movement:
    """Money that went out."""

    on: date
    amount: Decimal
    category: str
    description: str = ""


@dataclass(frozen=True)
class Snapshot:
    month: str
    total: Decimal


@dataclass(frozen=True)
class Limit:
    """The most the owner wants to spend a month on a category."""

    category: str
    amount: Decimal


@dataclass(frozen=True)
class Budget:
    salary: Decimal = ZERO
    """Net, a month."""
    holiday: Decimal = ZERO
    holiday_month: int = 6
    christmas: Decimal = ZERO
    christmas_month: int = 11
    meal_day: Decimal = ZERO
    meal_days: int = 22
    meal_mode: str = "card"
    flex: Decimal = ZERO
    food: Decimal = ZERO
    flex_spending: Decimal = ZERO
    """A month, on things the flex benefits may pay."""
    other: Decimal = ZERO
    """Other fixed expenses a month."""
    save_rate: int = 20
    """Percent of what is left after expenses that goes to savings."""
    confirmed: str = ""
    """``YYYY-MM`` of the last salary whose split was confirmed."""
    accounts: tuple[Account, ...] = ()
    certificates: tuple[Certificate, ...] = ()
    payments: tuple[Due, ...] = ()
    investments: tuple[Investment, ...] = ()
    movements: tuple[Movement, ...] = ()
    history: tuple[Snapshot, ...] = ()
    limits: tuple[Limit, ...] = ()
    version: int = 0
    """The saved version these figures came from; 0 when nothing was saved yet.
    A save is refused when the saved one has moved on."""


@dataclass(frozen=True)
class Housing:
    """Monthly cost of the home, from the figures of the house."""

    loan: Decimal = ZERO
    condominium: Decimal = ZERO
    insurance: Decimal = ZERO
    imi: Decimal = ZERO
    other: Decimal = ZERO

    @property
    def total(self) -> Decimal:
        return self.loan + self.condominium + self.insurance + self.imi + self.other


@dataclass(frozen=True)
class MonthPlan:
    salary: Decimal
    subsidy: Decimal
    meal_card: Decimal
    meal_cash: Decimal
    flex: Decimal
    housing: Decimal
    food_from_money: Decimal
    flex_from_money: Decimal
    other: Decimal
    card_left: Decimal
    flex_left: Decimal

    @property
    def money_in(self) -> Decimal:
        return self.salary + self.subsidy + self.meal_cash

    @property
    def money_out(self) -> Decimal:
        return self.housing + self.food_from_money + self.flex_from_money + self.other

    @property
    def left(self) -> Decimal:
        return self.money_in - self.money_out


def month_plan(budget: Budget, housing: Housing, month: int) -> MonthPlan:
    """A month with its pockets: card money pays only food, flex only its own things."""
    meal = cents(budget.meal_day * budget.meal_days)
    card = meal if budget.meal_mode == "card" else ZERO
    subsidy = ((budget.holiday if month == budget.holiday_month else ZERO)
               + (budget.christmas if month == budget.christmas_month else ZERO))
    return MonthPlan(
        salary=budget.salary, subsidy=subsidy, meal_card=card, meal_cash=meal - card,
        flex=budget.flex, housing=housing.total,
        food_from_money=max(budget.food - card, ZERO),
        flex_from_money=max(budget.flex_spending - budget.flex, ZERO),
        other=budget.other,
        card_left=max(card - budget.food, ZERO),
        flex_left=max(budget.flex - budget.flex_spending, ZERO),
    )


def average_left(budget: Budget, housing: Housing) -> Decimal:
    """What a month leaves, with both subsidies spread over the year."""
    usual = month_plan(budget, housing, 0).left
    return cents(usual + (budget.holiday + budget.christmas) / 12)


@dataclass(frozen=True)
class Split:
    savings: Decimal
    free: Decimal
    meal_card: Decimal
    flex: Decimal


def propose_split(plan: MonthPlan, save_rate: int) -> Split:
    """Expenses first, then ``save_rate`` percent of the rest to savings."""
    rest = max(plan.left, ZERO)
    savings = cents(rest * save_rate / 100)
    return Split(savings, rest - savings, plan.meal_card, plan.flex)


def balance_of(budget: Budget, kind: str) -> Decimal:
    return sum((a.balance for a in budget.accounts if a.kind == kind), ZERO)


def with_balance(budget: Budget, kind: str, balance: Decimal) -> Budget:
    others = tuple(a for a in budget.accounts if a.kind != kind)
    return replace(budget, accounts=(*others, Account(kind, balance)))


def confirm(budget: Budget, plan: MonthPlan, split: Split, on: date) -> Budget:
    """Salary arrived: add each pocket to its account, once a month.

    The main account keeps the money for the expenses and the free amount.
    """
    stamp = f"{on:%Y-%m}"
    if budget.confirmed == stamp:
        return budget
    for kind, amount in (
        ("main", plan.money_in - split.savings), ("savings", split.savings),
        ("meal", split.meal_card), ("flex", split.flex),
    ):
        if amount:
            budget = with_balance(budget, kind, balance_of(budget, kind) + amount)
    return replace(budget, confirmed=stamp)


def net_interest(certificate: Certificate) -> Decimal:
    """A year of interest after the tax, at the typed rate."""
    return cents(certificate.amount * certificate.rate / 100 * (1 - WITHHOLDING / 100))


def emergency_money(budget: Budget, today: date) -> Decimal:
    """Money that can be used now; meal and flex pockets do not count."""
    cash = balance_of(budget, "main") + balance_of(budget, "savings")
    return cash + sum(
        (c.amount for c in budget.certificates if (today - c.bought).days >= _LOCKED[c.kind]),
        ZERO)


def monthly_needs(budget: Budget, housing: Housing) -> Decimal:
    return housing.total + budget.food + budget.other


def months_covered(money: Decimal, needs: Decimal) -> Decimal | None:
    return (money / needs).quantize(Decimal("0.1")) if needs > 0 else None


def months_to_goal(goal: Decimal, saved: Decimal, monthly: Decimal) -> int | None:
    if goal <= saved:
        return 0
    if monthly <= 0:
        return None
    return int(((goal - saved) / monthly).to_integral_value(rounding=ROUND_CEILING))


def euribor_up(capital: Decimal, rate: Decimal, months: int, points: Decimal) -> Decimal:
    """How much more the instalment costs a month."""
    return (instalment(capital, max(rate + points, ZERO), months)
            - instalment(capital, rate, months))


def room_rent(rent: Decimal, tax_rate: Decimal, extra: Decimal) -> Decimal:
    """A month of renting a room: rent less tax and less the extra costs."""
    return cents(rent * (1 - tax_rate / 100) - extra)


@dataclass(frozen=True)
class Choice:
    months: int
    amortise: Decimal
    """Loan interest saved, less the bank's fee."""
    save: Decimal
    """Interest earned after tax by keeping the money saved."""


def amortise_or_save(capital: Decimal, rate: Decimal, months: int, rate_type: str,
                     amount: Decimal, savings_rate: Decimal, on: date) -> Choice:
    """Repaying ``amount`` (same instalment, shorter loan) against saving it
    for the same time. ``amount`` must be above zero and at most ``capital``."""
    found = compare(capital, rate, months, amount, default_fee_rate(rate_type, on))
    quarter = savings_rate * (1 - WITHHOLDING / 100) / 400
    quarters = found.current.months // 3
    return Choice(found.current.months, found.shorter_term.net_saving,
                  cents(amount * ((1 + quarter) ** quarters - 1)))


@dataclass(frozen=True)
class Upcoming:
    on: date
    name: str
    amount: Decimal
    soon: bool


def upcoming(payments: tuple[Due, ...], today: date, days: int = 60) -> list[Upcoming]:
    """Payments from today, soonest first. Day 31 of a short month is its last day."""
    end = today + timedelta(days=days)
    found = []
    year, month = today.year, today.month
    while date(year, month, 1) <= end:
        for due in payments:
            if due.month not in (0, month):
                continue
            on = date(year, month, min(due.day, calendar.monthrange(year, month)[1]))
            if today <= on <= end:
                found.append(Upcoming(on, due.name, due.amount,
                                      (on - today).days <= WARN_DAYS))
        year, month = (year + 1, 1) if month == 12 else (year, month + 1)
    return sorted(found, key=lambda u: (u.on, u.name))


def check(budget: Budget) -> bool:
    """Whether the figures are within bounds and hold no account numbers."""
    amounts = (budget.salary, budget.holiday, budget.christmas, budget.meal_day,
               budget.flex, budget.food, budget.flex_spending, budget.other)
    top = Decimal("1000000000")
    return (
        all(0 <= a < top for a in amounts)
        and 1 <= budget.holiday_month <= 12 and 1 <= budget.christmas_month <= 12
        and 0 <= budget.meal_days <= 31 and budget.meal_mode in MEAL_MODES
        and 0 <= budget.save_rate <= 100
        and max(len(budget.accounts), len(budget.certificates),
                len(budget.payments), len(budget.investments)) <= MAX_ITEMS
        and len(budget.limits) <= 20 and all(0 < x.amount < top for x in budget.limits)
        and len(budget.movements) <= 500 and len(budget.history) <= 120
        and all(0 < len(i.name) <= 60 and not looks_like_number(i.name)
                and 0 <= i.invested < top and 0 <= i.value < top for i in budget.investments)
        and all(0 < m.amount < top and len(m.description) <= 60
                and not looks_like_number(m.description) for m in budget.movements)
        and all(a.kind in ACCOUNT_KINDS and -top < a.balance < top for a in budget.accounts)
        and all(c.kind in CERTIFICATE_KINDS and len(c.series) <= 20
                and not looks_like_number(c.series)
                and 0 < c.amount < top and 0 <= c.rate <= 100 for c in budget.certificates)
        and all(0 < len(p.name) <= 60 and not looks_like_number(p.name)
                and 0 <= p.amount < top and 1 <= p.day <= 31 and 0 <= p.month <= 12
                for p in budget.payments)
    )
