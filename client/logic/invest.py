"""Value over time, renting and selling of a home in Portugal. Pure: no I/O.

Money is ``Decimal``, rounded half up to cents. Everything here is an estimate.

Official figures used (checked on 30 December 2026, see specs/009-value-and-rent):
- INE, House Price Index (IPHab): annual average change 2016-2025 and the
  year-on-year change of the 3rd quarter of 2026 (published 23 December 2026).
- INE, rent update coefficient for 2027: 1.0256 (Aviso 24199/2026/2).
- IRS Code art. 72 (rental rates and reductions) and art. 41 (deductions).
- Decree-Law 97/2026, EBF art. 45-C (10% on moderate rents).
"""

from dataclasses import dataclass
from datetime import date
from decimal import ROUND_HALF_UP, Decimal

from logic.loan import plan

ZERO = Decimal("0.00")
_CENT = Decimal("0.01")

# Annual average change of the INE House Price Index, percent.
INE_ANNUAL = {
    year: Decimal(value)
    for year, value in zip(
        range(2016, 2026),
        ("7.1", "9.2", "10.3", "9.6", "8.8", "9.4", "12.6", "8.2", "9.1", "17.6"),
    )
}
INE_LATEST = Decimal("15.2")
"""3rd quarter of 2026 against the 3rd quarter of 2025."""
INE_AVERAGE = (sum(INE_ANNUAL.values()) / len(INE_ANNUAL)).quantize(
    Decimal("0.1"), rounding=ROUND_HALF_UP
)
ECB_TARGET = Decimal("2")

# Default scenarios. Cautious on purpose: compounding a recent average over many
# years gives values nobody should plan with.
DEFAULT_LOW = ZERO
"""Prices stop."""
DEFAULT_BASE = ECB_TARGET
"""Prices follow the European Central Bank inflation target."""
DEFAULT_HIGH = INE_AVERAGE
"""The past ten years repeat."""

RENT_UPDATE_2027 = Decimal("2.56")
"""Highest yearly update of a running contract in 2027, percent."""

MODERATE_RENT = Decimal("2300")
"""Monthly limit of the 10% rate: 2.5 times the 2026 minimum wage."""

# Contract type to IRS autonomous rate, percent.
CONTRACT_RATES = {
    "standard": Decimal("25"),
    "years5": Decimal("15"),
    "years10": Decimal("10"),
    "years20": Decimal("5"),
    "moderate": Decimal("10"),
}


@dataclass(frozen=True)
class Rental:
    """The renting scenario the user typed, with the assumptions."""

    purchase_date: date | None = None
    rent: Decimal = ZERO
    empty_months: Decimal = ZERO
    """Months a year without a tenant."""
    rent_growth: Decimal = ZERO
    condominium: Decimal = ZERO
    """A month. The next three are a year."""
    imi: Decimal = ZERO
    insurance: Decimal = ZERO
    maintenance: Decimal = ZERO
    management_rate: Decimal = ZERO
    """Percent of the rent received."""
    contract: str = "standard"
    tax_rate: Decimal = CONTRACT_RATES["standard"]
    appreciation_low: Decimal = DEFAULT_LOW
    appreciation_base: Decimal = DEFAULT_BASE
    appreciation_high: Decimal = DEFAULT_HIGH
    years: int = 10
    sale_tax_rate: Decimal = Decimal("35")
    """The owner's marginal IRS rate, applied to half of the gain."""
    other_return: Decimal = Decimal("2")
    """What the money from a sale would earn a year elsewhere."""


@dataclass(frozen=True)
class Flows:
    """One year of renting."""

    rent: Decimal
    condominium: Decimal
    imi: Decimal
    insurance: Decimal
    maintenance: Decimal
    management: Decimal
    tax: Decimal
    loan: Decimal = ZERO

    @property
    def costs(self) -> Decimal:
        """Running costs, without tax and loan."""
        return (self.condominium + self.imi + self.insurance + self.maintenance
                + self.management)

    @property
    def operating(self) -> Decimal:
        """Profit after tax, before the loan."""
        return self.rent - self.costs - self.tax

    @property
    def cash(self) -> Decimal:
        return self.operating - self.loan


@dataclass(frozen=True)
class Year:
    number: int
    flows: Flows
    cumulative: Decimal
    """Cash flow added up to the end of this year."""
    balance: Decimal
    """Loan capital owed at the end of this year."""


@dataclass(frozen=True)
class Choice:
    """Wealth after the same number of years, for one appreciation rate."""

    sell_now: Decimal
    rent_then_sell: Decimal

    @property
    def difference(self) -> Decimal:
        """Above zero: renting comes out ahead."""
        return self.rent_then_sell - self.sell_now


def cents(value: Decimal) -> Decimal:
    return value.quantize(_CENT, rounding=ROUND_HALF_UP)


def _growth(rate: Decimal, years) -> Decimal:
    return (1 + rate / 100) ** years


def _rate_of(year: int) -> Decimal:
    if year in INE_ANNUAL:
        return INE_ANNUAL[year]
    return INE_LATEST if year > max(INE_ANNUAL) else INE_AVERAGE


def index_factor(start: date, end: date) -> Decimal:
    """How much prices moved between two days, following the INE yearly figures."""
    factor = Decimal(1)
    for year in range(start.year, end.year + 1):
        first, after = date(year, 1, 1), date(year + 1, 1, 1)
        days = (min(end, after) - max(start, first)).days
        if days > 0:
            factor *= _growth(_rate_of(year), Decimal(days) / (after - first).days)
    return factor


def history(
    price: Decimal, bought: date, today: date, value_now: Decimal | None = None
) -> list[tuple[Decimal, Decimal]]:
    """(years from today, value), from the purchase to today, about one a year.

    With ``value_now`` the path is a steady rate from the price to that value;
    without it, the INE index is applied to the price.
    """
    days = (today - bought).days
    if days <= 0:
        return [(Decimal(0), value_now or price)]
    steps = max(1, round(days / 365.25))
    points = []
    for step in range(steps + 1):
        when = date.fromordinal(bought.toordinal() + days * step // steps)
        if value_now:
            value = price * (value_now / price) ** (Decimal((when - bought).days) / days)
        else:
            value = price * index_factor(bought, when)
        points.append((Decimal((when - today).days) / Decimal("365.25"), cents(value)))
    return points


def projection(value: Decimal, rate: Decimal, years: int) -> list[Decimal]:
    """Value today and at the end of each year."""
    return [cents(value * _growth(rate, n)) for n in range(years + 1)]


def flows(rental: Rental, year: int = 1, loan: Decimal = ZERO) -> Flows:
    """Year 1 is the first year of renting. ``loan`` is what is paid to the bank."""
    monthly = rental.rent * _growth(rental.rent_growth, year - 1)
    rent = cents(monthly * (12 - rental.empty_months))
    condominium = cents(rental.condominium * 12)
    management = cents(rent * rental.management_rate / 100)
    deductible = condominium + rental.imi + rental.insurance + rental.maintenance + management
    # A loss pays no tax; carrying it forward is not modelled.
    tax = cents(max(rent - deductible, ZERO) * rental.tax_rate / 100)
    return Flows(rent, condominium, rental.imi, rental.insurance, rental.maintenance,
                 management, tax, loan)


def loan_years(loan, years: int) -> list[tuple[Decimal, Decimal]]:
    """(paid during the year, capital owed at its end) at today's rate.

    ``loan`` has capital, annual_rate, months and insurance, or is None.
    """
    if loan is None or not loan.capital:
        return [(ZERO, ZERO)] * years
    schedule = plan(loan.capital, loan.annual_rate, loan.months).schedule
    found, balance = [], loan.capital
    for n in range(years):
        months = schedule[12 * n:12 * n + 12]
        if months:
            balance = months[-1].balance
        paid = sum((m.payment + loan.insurance for m in months), ZERO)
        found.append((paid, balance))
    return found


def rental_years(rental: Rental, loan=None) -> list[Year]:
    total, found = ZERO, []
    for number, (paid, balance) in enumerate(loan_years(loan, rental.years), 1):
        year = flows(rental, number, paid)
        total += year.cash
        found.append(Year(number, year, total, balance))
    return found


def sale_costs(
    sale: Decimal, fee_rate: Decimal, price: Decimal, costs: Decimal, works: Decimal,
    tax_rate: Decimal, coefficient: Decimal = Decimal(1), reinvested: Decimal = ZERO,
    loan_repaid: Decimal = ZERO,
) -> tuple[Decimal, Decimal]:
    """(agency fee, IRS on the gain). Half of the gain is taxed.

    ``fee_rate`` includes VAT. ``coefficient`` is the official inflation
    coefficient on the price paid, which applies after 24 months of ownership.
    ``works`` counts invoiced works of the last 12 years. ``reinvested`` is what
    goes into another permanent home: the gain is excluded in proportion to the
    sale value left after ``loan_repaid``.
    """
    fee = cents(sale * fee_rate / 100)
    gain = max(sale - fee - cents(price * coefficient) - costs - works, ZERO)
    free = sale - loan_repaid
    if reinvested > 0 and free > 0:
        gain = gain * (1 - min(reinvested / free, Decimal(1)))
    return fee, cents(gain / 2 * tax_rate / 100)


def net_sale(sale, fee_rate, price, costs, works, tax_rate, coefficient=Decimal(1),
             reinvested=ZERO, loan_repaid=ZERO) -> Decimal:
    """What is left of a sale after the fee and the tax, before the loan."""
    fee, tax = sale_costs(sale, fee_rate, price, costs, works, tax_rate, coefficient,
                          reinvested, loan_repaid)
    return sale - fee - tax


def updated_rent(rent: Decimal, rate: Decimal = RENT_UPDATE_2027) -> Decimal:
    return cents(rent * (1 + rate / 100))


def todays_money(value: Decimal, inflation: Decimal, years: int) -> Decimal:
    """What a future amount is worth in today's prices."""
    return cents(value / _growth(inflation, years))


def choose(
    rental: Rental, years: list[Year], values: list[Decimal], capital: Decimal,
    fee_rate: Decimal, price: Decimal, costs: Decimal, works: Decimal,
) -> list[Choice]:
    """Sell today against rent and sell after each year. ``values[0]`` is today."""

    def net(sale):
        return net_sale(sale, fee_rate, price, costs, works, rental.sale_tax_rate)

    today = net(values[0]) - capital
    found = []
    for year in years:
        # Only money left over after the loan can earn something elsewhere.
        kept = cents(today * _growth(rental.other_return, year.number)) if today > 0 else today
        found.append(Choice(kept, year.cumulative + net(values[year.number]) - year.balance))
    return found


def yields(rental: Rental, value: Decimal) -> tuple[Decimal, Decimal] | None:
    """(gross, net after costs and IRS) a year, percent of the value today."""
    if not value:
        return None
    first = flows(rental)
    return (cents(rental.rent * 12 * 100 / value), cents(first.operating * 100 / value))


def payback(invested: Decimal, operating: Decimal) -> Decimal | None:
    """Years of after-tax profit (before the loan) to earn back what was put in."""
    if invested <= 0 or operating <= 0:
        return None
    return (invested / operating).quantize(Decimal("0.1"), rounding=ROUND_HALF_UP)
