"""Expense list, newest first, with an optional room filter."""

import flet as ft

from data.repository import RepositoryError
from logic.formatting import day, money, rate
from screens.common import (
    S, card, empty_state, heading, muted, pair, secondary_button, status_line, title,
)
from i18n import tr


def _room_names(app) -> dict:
    return {r.id: r.name for r in app.repo.list_rooms(app.house.id)}


def _expense_card(app, expense, names) -> ft.Control:
    where = list(dict.fromkeys(names.get(l.room_id, tr("No room")) for l in expense.lines))
    if expense.attachments:
        invoice = status_line(ft.Icons.ATTACH_FILE, tr("Invoice attached"))
    else:
        invoice = status_line(ft.Icons.RECEIPT_LONG_OUTLINED, tr("No invoice"))
    return card(
        ft.Row(
            alignment=ft.MainAxisAlignment.SPACE_BETWEEN,
            controls=[
                ft.Text(money(expense.total), size=20, weight=ft.FontWeight.W_700),
                muted(day(expense.spent_on)),
            ],
        ),
        heading(expense.supplier),
        muted(tr('{0} · VAT {1}', ', '.join(where), money(expense.vat))),
        invoice,
        on_click=lambda e: app.attempt(lambda: show_expense(app, expense)),
    )


def _attachment_row(app, expense, file) -> ft.Control:
    try:
        url = app.repo.attachment_url(expense, file)
    except RepositoryError as error:
        return status_line(ft.Icons.ERROR_OUTLINE, f"{file.label}: {error}", ft.Colors.ERROR)
    if url:
        # The link is fetched with the dialog, so it opens on the tap itself.
        return secondary_button(tr('Open {0}', file.label), None, ft.Icons.OPEN_IN_NEW, url=url)
    return status_line(ft.Icons.ATTACH_FILE, file.label)


def show_expense(app, expense) -> None:
    names = _room_names(app)
    materials = {m.id: m.name for m in app.repo.list_materials(expense.house_id)}
    rows: list[ft.Control] = [muted(day(expense.spent_on))]
    for line in expense.lines:
        what = [names.get(line.room_id, tr("No room")), tr(line.kind.value.capitalize())]
        if line.material_id in materials:
            what.append(materials[line.material_id])
        rows += [
            ft.Divider(),
            heading(" · ".join(what)),
            *([ft.Text(line.description)] if line.description else []),
            pair(tr("Before VAT"), money(line.net_amount)),
            pair(tr('VAT {0}', rate(line.vat_rate)), money(line.vat_amount)),
        ]
    rows += [ft.Divider(), pair(tr("Total"), money(expense.total))]
    if expense.note:
        rows.append(muted(expense.note))
    for file in expense.attachments:
        rows.append(_attachment_row(app, expense, file))
    app.page.show_dialog(
        ft.AlertDialog(
            title=ft.Text(expense.supplier),
            scrollable=True,
            content=ft.Column(
                width=360, tight=True, spacing=S,
                horizontal_alignment=ft.CrossAxisAlignment.STRETCH, controls=rows,
            ),
            actions=[
                ft.TextButton(tr("Delete"), height=48, on_click=lambda e: app.delete(expense)),
                ft.FilledButton(tr("Close"), height=48, on_click=lambda e: app.close_dialog()),
            ],
        )
    )


def expenses(app) -> list[ft.Control]:
    all_expenses = app.repo.list_expenses(app.house.id)
    names = _room_names(app)
    if not all_expenses:
        return [
            title(tr("Expenses")),
            empty_state(
                ft.Icons.RECEIPT_LONG_OUTLINED,
                tr("No expenses yet. Use \"Add expense\" to record the first one."),
            ),
        ]

    selected = app.room_filter if app.room_filter in names else None
    room_filter = ft.Dropdown(
        label=tr("Room"),
        value=str(selected) if selected else "all",
        width=280,
        options=[ft.DropdownOption(key="all", text=tr("All rooms"))]
        + [ft.DropdownOption(key=str(i), text=n) for i, n in names.items()],
        on_select=lambda e: app.go(2, next((i for i in names if str(i) == e.control.value), None)),
    )
    shown = [
        e for e in all_expenses
        if selected is None or any(l.room_id == selected for l in e.lines)
    ]
    controls: list[ft.Control] = [title(tr("Expenses")), room_filter]
    if not shown:
        controls.append(
            empty_state(
                ft.Icons.FILTER_ALT_OFF_OUTLINED,
                tr("No expenses in this room."),
                secondary_button(tr("Show all rooms"), lambda e: app.go(2)),
            )
        )
    elif selected:
        controls.append(muted(tr("Totals on each card are for the whole invoice.")))
    controls += [_expense_card(app, e, names) for e in shown]
    return controls
