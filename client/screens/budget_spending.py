"""Spending: reading the bank statement and seeing where the money went."""

from dataclasses import replace

import flet as ft

from i18n import tr
from logic import budget as b
from logic import wealth as w
from logic.formatting import day, money
from screens import palette
from screens.budget_common import (
    CATEGORIES, ZERO, _attempt, _bar, _delete_button, _month_name,
)
from screens.budget_limits import _bills, edit_limits
from screens.common import TOUCH, card, heading, muted, pair, secondary_button, status_line


SUB_NAMES = {"supermarket": "Supermarket", "butcher_bakery": "Butcher and bakery",
             "energy": "Electricity and gas", "water": "Water", "telecom": "Phone and internet",
             "rides": "Rides", "fuel": "Fuel", "tolls": "Tolls", "public": "Public transport",
             "eating_out": "Eating out", "subscriptions": "Subscriptions", "travel": "Travel",
             "": "Other"}


def _screenshot(app, text: ft.TextField) -> list[ft.Control]:
    """A picture of the statement becomes lines in the box, to be checked before reading.

    What is read is kept in ``app.statement``, so that leaving the section loses nothing.
    """
    picker = getattr(app, "statement_picker", None)
    if picker is None:
        return []
    progress = ft.ProgressBar(visible=False, bar_height=8, border_radius=4)
    button = ft.OutlinedButton(
        tr("Read a screenshot"), icon=ft.Icons.IMAGE_SEARCH, height=TOUCH,
        action=ft.PickFiles(picker, file_type=ft.FilePickerFileType.IMAGE, with_data=True))

    def show() -> None:
        # The button gives way to a bar while the local AI works.
        busy = app.statement.get("busy", False)
        button.visible, progress.visible = not busy, busy
        found = app.statement.get("text")
        # What was typed or pasted is not replaced.
        if found and found not in (text.value or ""):
            typed = (text.value or "").strip()
            text.value, text.error = f"{typed}\n{found}" if typed else found, None
            app.statement["text"] = text.value

    def edited(e) -> None:
        if app.statement.get("text") is not None:
            app.statement["text"] = text.value

    def update() -> None:
        show()
        app.page.update()

    text.on_change = edited
    show()
    app.statement_view = update
    return [button, progress, muted(tr(
        "The picture is read by the AI on your computer. Check the lines, then read them."
        " You can leave this section meanwhile."))]


def _spending(app, budget: b.Budget) -> list[ft.Control]:
    text = ft.TextField(label=tr("Paste the lines of your bank statement"), multiline=True,
                        min_lines=4, max_lines=8)

    def read(e):
        found = w.read_statement(text.value or "")
        if not found:
            text.error = tr("No payment found. Each line needs a date and an amount.")
            app.page.update()
            return

        def action():
            new, count = w.add_movements(budget, found)
            app.repo.save_budget(new)
            if not getattr(app, "statement", {}).get("busy"):
                getattr(app, "statement", {}).clear()
            app.render()
            app.notify(tr("{0} payments added.", count))

        _attempt(app, action)

    paste = card(
        heading(tr("From your bank")),
        muted(tr("On the bank's site, export or copy the statement and paste it here. "
                 "Nothing connects to the bank, and long numbers are removed.")),
        text,
        secondary_button(tr("Read the statement"), read, ft.Icons.CONTENT_PASTE),
        *_screenshot(app, text),
    )
    months = w.months_with_spending(budget)
    if not months:
        return [paste]
    month = getattr(app, "spending_month", months[0])
    month = month if month in months else months[0]

    def choose(e):
        app.spending_month = e.control.value
        app.render()

    parts = w.spending(budget, month)
    total = sum((v for _, v in parts), ZERO)
    rows = [
        ft.Dropdown(label=tr("Month"), value=month, on_select=choose, options=[
            ft.DropdownOption(key=m, text=_month_name(m)) for m in months]),
        pair(tr("Spent"), money(total)),
    ]
    earlier = [m for m in months if m < month]
    if earlier:
        before = sum((v for _, v in w.spending(budget, earlier[0])), ZERO)
        rows.append(muted(tr("In {0} it was {1}.", _month_name(earlier[0]), money(before))))
    rows.append(palette.ring(
        [(palette.CATEGORY_COLORS[k], float(v)) for k, v in parts], money(total)))
    for k, v in parts:
        limit = w.limit_of(budget, k)
        rows.append(_bar(tr(CATEGORIES[k]), v, limit or parts[0][1], total,
                         palette.CATEGORY_COLORS[k], palette.CATEGORY_ICONS[k]))
        if limit:
            over = v > limit
            rows.append(status_line(
                ft.Icons.WARNING_AMBER if over else ft.Icons.CHECK_CIRCLE_OUTLINE,
                tr("{0} over the limit of {1}.", money(v - limit), money(limit)) if over else
                tr("{0} left of the limit of {1}.", money(limit - v), money(limit)),
                palette.DANGER if over else None))
        finer = w.subdivisions(budget, month, k)
        if finer:
            rows.append(muted(" · ".join(
                f"{tr(SUB_NAMES[name])} {money(amount)}" for name, amount in finer)))
    rows.append(secondary_button(tr("Monthly limits"), lambda e: edit_limits(app),
                                 ft.Icons.SPEED))
    shown = [m for m in budget.movements if f"{m.on:%Y-%m}" == month]
    lines = [heading(tr("Payments"))]
    for m in shown[:60]:
        lines.append(ft.Row(controls=[
            ft.Column(expand=True, tight=True, spacing=0, controls=[
                ft.Text(m.description or tr(CATEGORIES[m.category])),
                muted(f"{day(m.on)} · {tr(CATEGORIES[m.category])} · {money(m.amount)}"),
            ]),
            ft.PopupMenuButton(icon=ft.Icons.LABEL_OUTLINE, tooltip=tr("Change category"),
                               items=[ft.PopupMenuItem(
                                   content=tr(label),
                                   on_click=_recategorise(app, budget, m, key))
                                   for key, label in CATEGORIES.items()]),
            _delete_button(app, budget, "movements", m),
        ]))
    if len(shown) > 60:
        lines.append(muted(tr("Showing the latest {0}.", 60)))
    fixed = w.recurring(budget)
    extra = []
    if fixed:
        yearly = sum((v for _, v in fixed), ZERO) * 12
        extra.append(card(
            heading(tr("Payments that repeat")),
            muted(tr("Seen in two or more months. About {0} a year.", money(yearly))),
            *[pair(name, money(v)) for name, v in fixed[:15]]))
    return [card(heading(tr("Where it went")), *rows), _bills(app, budget, month), *extra,
            card(*lines), paste]


def _recategorise(app, budget: b.Budget, item: b.Movement, category: str):
    def go(e):
        def action():
            rows = list(budget.movements)
            rows[rows.index(item)] = replace(item, category=category)
            app.repo.save_budget(replace(budget, movements=tuple(rows)))
            app.render()

        _attempt(app, action)
    return go
