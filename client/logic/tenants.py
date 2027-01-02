"""Tenants of a house: time stayed, profit or loss, timeline and tidy folders.

Pure. The backend keeps a copy of this file.
"""

import csv
import io
import re
import zipfile
from collections.abc import Callable
from dataclasses import dataclass
from datetime import date, timedelta
from decimal import Decimal
from uuid import UUID

ZERO = Decimal("0.00")
PHASES = {"before": "Before renting", "after": "After renting",
          "deposit": "Deposit proof", "contract": "Contract",
          "other": "Other documents"}
# Folder names on the drive, in Portuguese as the owner reads them there.
FOLDERS = {"before": "1 Antes", "after": "2 Depois", "deposit": "3 Caucao",
           "contract": "4 Contrato", "other": "5 Outros"}


@dataclass(frozen=True)
class Tenant:
    id: UUID | None
    name: str
    start: date
    end: date | None = None
    """None while the tenant is still there."""
    rent: Decimal = ZERO
    deposit: Decimal = ZERO
    deposit_returned: Decimal = ZERO
    monthly_costs: Decimal = ZERO
    """What the home costs the owner each month while rented."""
    unpaid_months: int = 0
    repairs: Decimal = ZERO
    note: str = ""
    phone: str = ""
    email: str = ""


# Kinds of history entries written by the owner.
KINDS = {"payment": "Rent received", "repair": "Repair", "contact": "Contact",
         "note": "Note"}
# One colour per tenant, telling them apart. None is red, which means empty.
COLOURS = ("#2E86DE", "#F39C12", "#8E44AD", "#16A085", "#C2185B", "#6D4C41", "#546E7A")


@dataclass(frozen=True)
class TenantEvent:
    id: UUID | None
    tenant_id: UUID
    happened: date
    kind: str
    amount: Decimal = ZERO
    detail: str = ""
    item: str = ""
    """What broke or had to be done."""
    place: str = ""
    cause: str = ""
    paid_by: str = "owner"
    fixed: bool = True

    @property
    def costs_owner(self) -> bool:
        # A repair paid from the deposit is still a cost: the deposit kept is income.
        return self.kind == "repair" and self.paid_by in ("owner", "deposit")


CAUSES = {"": "Not said", "wear": "Normal wear", "damage": "Damage by the tenant",
          "accident": "Accident", "building": "Problem of the building", "other": "Other cause"}
PAYERS = {"owner": "Me", "tenant": "The tenant", "deposit": "From the deposit",
          "insurance": "Insurance"}


@dataclass(frozen=True)
class Person:
    id: UUID | None
    tenant_id: UUID
    name: str
    birth_year: int = 0
    relation: str = ""
    phone: str = ""
    email: str = ""

    def age(self, today: date) -> int | None:
        return today.year - self.birth_year if self.birth_year else None


def colours(tenants: list[Tenant]) -> dict:
    """Stable by order of arrival, so a tenant keeps the colour when others come."""
    ordered = sorted(tenants, key=lambda t: (t.start, t.name))
    return {t.id: COLOURS[i % len(COLOURS)] for i, t in enumerate(ordered)}


def history(tenant: Tenant, events: list[TenantEvent]) -> list[tuple]:
    """(day, label, amount or None, detail, event or None), newest first. The arrival,
    the deposit and the departure come from the tenant's own figures."""
    rows = [(tenant.start, "Came in", tenant.rent or None, "", None)]
    if tenant.deposit:
        rows.append((tenant.start, "Deposit paid to you", tenant.deposit, "", None))
    if tenant.end:
        rows.append((tenant.end, "Left", None, "", None))
        if tenant.deposit_returned:
            rows.append((tenant.end, "Deposit you gave back", tenant.deposit_returned, "", None))
    rows += [(e.happened, KINDS[e.kind], e.amount or None,
              " · ".join(filter(None, [e.item, e.place, e.detail])), e)
             for e in events if e.tenant_id == tenant.id]
    return sorted(rows, key=lambda r: r[0], reverse=True)


@dataclass(frozen=True)
class TenantFile:
    id: UUID
    tenant_id: UUID
    phase: str
    name: str


@dataclass(frozen=True)
class Result:
    months: int
    received: Decimal
    kept: Decimal
    """Part of the deposit not given back, once the tenant left."""
    costs: Decimal

    @property
    def profit(self) -> Decimal:
        return self.received + self.kept - self.costs


def months_between(start: date, end: date) -> int:
    """Whole months, counting a last part of 15 days or more."""
    if end < start:
        return 0
    months = (end.year - start.year) * 12 + end.month - start.month
    days = end.day - start.day
    if days < 0:
        months, days = months - 1, days + 30
    return max(months + (1 if days >= 15 else 0), 0)


def result(tenant: Tenant, today: date, events: tuple = ()) -> Result:
    """Repairs written in the history count as costs, on top of the typed figure."""
    months = months_between(tenant.start, min(tenant.end or today, today))
    paid = max(months - tenant.unpaid_months, 0)
    kept = max(tenant.deposit - tenant.deposit_returned, ZERO) if tenant.end else ZERO
    return Result(months, tenant.rent * paid, kept,
                  tenant.monthly_costs * months + tenant.repairs + sum(
                      (e.amount for e in events
                       if e.costs_owner and e.tenant_id == tenant.id), ZERO))


def tenant_on(tenants: list[Tenant], day: date, today: date) -> Tenant | None:
    """Who had the home on a day. The newest one wins on a changeover day."""
    here = [t for t in tenants if t.start <= day <= (t.end or today)]
    return max(here, key=lambda t: t.start) if here else None


def gaps(tenants: list[Tenant], today: date) -> list[tuple[date, date]]:
    """First and last empty day of each break, from the first tenant until today."""
    if not tenants:
        return []
    found = []
    free = min(t.start for t in tenants)
    for t in sorted(tenants, key=lambda t: t.start):
        if t.start > free:
            found.append((free, min(t.start - timedelta(days=1), today)))
        free = max(free, (t.end or today) + timedelta(days=1))
    if free <= today:
        found.append((free, today))
    return [(a, b) for a, b in found if a <= b]


def timeline(tenants: list[Tenant], today: date) -> tuple[date, date, list]:
    """First day, last day and (tenant, left, width) as fractions of that span."""
    if not tenants:
        return today, today, []
    first = min(t.start for t in tenants)
    last = max(max(t.end or today, t.start) for t in tenants)
    days = max((last - first).days, 1)
    rows = []
    for t in sorted(tenants, key=lambda t: t.start):
        left = (t.start - first).days / days
        width = max((max(t.end or today, t.start) - t.start).days / days, 0.02)
        rows.append((t, min(left, 0.98), min(width, 1 - min(left, 0.98))))
    return first, last, rows


def safe_part(text: str) -> str:
    """One folder or file name: no separators, no dots that climb out."""
    clean = re.sub(r'[<>:"/\\|?*\x00-\x1f]+', "-", text).strip(" .-")[:60]
    return clean or "sem-nome"


def folder(house: str, tenant: Tenant, phase: str) -> list[str]:
    return [safe_part(house), "Arrendamento",
            safe_part(f"{tenant.start:%Y-%m} {safe_part(tenant.name)}"), FOLDERS[phase]]


def _text(value: str) -> str:
    # A spreadsheet must not read a name as a formula.
    return "'" + value if value.startswith(("=", "+", "-", "@")) else value


@dataclass(frozen=True)
class Style:
    """How an export writes its words, dates and amounts. The default changes nothing."""

    word: Callable = str
    day: Callable = date.isoformat
    amount: Callable = str


PLAIN = Style()


def summary_csv(tenants: list[Tenant], today: date, events: tuple = (),
                style: Style = PLAIN) -> bytes:
    out = io.StringIO()
    writer = csv.writer(out, delimiter=";", lineterminator="\r\n")
    writer.writerow([style.word(h) for h in (
        "Tenant", "Came in", "Left", "Months", "Rent", "Received", "Deposit",
        "Deposit returned", "Costs", "Profit", "Phone", "Email")])
    for t in sorted(tenants, key=lambda t: t.start):
        r = result(t, today, events)
        writer.writerow([_text(t.name), style.day(t.start), style.day(t.end) if t.end else "",
                         r.months, *map(style.amount, (t.rent, r.received, t.deposit,
                                                       t.deposit_returned, r.costs, r.profit)),
                         _text(t.phone), _text(t.email)])
    return out.getvalue().encode("utf-8-sig")


def history_csv(tenant: Tenant, events: list, style: Style = PLAIN) -> bytes:
    out = io.StringIO()
    writer = csv.writer(out, delimiter=";", lineterminator="\r\n")
    writer.writerow([style.word(h) for h in ("Date", "What", "Amount", "Details")])
    for day, label, amount, detail, _ in history(tenant, events):
        writer.writerow([style.day(day), style.word(label), style.amount(amount) if amount else "",
                         _text(detail)])
    return out.getvalue().encode("utf-8-sig")


def folders_zip(house: str, tenants: list[Tenant], files: list, today: date,
                events: tuple = (), style: Style = PLAIN) -> bytes:
    """``files`` is (tenant id, phase, name, bytes). The folders exist even when empty."""
    out = io.BytesIO()
    by_id = {t.id: t for t in tenants}
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as archive:
        root = f"{safe_part(house)}/Arrendamento"
        archive.writestr(f"{root}/resumo.csv", summary_csv(tenants, today, events, style))
        for t in tenants:
            base = "/".join(folder(house, t, "before")[:-1])
            archive.writestr(f"{base}/historico.csv", history_csv(t, list(events), style))
            for phase in PHASES:
                archive.writestr("/".join(folder(house, t, phase)) + "/", b"")
        used: set[str] = set()
        for tenant_id, phase, name, data in files:
            if tenant_id not in by_id or data is None:
                continue
            base = "/".join(folder(house, by_id[tenant_id], phase))
            path, number = f"{base}/{safe_part(name)}", 2
            while path in used:
                path, number = f"{base}/{number} {safe_part(name)}", number + 1
            used.add(path)
            archive.writestr(path, data)
    return out.getvalue()
