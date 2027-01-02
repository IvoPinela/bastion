"""Investments, net worth, compound growth and bank statements pasted by the owner.

Pure, Decimal. It shows figures and never says where to put money. Nothing
connects to a bank, and long numbers are removed from what is kept.
"""

import re
from dataclasses import dataclass, replace
from datetime import date
from decimal import Decimal, InvalidOperation

from logic.budget import (
    WITHHOLDING, ZERO, Budget, Movement, Snapshot, cents,
)

INVESTMENT_KINDS = ("deposit", "ppr", "funds", "shares", "crypto", "other")
CATEGORIES = ("food", "house", "bills", "transport", "health", "leisure", "shopping", "other")
MAX_MOVEMENTS = 500
MAX_HISTORY = 120
_LONG_NUMBER = re.compile(r"(\d[ -]?){9,}")
_WORDS = {
    "food": ("continente", "pingo doce", "lidl", "auchan", "aldi", "mercadona", "intermarche",
             "minipreco", "mini preco", "supermercado", "talho", "padaria", "froiz"),
    "house": ("renda", "prestacao", "condominio", "credito habitacao", "imi", "seguro casa",
              "leroy", "ikea"),
    "bills": ("chatgpt", "openai", "claude", "anthropic", "gemini", "edp", "galp power", "endesa", "iberdrola", "goldenergy", "meo", "nos comun",
              "vodafone", "nowo", "digi", "agua", "epal", "simas"),
    "transport": ("galp", "repsol", "prio", "bp ", "cepsa", "via verde", "uber", "bolt",
                  "cp comboios", "metro", "carris", "portagem", "combustivel"),
    "health": ("ginasio", "fitness", "solinca", "farmacia", "clinica", "hospital", "dentista", "wells", "medis"),
    "leisure": ("restaurante", "cafe", "netflix", "spotify", "cinema", "glovo", "uber eats",
                "mcdonald", "hotel", "booking", "steam"),
    "shopping": ("worten", "fnac", "zara", "primark", "decathlon", "amazon", "temu", "aliexpress"),
}
_DATE = re.compile(r"\b(?:(\d{4})-(\d{2})-(\d{2})|(\d{1,2})[-/.](\d{1,2})[-/.](\d{4}))\b")
_AMOUNT = re.compile(
    r"^\s*([+-])?\s*(?:€\s*)?(\d{1,3}(?:[ .\u00a0]\d{3})*|\d+)[,.](\d{2})\s*(-)?\s*(?:€|EUR)?\s*$")


def _plain(text: str) -> str:
    return (text.lower().translate(str.maketrans("áàâãéêíóôõúç", "aaaaeeiooouc")))


def category_of(description: str) -> str:
    words = _plain(description) + " "
    # "uber eats" is a meal, not a journey.
    if "uber eats" in words:
        return "leisure"
    for category, names in _WORDS.items():
        if any(re.search(rf"(?<![a-z]){re.escape(n)}", words) for n in names):
            return category
    return "other"


def clean(description: str) -> str:
    """Without account or card numbers, and short."""
    return " ".join(_LONG_NUMBER.sub("••• ", description).split())[:60]


def _date(text: str) -> date | None:
    found = _DATE.search(text)
    if not found:
        return None
    year, month, day = (found.group(1), found.group(2), found.group(3)) if found.group(1) else (
        found.group(6), found.group(5), found.group(4))
    try:
        return date(int(year), int(month), int(day))
    except ValueError:
        return None


def _amount(text: str) -> Decimal | None:
    found = _AMOUNT.match(text)
    if not found:
        return None
    try:
        value = Decimal(re.sub(r"[ .\u00a0]", "", found.group(2)) + "." + found.group(3))
    except InvalidOperation:
        return None
    return -value if "-" in (found.group(1), found.group(4)) else value


def _cells(line: str) -> list[str]:
    for mark in ("\t", ";"):
        if mark in line:
            return [c.strip().strip('"') for c in line.split(mark)]
    # Text copied from a page: date, description, then amounts.
    parts = re.split(r"\s{2,}|\s(?=[+-]?\d[\d .]*,\d{2}(?:\s|€|-|$))", line.strip())
    return [p.strip() for p in parts]


def read_statement(text: str) -> list[Movement]:
    """The money that went out. With a debit column, that column; otherwise the
    first amount of a line, and only negative ones when the text has any."""
    debit = credit = None
    rows: list[tuple[date, str, Decimal | None, Decimal | None]] = []
    for line in text[:200_000].splitlines():
        cells = _cells(line)
        names = [_plain(c) for c in cells]
        if any(n.startswith("debito") for n in names):
            debit = next(i for i, n in enumerate(names) if n.startswith("debito"))
            credit = next((i for i, n in enumerate(names) if n.startswith("credito")), None)
            continue
        on = _date(cells[0]) if cells else None
        if on is None:
            continue
        words = [c for c in cells[1:] if c and _amount(c) is None and _date(c) is None]
        name = clean(max(words, key=len, default=""))
        if debit is not None:
            out = _amount(cells[debit]) if debit < len(cells) else None
            came = _amount(cells[credit]) if credit is not None and credit < len(cells) else None
            if out:
                rows.append((on, name, abs(out), None))
            elif came is None:
                continue
        else:
            value = next((a for a in map(_amount, cells[1:]) if a is not None), None)
            if value:
                rows.append((on, name, None, value))
    signed = any(v is not None and v < 0 for *_, v in rows)
    found = []
    for on, name, out, value in rows:
        if out is None:
            if signed and value > 0:
                continue
            out = abs(value)
        found.append(Movement(on, out, category_of(name), name))
    return found


def add_movements(budget: Budget, new: list[Movement]) -> tuple[Budget, int]:
    """Adds what is not there yet; pasting the same statement twice adds nothing.
    Two equal purchases on a day stay two. The newest are kept."""
    have: dict[tuple, int] = {}
    for m in budget.movements:
        key = (m.on, m.amount, m.description)
        have[key] = have.get(key, 0) + 1
    fresh = []
    for m in new:
        key = (m.on, m.amount, m.description)
        if have.get(key, 0):
            have[key] -= 1
        else:
            fresh.append(m)
    kept = sorted((*budget.movements, *fresh), key=lambda m: m.on, reverse=True)
    return replace(budget, movements=tuple(kept[:MAX_MOVEMENTS])), len(fresh)


def spending(budget: Budget, month: str) -> list[tuple[str, Decimal]]:
    """What went out in ``YYYY-MM``, by category, largest first."""
    totals: dict[str, Decimal] = {}
    for m in budget.movements:
        if f"{m.on:%Y-%m}" == month:
            totals[m.category] = totals.get(m.category, ZERO) + m.amount
    return sorted(totals.items(), key=lambda t: (-t[1], t[0]))


def months_with_spending(budget: Budget) -> list[str]:
    return sorted({f"{m.on:%Y-%m}" for m in budget.movements}, reverse=True)


def allocation(budget: Budget) -> list[tuple[str, Decimal]]:
    """Where the money is now: accounts, certificates and each kind of investment."""
    totals: dict[str, Decimal] = {}
    for a in budget.accounts:
        if a.balance > 0:
            totals["accounts"] = totals.get("accounts", ZERO) + a.balance
    for c in budget.certificates:
        totals["certificates"] = totals.get("certificates", ZERO) + c.amount
    for i in budget.investments:
        totals[i.kind] = totals.get(i.kind, ZERO) + i.value
    return sorted(((k, v) for k, v in totals.items() if v > 0), key=lambda t: (-t[1], t[0]))


def worth(budget: Budget) -> Decimal:
    return sum((v for _, v in allocation(budget)), ZERO)


def gain(budget: Budget) -> tuple[Decimal, Decimal, Decimal | None]:
    """Invested, worth now, and the change in percent."""
    put = sum((i.invested for i in budget.investments), ZERO)
    now = sum((i.value for i in budget.investments), ZERO)
    percent = ((now - put) / put * 100).quantize(Decimal("0.1")) if put else None
    return put, now, percent


def snapshot(budget: Budget, today: date) -> Budget:
    """Keeps this month's total, to draw how it evolves."""
    stamp = f"{today:%Y-%m}"
    total = worth(budget)
    others = tuple(s for s in budget.history if s.month != stamp)
    if not total and len(others) == len(budget.history):
        return budget
    history = sorted((*others, Snapshot(stamp, total)), key=lambda s: s.month)
    return replace(budget, history=tuple(history[-MAX_HISTORY:]))


@dataclass(frozen=True)
class Growth:
    put: Decimal
    final: Decimal
    """Before tax."""
    net: Decimal
    """After 28% on what was earned."""
    yearly: tuple[Decimal, ...]
    """Value at the end of each year, before tax."""


def grow(start: Decimal, monthly: Decimal, rate: Decimal, years: int) -> Growth:
    """Compound interest by the month at a yearly rate the owner chooses."""
    step = 1 + rate / 100 / 12
    value, marks = start, []
    for month in range(1, years * 12 + 1):
        value = value * step + monthly
        if month % 12 == 0:
            marks.append(cents(value))
    put = start + monthly * years * 12
    final = cents(value)
    earned = max(final - put, ZERO)
    return Growth(cents(put), final, cents(final - earned * WITHHOLDING / 100), tuple(marks))


# Investments by how the money is held. Facts about access, not advice.
GROUPS = (("available", ("accounts", "certificates", "deposit")), ("retirement", ("ppr",)),
          ("markets", ("funds", "shares")), ("crypto", ("crypto",)), ("rest", ("other",)))

_SUBWORDS = {
    "food": (("supermarket", ("continente", "pingo doce", "lidl", "auchan", "aldi", "mercadona",
                              "intermarche", "minipreco", "froiz", "supermercado")),
             ("butcher_bakery", ("talho", "padaria"))),
    "bills": (("energy", ("edp", "galp power", "endesa", "iberdrola", "goldenergy")),
              ("water", ("agua", "epal", "simas")),
              ("telecom", ("meo", "nos comun", "vodafone", "nowo", "digi"))),
    "transport": (("rides", ("uber", "bolt")), ("fuel", ("galp", "repsol", "prio", "bp ",
                                                         "cepsa", "combustivel")),
                  ("tolls", ("via verde", "portagem")),
                  ("public", ("cp comboios", "metro", "carris"))),
    "leisure": (("eating_out", ("uber eats", "restaurante", "cafe", "glovo", "mcdonald")),
                ("subscriptions", ("netflix", "spotify", "steam")),
                ("travel", ("hotel", "booking"))),
}


def subcategory_of(category: str, description: str) -> str:
    """A finer name inside a category, or "" when the words do not tell."""
    words = _plain(description) + " "
    for name, names in _SUBWORDS.get(category, ()):
        if any(re.search(rf"(?<![a-z]){re.escape(n)}", words) for n in names):
            return name
    return ""


def subdivisions(budget: Budget, month: str, category: str) -> list[tuple[str, Decimal]]:
    totals: dict[str, Decimal] = {}
    for m in budget.movements:
        if f"{m.on:%Y-%m}" == month and m.category == category:
            name = subcategory_of(category, m.description)
            totals[name] = totals.get(name, ZERO) + m.amount
    return sorted(totals.items(), key=lambda t: (-t[1], t[0])) if any(totals) else []


def limit_of(budget: Budget, category: str) -> Decimal | None:
    return next((x.amount for x in budget.limits if x.category == category), None)


def recurring(budget: Budget) -> list[tuple[str, Decimal]]:
    """Payments with the same name and a similar amount in two or more months:
    (name, latest amount). Supermarkets repeat but are not a subscription."""
    seen: dict[str, dict[str, Decimal]] = {}
    for m in sorted(budget.movements, key=lambda m: m.on):
        if m.description and m.category != "food":
            seen.setdefault(m.description, {})[f"{m.on:%Y-%m}"] = m.amount
    found = []
    for name, months in seen.items():
        amounts = list(months.values())
        if len(amounts) >= 2 and max(amounts) <= min(amounts) * Decimal("1.2"):
            found.append((name, amounts[-1]))
    return sorted(found, key=lambda t: (-t[1], t[0]))


def add_expense(budget: Budget, on: date, amount: Decimal, description: str,
                category: str = "") -> Budget:
    """One payment typed by hand; without a category the words decide."""
    name = clean(description)
    new = Movement(on, amount, category or category_of(name), name)
    rows = sorted((new, *budget.movements), key=lambda m: m.on, reverse=True)
    return replace(budget, movements=tuple(rows[:MAX_MOVEMENTS]))


# Bills and subscriptions the owner can give a monthly allowance, found by name.
BILLS = (
    ("electricity", ("edp", "endesa", "iberdrola", "goldenergy", "eletricidade", "luz ")),
    ("water", ("agua", "epal", "simas")),
    ("gas", ("galp gas", "gas natural", "lisboagas")),
    ("internet", ("meo", "nos comun", "vodafone", "nowo", "digi", "internet")),
    ("gym", ("ginasio", "fitness", "gym", "holmes place", "solinca")),
    ("netflix", ("netflix",)),
    ("spotify", ("spotify",)),
    ("ai", ("chatgpt", "openai", "claude", "anthropic", "gemini", "copilot", "plano ai")),
)


def bill_of(description: str) -> str:
    words = _plain(description) + " "
    for key, names in BILLS:
        if any(re.search(rf"(?<![a-z]){re.escape(n)}", words) for n in names):
            return key
    return ""


def bill_spent(budget: Budget, month: str, key: str) -> Decimal:
    return sum((m.amount for m in budget.movements
                if f"{m.on:%Y-%m}" == month and bill_of(m.description) == key), ZERO)
