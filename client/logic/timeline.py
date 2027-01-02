"""The history of a house, built from records the app already has. No UI imports.

Android has the same rules in ``core/model/.../domain/timeline``.
"""

from dataclasses import dataclass
from datetime import date
from decimal import Decimal
from uuid import UUID

# Filter chips, in this order.
KINDS = {
    "works": "Works",
    "payments": "Payments",
    "condo": "Condominium",
    "tenants": "Tenants",
    "repairs": "Repairs",
    "photos": "Photos",
}
PHOTO_PHASES = ("before", "after")


@dataclass(frozen=True)
class Entry:
    on: date
    kind: str
    what: str
    """expense, payment, loan, condo, moved_in, moved_out, rent, repair or photos."""
    subject: str = ""
    detail: str = ""
    amount: Decimal | None = None
    tenant_id: UUID | None = None
    planned: bool = False
    """Not done yet, or a date still to come."""
    open_repair: bool = False
    month_known: bool = True
    day_known: bool = True
    phase: str = ""
    files: tuple = ()
    """The tenant files of a photos entry."""
    old_rate: Decimal | None = None
    new_rate: Decimal | None = None


def build_timeline(*, today: date, expenses=(), payments=(), loan_changes=(), condo_works=(),
                   tenants=(), events=(), files=()) -> list[Entry]:
    """Newest first."""
    found: list[Entry] = []
    for e in expenses:
        what = ", ".join(line.description for line in e.lines if line.description)
        found.append(Entry(e.spent_on, "works", "expense", e.supplier, what or (e.note or ""),
                           e.total))
    for p in payments:
        found.append(Entry(p.paid_on, "payments", "payment", p.description, amount=p.amount,
                           planned=p.paid_on > today))
    for c in loan_changes:
        found.append(Entry(c.on_date, "payments", "loan", planned=c.on_date > today,
                           old_rate=c.previous_rate, new_rate=c.annual_rate))
    for w in condo_works:
        share = (w.total_cost * w.share_rate / 100).quantize(Decimal("0.01"))
        found.append(Entry(date(w.year, w.month or 1, 1), "condo", "condo", w.title, amount=share,
                           planned=not w.done, month_known=bool(w.month), day_known=False))
    names = {t.id: t.name for t in tenants}
    for t in tenants:
        found.append(Entry(t.start, "tenants", "moved_in", t.name, amount=t.rent or None,
                           tenant_id=t.id, planned=t.start > today))
        if t.end:
            found.append(Entry(t.end, "tenants", "moved_out", t.name, tenant_id=t.id,
                               planned=t.end > today))
    for e in events:
        if e.tenant_id not in names or e.kind not in ("payment", "repair"):
            continue
        name = names[e.tenant_id]
        if e.kind == "payment":
            found.append(Entry(e.happened, "payments", "rent", name, e.detail,
                               e.amount or None, e.tenant_id))
        else:
            detail = " · ".join(x for x in (e.place, e.detail) if x)
            found.append(Entry(e.happened, "repairs", "repair", e.item or name, detail,
                               e.amount or None, e.tenant_id, open_repair=not e.fixed))
    for t in tenants:
        for phase in PHOTO_PHASES:
            mine = tuple(f for f in files if f.tenant_id == t.id and f.phase == phase)
            if mine:
                # Files carry no date of their own: before goes with the move in, after
                # with the move out.
                on = (t.end or t.start) if phase == "after" else t.start
                found.append(Entry(on, "photos", "photos", t.name, tenant_id=t.id, phase=phase,
                                   files=mine))
    # Stable: records of the same day keep the order above.
    return sorted(found, key=lambda e: e.on, reverse=True)


def of_kind(entries: list[Entry], kind: str) -> list[Entry]:
    return [e for e in entries if not kind or e.kind == kind]
