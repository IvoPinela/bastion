"""Payment dates: what is due soon and the owner's list of payments."""

from dataclasses import replace
from datetime import date

import flet as ft

from i18n import tr
from logic import budget as b
from logic.formatting import day, money
from screens.budget_common import ZERO, _delete_button, _dialog, _field, _number, _whole
from screens.common import card, heading, muted, secondary_button, status_line


def add_payment(app) -> None:
    budget = app.repo.budget()
    name = ft.TextField(label=tr("Payment, for example car insurance"), max_length=60,
                        autofocus=True)
    amount = _field(tr("Amount, €"))
    when = _field(tr("Day of the month, 1 to 31"), 1)
    month = _field(tr("Month, 1 to 12, for once a year"), None,
                   tr("Leave empty for every month."))

    def submit():
        value = _number(amount)
        number = _whole(when, 1, 31)
        yearly = _whole(month, 1, 12) if (month.value or "").strip() else 0
        text = (name.value or "").strip()
        name.error = (tr("Enter a name.") if not text else
                      tr("Never type account or card numbers.")
                      if b.looks_like_number(text) else None)
        if name.error or value is None or value < 0 or number is None or yearly is None:
            return False
        new = b.Due(text, value, number, yearly)
        app.repo.save_budget(replace(budget, payments=(*budget.payments, new)))
        return True

    _dialog(app, tr("Add payment"), [name, amount, when, month], submit)


def _dates(app, budget: b.Budget) -> list[ft.Control]:
    soon = b.upcoming(budget.payments, date.today())
    rows = [heading(tr("Next 60 days"))]
    if not soon:
        rows.append(muted(tr("Add your payments to be warned before they are due.")))
    near = sum((u.amount for u in soon if u.soon), ZERO)
    if near:
        short = near > b.balance_of(budget, "main")
        rows.append(status_line(
            ft.Icons.WARNING_AMBER if short else ft.Icons.NOTIFICATIONS_ACTIVE_OUTLINED,
            tr("Due in the next 7 days: {0}. The main account is short.", money(near))
            if short else tr("Due in the next 7 days: {0}.", money(near)),
            ft.Colors.ERROR if short else None))
    for u in soon:
        rows.append(status_line(
            ft.Icons.SCHEDULE if u.soon else ft.Icons.EVENT_OUTLINED,
            f"{day(u.on)} · {u.name} · {money(u.amount)}"))
    mine = [heading(tr("My payments"))]
    for due in budget.payments:
        mine.append(ft.Row(controls=[
            ft.Column(expand=True, tight=True, spacing=0, controls=[
                ft.Text(due.name),
                muted(tr("{0} on day {1} of month {2}", money(due.amount), due.day, due.month)
                      if due.month else
                      tr("{0} every month on day {1}", money(due.amount), due.day)),
            ]),
            _delete_button(app, budget, "payments", due),
        ]))
    mine.append(secondary_button(tr("Add payment"), lambda e: add_payment(app), ft.Icons.ADD))
    return [card(*rows), card(*mine)]
