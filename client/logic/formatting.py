"""How money, rates and dates are written, and how typed amounts are read."""

import re
from datetime import date, datetime, timedelta
from decimal import Decimal

from i18n import language, tr

_PLAIN = re.compile(r"\d+([.,]\d{1,2})?")
_GROUPED_COMMA = re.compile(r"\d{1,3}(,\d{3})+(\.\d{1,2})?")
_GROUPED_DOT = re.compile(r"\d{1,3}(\.\d{3})+,\d{1,2}")


# Portuguese is written as in Portugal (1 234,56 €); every other language as in English.
# The spaces do not break, so an amount is never split over two lines.


def number(value, decimals: int = 2, signed: bool = False) -> str:
    text = f"{value:{'+' if signed else ''},.{decimals}f}"
    if language() == "pt":
        text = text.translate(str.maketrans(",.", "\u00a0,"))
    return text


def plain(value) -> object:
    """A number for a CSV file: no grouping, and the decimal mark of the language."""
    return str(value).replace(".", ",") if language() == "pt" else value


def figure(value, spec: str = "g") -> str:
    """A measure or percentage without grouping, such as an area or a rate."""
    return str(plain(format(value, spec)))


def money(value: Decimal) -> str:
    sign = "-" if value < 0 else ""
    return sign + euros(number(abs(value)))


def euros(amount: str) -> str:
    """An already written number with the euro sign on the right side of it."""
    return f"{amount}\u00a0€" if language() == "pt" else f"€{amount}"


def rate(value: Decimal, decimals: int = 2) -> str:
    text = number(value, decimals)
    if decimals:
        text = text.rstrip("0").rstrip("," if language() == "pt" else ".")
    return f"{text}%"


def date_text(value: date) -> str:
    return f"{value:%d/%m/%Y}"


def date_time_text(value: datetime) -> str:
    return f"{value:%d/%m/%Y %H:%M}"


def month_text(value: date | str) -> str:
    """A month, from a date or from ``YYYY-MM``."""
    if isinstance(value, str):
        year, month = value.split("-")[:2]
        return f"{month}/{year}"
    return f"{value:%m/%Y}"


def parse_day(text: str) -> date:
    """A typed date, ``31/12/2026`` or ``2026-12-31``. ValueError if it is neither."""
    text = text.strip()
    found = re.fullmatch(r"(\d{1,2})/(\d{1,2})/(\d{4})", text)
    if found:
        day_, month, year = (int(p) for p in found.groups())
        return date(year, month, day_)
    return date.fromisoformat(text)


def day(value: date, today: date | None = None) -> str:
    today = today or date.today()
    if value == today:
        return tr("Today")
    if value == today - timedelta(days=1):
        return tr("Yesterday")
    return date_text(value)


def parse_amount(text: str) -> Decimal | None:
    """Read '1234.5', '1,234.50', '12,50' or '1.234,50'. None if unclear.

    '1.234' is refused: it could be one thousand or a mistyped amount.
    A comma followed by three digits groups thousands, as in English.
    """
    text = text.strip().replace("€", "").replace("%", "").replace(" ", "").replace("\u00a0", "")
    if _GROUPED_COMMA.fullmatch(text):
        text = text.replace(",", "")
    elif _GROUPED_DOT.fullmatch(text):
        text = text.replace(".", "").replace(",", ".")
    elif _PLAIN.fullmatch(text):
        text = text.replace(",", ".")
    else:
        return None
    return Decimal(text).quantize(Decimal("0.01"))
