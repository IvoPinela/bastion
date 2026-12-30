"""Rooms with their budget progress."""

import flet as ft

from logic.formatting import money
from screens.common import (
    budget_bar, card, empty_state, grid, heading, muted, pair, secondary_button, title,
)
from i18n import tr


def rooms(app) -> list[ft.Control]:
    summary = app.repo.summary(app.house.id)
    by_id = {r.id: r for r in app.repo.list_rooms(app.house.id)}
    add = secondary_button(tr("New room"), lambda e: app.edit_room(None), ft.Icons.ADD)
    header = ft.Row(
        alignment=ft.MainAxisAlignment.SPACE_BETWEEN, controls=[title(tr("Rooms")), add]
    )
    if not by_id:
        return [
            title(tr("Rooms")),
            empty_state(
                ft.Icons.MEETING_ROOM_OUTLINED,
                tr("No rooms yet. Add one to give it a budget."),
                add,
            ),
        ]

    cards = []
    for room_summary in summary.rooms:
        room = by_id[room_summary.room_id]
        cards.append(
            card(
                ft.Row(
                    controls=[
                        ft.Container(expand=True, content=heading(room.name)),
                        ft.IconButton(
                            ft.Icons.EDIT_OUTLINED, tooltip=tr('Edit {0}', room.name),
                            width=48, height=48,
                            on_click=lambda e, r=room: app.edit_room(r),
                        ),
                    ]
                ),
                *budget_bar(room_summary),
                muted(
                    tr('Before VAT {0} · VAT {1}', money(room_summary.spent.net), money(room_summary.spent.vat))
                ),
                secondary_button(tr("See expenses"), lambda e, r=room: app.go(2, r.id)),
            )
        )
    if summary.unassigned.total:
        cards.append(
            card(
                heading(tr("No room")),
                muted(tr("Costs for the whole house, such as licences.")),
                pair(tr("Spent"), money(summary.unassigned.total)),
                pair(tr("of which VAT"), money(summary.unassigned.vat)),
            )
        )
    return [header, grid(cards)]
