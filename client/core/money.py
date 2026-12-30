"""Exact money arithmetic. Amounts are euros held in Decimal, never float."""

from decimal import ROUND_HALF_UP, Decimal

CENT = Decimal("0.01")
MAX_AMOUNT = Decimal("9999999999.99")  # numeric(12,2)
MAX_RATE = Decimal("999.99")  # numeric(5,2)


def _check(value: Decimal, name: str, maximum: Decimal) -> None:
    if not isinstance(value, Decimal):
        raise TypeError(f"{name} must be a Decimal, got {type(value).__name__}")
    if not value.is_finite() or not 0 <= value <= maximum:
        raise ValueError(f"{name} must be between 0 and {maximum}")
    if value != value.quantize(CENT):
        raise ValueError(f"{name} must have at most 2 decimal places")


def compute_vat(net_amount: Decimal, vat_rate: Decimal) -> Decimal:
    """VAT of a line, from a percentage rate, rounded half up to cents."""
    _check(net_amount, "net_amount", MAX_AMOUNT)
    _check(vat_rate, "vat_rate", MAX_RATE)
    return (net_amount * vat_rate / 100).quantize(CENT, rounding=ROUND_HALF_UP)


def resolve_vat(
    net_amount: Decimal, vat_rate: Decimal, override: Decimal | None = None
) -> Decimal:
    """VAT to store for a line: the invoice's figure if given, else computed."""
    computed = compute_vat(net_amount, vat_rate)
    if net_amount == 0:
        raise ValueError("net_amount must be greater than 0")
    vat = computed if override is None else override
    _check(vat, "vat_amount", MAX_AMOUNT)
    return vat.quantize(CENT)
