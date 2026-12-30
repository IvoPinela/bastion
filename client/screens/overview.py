"""Overview of one house: the key figure, VAT, what is unfinished and breakdowns."""

import flet as ft

from logic.formatting import day, money
from logic.insights import budget_status, setup_steps
from screens.property import purchase_card
from screens.common import (
    M, S, card, grid, heading, muted, pair, secondary_button, status_line,
)


def overview(app) -> list[ft.Control]:
    repo, house = app.repo, app.house
    summary = repo.summary(house.id)
    rooms = repo.list_rooms(house.id)
    expenses = repo.list_expenses(house.id)
    status = budget_status(summary.house)
    spent = summary.house.spent

    if not house.budget:
        key_label, key_value = "Spent so far", money(spent.total)
    elif status.over:
        key_label, key_value = "Over budget by", money(-summary.house.variance)
    else:
        key_label, key_value = "Left to spend", money(summary.house.variance)

    budget = card(
        muted(key_label),
        ft.Text(
            key_value, size=36, weight=ft.FontWeight.W_700,
            color=ft.Colors.ERROR if status.over else None,
        ),
        *([ft.ProgressBar(
            value=status.fraction, bar_height=8, border_radius=4,
            color=ft.Colors.ERROR if status.over else None,
            semantics_label=status.text,
        )] if house.budget else []),
        pair("Budget (VAT included)", money(house.budget) if house.budget else "Not set"),
        pair("Spent (VAT included)", money(spent.total)),
        pair("Variance", money(summary.house.variance) if house.budget else "-"),
        secondary_button("Edit house", lambda e: app.edit_house(house), ft.Icons.EDIT_OUTLINED),
    )
    vat = card(
        heading("VAT"),
        pair("Spent before VAT", money(spent.net)),
        pair("VAT", money(spent.vat)),
        ft.Divider(height=1),
        pair("Total", money(spent.total)),
    )
    blocks = [budget, vat, purchase_card(app, spent.total)]

    unfinished: list[ft.Control] = []
    for draft in repo.list_drafts(house.id):
        name = draft.supplier.strip() or "No supplier yet"
        unfinished += [
            status_line(ft.Icons.EDIT_NOTE, f"Draft: {name}, {day(draft.spent_on).lower()}"),
            ft.Row(
                spacing=S,
                controls=[
                    secondary_button("Resume", lambda e, d=draft: app.open_form(d)),
                    ft.TextButton("Discard", height=48, on_click=lambda e, d=draft: app.discard(d)),
                ],
            ),
        ]
    for room in (r for r in rooms if not r.budget):
        unfinished += [
            status_line(ft.Icons.HELP_OUTLINE, f"{room.name} has no budget"),
            secondary_button(f"Set {room.name} budget", lambda e, r=room: app.edit_room(r)),
        ]
    missing = sum(not e.attachments for e in expenses)
    if missing:
        unfinished.append(
            status_line(
                ft.Icons.RECEIPT_LONG_OUTLINED,
                f"{missing} expense{'s have' if missing > 1 else ' has'} no invoice attached",
            )
        )
    if unfinished:
        blocks.append(card(heading("Unfinished"), *unfinished))

    steps = setup_steps(house, rooms, expenses)
    done = sum(ok for _, ok in steps)
    if done < len(steps):
        next_step = next(name for name, ok in steps if not ok)
        blocks.append(
            card(
                heading(f"Setup: {done} of {len(steps)} done"),
                ft.ProgressBar(value=done / len(steps), bar_height=8, border_radius=4),
                *[
                    status_line(
                        ft.Icons.CHECK_CIRCLE if ok else ft.Icons.RADIO_BUTTON_UNCHECKED, name
                    )
                    for name, ok in steps
                ],
                muted(f"Next: {next_step.lower()}."),
            )
        )

    over = [r for r in summary.rooms if budget_status(r).over]
    if over:
        blocks.append(
            card(
                heading("Rooms over budget"),
                *[
                    pair(r.name, f"Over by {money(-r.variance)}")
                    for r in over
                ],
                secondary_button("See rooms", lambda e: app.go(1)),
            )
        )

    if expenses:
        materials = {m.id: m.name for m in repo.list_materials(house.id)}
        kind_rows = [
            pair(kind.capitalize(), f"{money(t.total)} (VAT {money(t.vat)})")
            for kind, t in sorted(summary.by_kind.items(), key=lambda i: -i[1].total)
        ]
        material_rows = [
            pair(materials.get(key, "No material"), f"{money(t.total)} (VAT {money(t.vat)})")
            for key, t in sorted(summary.by_material.items(), key=lambda i: -i[1].total)
        ]
        blocks.append(
            card(
                ft.ExpansionTile(
                    title=heading("Totals by kind and material"),
                    tile_padding=0,
                    controls_padding=ft.Padding.only(bottom=M),
                    expanded_cross_axis_alignment=ft.CrossAxisAlignment.STRETCH,
                    controls=[
                        muted("By kind"), *kind_rows,
                        ft.Divider(), muted("By material"), *material_rows,
                    ],
                )
            )
        )
    return [grid(blocks)]
