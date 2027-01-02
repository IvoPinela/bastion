"""Deadlines of a house and the yearly summary for the income tax.

Pure. The backend keeps a copy of this file.
"""

import calendar
import csv
import io
from dataclasses import dataclass
from datetime import date, timedelta
from decimal import Decimal
from uuid import UUID

from i18n import tr
from logic.formatting import date_text, plain

ZERO = Decimal("0.00")
TIMES_A_YEAR = {"monthly": 12, "quarterly": 4, "yearly": 1}
# Fixed costs that usually count against rental income. Confirm with an accountant.
DEDUCTIBLE = {"condominium": "Condominium", "property_tax": "Property tax (IMI)",
              "home_insurance": "Home insurance"}
INSURANCES = ("home_insurance", "life_insurance")
REPEATS = {0: "Once", 1: "Every month", 3: "Every 3 months", 6: "Every 6 months",
           12: "Every year"}


@dataclass(frozen=True)
class Reminder:
    id: UUID | None
    title: str
    due: date
    every_months: int = 0


@dataclass(frozen=True)
class Alert:
    kind: str
    """rent, contract_end, anniversary, certificate, imi, insurance or reminder."""
    due: date
    subject: str = ""
    amount: Decimal = ZERO
    reminder_id: UUID | None = None


def add_months(day: date, months: int) -> date:
    year, month = divmod(day.year * 12 + day.month - 1 + months, 12)
    return date(year, month + 1, min(day.day, calendar.monthrange(year, month + 1)[1]))


def yearly(costs, kind: str) -> Decimal:
    return sum((c.amount * TIMES_A_YEAR[c.frequency] for c in costs if c.kind == kind), ZERO)


def imi_dates(total: Decimal, year: int) -> list[tuple[date, Decimal]]:
    """The property tax is paid in one, two or three parts, depending on its size."""
    months = (5,) if total <= 100 else (5, 11) if total <= 500 else (5, 8, 11)
    part = (total / len(months)).quantize(Decimal("0.01"))
    return [(date(year, m, calendar.monthrange(year, m)[1]), part) for m in months]


def alerts(today: date, tenants=(), events=(), energy_year: int = 0, costs=(),
           reminders=()) -> list[Alert]:
    found: list[Alert] = []
    for t in tenants:
        if t.start > today or (t.end and t.end < today):
            continue
        paid = [e.happened for e in events if e.tenant_id == t.id and e.kind == "payment"]
        # Only for owners who write payments down, or every month would be "late".
        if (paid and t.rent and today.day > 8
                and not any((d.year, d.month) == (today.year, today.month) for d in paid)):
            found.append(Alert("rent", today.replace(day=8), t.name, t.rent))
        if t.end:
            if (t.end - today).days <= 120:
                found.append(Alert("contract_end", t.end, t.name))
            continue
        next_year = add_months(t.start, 12 * max(today.year - t.start.year, 1))
        if next_year < today:
            next_year = add_months(t.start, 12 * (today.year - t.start.year + 1))
        if (next_year - today).days <= 60:
            found.append(Alert("anniversary", next_year, t.name, t.rent))
    if energy_year:
        ends = date(energy_year + 10, 12, 31)
        if (ends - today).days <= 180:
            found.append(Alert("certificate", ends))
    total = yearly(costs, "property_tax")
    if total:
        parts = imi_dates(total, today.year) + imi_dates(total, today.year + 1)
        due, part = next((d, p) for d, p in parts if d >= today)
        if (due - today).days <= 45:
            found.append(Alert("imi", due, "", part))
    for c in costs:
        ends = getattr(c, "ends_on", None)
        # Told ahead, and for a month after in case it was not renewed.
        if c.kind in INSURANCES and ends and -30 <= (ends - today).days <= 60:
            found.append(Alert("insurance", ends, c.note))
    found += [Alert("reminder", r.due, r.title, ZERO, r.id) for r in reminders
              if (r.due - today).days <= 60]
    return sorted(found, key=lambda a: (a.due, a.kind, a.subject))


def done(reminder: Reminder) -> Reminder | None:
    """The next occurrence, or None when the reminder was only for once."""
    if not reminder.every_months:
        return None
    return Reminder(reminder.id, reminder.title,
                    add_months(reminder.due, reminder.every_months), reminder.every_months)


@dataclass(frozen=True)
class TaxRow:
    group: str
    """income, expense or check (the owner decides whether it counts)."""
    day: date | None
    text: str
    amount: Decimal
    estimated: bool = False


def _months(start: date, end: date) -> int:
    days = (end - start).days + 1
    return max(min(round(days / 30.44), 12), 0)


def tax_rows(year: int, today: date, tenants=(), events=(), costs=(),
             expenses=()) -> list[TaxRow]:
    """``expenses`` is (day, supplier, total) for works and purchases."""
    rows: list[TaxRow] = []
    first, last = date(year, 1, 1), min(date(year, 12, 31), today)
    rented = 0
    for t in sorted(tenants, key=lambda t: t.start):
        start, end = max(t.start, first), min(t.end or last, last)
        if start > end:
            continue
        rented = max(rented, _months(start, end))
        payments = [e for e in events if e.tenant_id == t.id and e.kind == "payment"
                    and e.happened.year == year]
        if payments:
            rows += [TaxRow("income", e.happened, t.name, e.amount) for e in sorted(
                payments, key=lambda e: e.happened)]
        elif t.rent:
            rows.append(TaxRow("income", None, t.name, t.rent * _months(start, end), True))
        rows += [TaxRow("expense", e.happened, e.item or e.detail or "Repair", e.amount)
                 for e in events if e.tenant_id == t.id and e.kind == "repair"
                 and e.paid_by in ("owner", "deposit") and e.happened.year == year and e.amount]
    if rented:
        for kind, label in DEDUCTIBLE.items():
            amount = (yearly(costs, kind) * rented / 12).quantize(Decimal("0.01"))
            if amount:
                rows.append(TaxRow("expense", None, label, amount, True))
    rows += [TaxRow("check", day, supplier, total) for day, supplier, total in sorted(expenses)
             if day.year == year]
    return rows


def totals(rows: list[TaxRow]) -> dict[str, Decimal]:
    return {g: sum((r.amount for r in rows if r.group == g), ZERO)
            for g in ("income", "expense", "check")}


GROUPS = {"income": "Rent received", "expense": "Expense", "check": "Works to check"}


def tax_csv(house: str, year: int, rows: list[TaxRow]) -> bytes:
    out = io.StringIO()
    writer = csv.writer(out, delimiter=";", lineterminator="\r\n")
    writer.writerow([tr(h) for h in ("House", "Year", "Type", "Date", "Description", "Amount",
                                     "Estimated")])
    for r in rows:
        text = "'" + r.text if r.text.startswith(("=", "+", "-", "@")) else r.text
        name = "'" + house if house.startswith(("=", "+", "-", "@")) else house
        writer.writerow([name, year, tr(GROUPS[r.group]),
                         date_text(r.day) if r.day else "", text, plain(r.amount),
                         tr("Yes") if r.estimated else ""])
    return out.getvalue().encode("utf-8-sig")
