"""Figures and suggestions derived from the stored records."""

from dataclasses import dataclass
from datetime import date
from decimal import Decimal

from core.summary import HouseSummary, Summary
from data.models import Expense, House, Room
from logic.formatting import money, rate
from logic.forms import ExpenseForm, LineForm


@dataclass(frozen=True)
class BudgetStatus:
    fraction: float
    """Filled part of the progress bar, from 0 to 1."""
    over: bool
    text: str


def budget_status(summary: HouseSummary) -> BudgetStatus:
    """A zero budget means "not set": it is never reported as exceeded."""
    if summary.budget == 0:
        return BudgetStatus(0.0, False, "No budget set")
    over = summary.variance < 0
    used = summary.spent.total / summary.budget
    if over:
        text = f"Over budget by {money(-summary.variance)}"
    else:
        text = f"{money(summary.variance)} left"
    return BudgetStatus(float(min(used, Decimal(1))), over, text)


def setup_steps(house: House, rooms: list[Room], expenses: list[Expense]) -> list[tuple[str, bool]]:
    """Ordered steps to a fully set up house. Creating it counts as the first."""
    return [
        ("House created", True),
        ("House budget set", house.budget > 0),
        ("Rooms added", bool(rooms)),
        ("Every room has a budget", bool(rooms) and all(r.budget > 0 for r in rooms)),
        ("First expense recorded", bool(expenses)),
    ]


def recent_suppliers(expenses: list[Expense], limit: int = 4) -> list[str]:
    """Distinct suppliers, newest first. Expects expenses newest first."""
    seen: dict[str, str] = {}
    for expense in expenses:
        seen.setdefault(expense.supplier.casefold(), expense.supplier)
    return list(seen.values())[:limit]


def default_line(expenses: list[Expense], rooms: list[Room]) -> LineForm:
    """A new line starting from the room, rate and kind used last."""
    if not expenses:
        return LineForm()
    last = expenses[0].lines[-1]
    known = {room.id for room in rooms}
    return LineForm(
        room_id=last.room_id if last.room_id in known else None,
        rate=rate(last.vat_rate).rstrip("%"),
        kind=last.kind,
    )


def new_form(house_id, expenses: list[Expense], rooms: list[Room], today: date) -> ExpenseForm:
    return ExpenseForm(house_id, today, lines=[default_line(expenses, rooms)])


def saved_message(summary: Summary, expense: Expense) -> str:
    """Confirmation shown after saving, with the new total of each room touched."""
    parts = [f"Saved {money(expense.total)}."]
    touched = {line.room_id for line in expense.lines}
    for room in summary.rooms:
        if room.room_id in touched:
            of = f" of {money(room.budget)}" if room.budget else ""
            over = " (over budget)" if budget_status(room).over else ""
            parts.append(f"{room.name}: {money(room.spent.total)}{of}{over}.")
    if None in touched:
        parts.append(f"No room: {money(summary.unassigned.total)}.")
    return " ".join(parts)
