"""What a house cost, what is still owed and what it might be worth. Pure: no I/O.

Money is ``Decimal``. Zero means "not set". Results are estimates: taxes on the
sale (capital gains) are not included.
"""

from collections.abc import Iterable
from dataclasses import dataclass
from decimal import ROUND_HALF_UP, Decimal
from statistics import median

ZERO = Decimal("0.00")
_CENT = Decimal("0.01")

YOUR_ESTIMATE = "your estimate"
SOLD = "sold comparable houses"
REFERENCE = "reference price per m²"
ASKING = "asking prices of comparable houses"


def _round(value: Decimal) -> Decimal:
    return value.quantize(_CENT, rounding=ROUND_HALF_UP)


@dataclass(frozen=True)
class Finance:
    purchase_price: Decimal = ZERO
    purchase_costs: Decimal = ZERO
    area_m2: Decimal = ZERO
    reference_price_m2: Decimal = ZERO
    estimated_value: Decimal = ZERO
    sale_fee_rate: Decimal = ZERO


@dataclass(frozen=True)
class Valuation:
    paid: Decimal
    remaining: Decimal
    invested: Decimal
    """Purchase price, purchase costs and works."""
    price_m2: Decimal | None
    value: Decimal | None
    source: str | None
    appreciation: Decimal | None
    sale_fee: Decimal | None
    profit: Decimal | None


def valuate(
    finance: Finance,
    payments: Iterable[Decimal],
    comparables: Iterable[tuple[Decimal, Decimal, bool]],
    works: Decimal = ZERO,
) -> Valuation:
    """``comparables`` are (price, area in m², sold).

    The value is, in this order: your own figure; area times the median price per
    m² of sold houses; area times the reference price; area times the median of
    asking prices.
    """
    paid = sum(payments, ZERO)
    per_m2 = [(price / area, sold) for price, area, sold in comparables if area > 0]
    sold = [p for p, was_sold in per_m2 if was_sold]
    asking = [p for p, was_sold in per_m2 if not was_sold]

    price_m2 = source = value = None
    if finance.estimated_value:
        value, source = finance.estimated_value, YOUR_ESTIMATE
    elif finance.area_m2:
        for found, name in (
            (median(sold) if sold else None, SOLD),
            (finance.reference_price_m2 or None, REFERENCE),
            (median(asking) if asking else None, ASKING),
        ):
            if found:
                price_m2, source = _round(found), name
                value = _round(found * finance.area_m2)
                break

    invested = finance.purchase_price + finance.purchase_costs + works
    appreciation = sale_fee = profit = None
    if value is not None:
        sale_fee = _round(value * finance.sale_fee_rate / 100)
        if finance.purchase_price:
            appreciation = value - finance.purchase_price
            profit = value - sale_fee - invested
    return Valuation(
        paid=paid,
        remaining=max(finance.purchase_price - paid, ZERO),
        invested=invested,
        price_m2=price_m2,
        value=value,
        source=source,
        appreciation=appreciation,
        sale_fee=sale_fee,
        profit=profit,
    )
