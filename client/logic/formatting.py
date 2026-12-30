"""How money, rates and dates are written, and how typed amounts are read."""

import re
from datetime import date, timedelta
from decimal import Decimal
from i18n import tr

_PLAIN = re.compile(r"\d+([.,]\d{1,2})?")
_GROUPED_COMMA = re.compile(r"\d{1,3}(,\d{3})+(\.\d{1,2})?")
_GROUPED_DOT = re.compile(r"\d{1,3}(\.\d{3})+,\d{1,2}")


def money(value: Decimal) -> str:
    sign = "-" if value < 0 else ""
    return f"{sign}€{abs(value):,.2f}"


def rate(value: Decimal) -> str:
    text = f"{value:.2f}".rstrip("0").rstrip(".")
    return f"{text}%"


def day(value: date, today: date | None = None) -> str:
    today = today or date.today()
    if value == today:
        return tr("Today")
    if value == today - timedelta(days=1):
        return tr("Yesterday")
    return f"{value.day} {tr(value.strftime('%b'))} {value.year}"


def parse_amount(text: str) -> Decimal | None:
    """Read '1234.5', '1,234.50', '12,50' or '1.234,50'. None if unclear.

    '1.234' is refused: it could be one thousand or a mistyped amount.
    A comma followed by three digits groups thousands, as in English.
    """
    text = text.strip().replace("€", "").replace("%", "").replace(" ", "")
    if _GROUPED_COMMA.fullmatch(text):
        text = text.replace(",", "")
    elif _GROUPED_DOT.fullmatch(text):
        text = text.replace(".", "").replace(",", ".")
    elif _PLAIN.fullmatch(text):
        text = text.replace(",", ".")
    else:
        return None
    return Decimal(text).quantize(Decimal("0.01"))
