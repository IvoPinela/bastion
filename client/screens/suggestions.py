"""Ask the local AI, show what it found and save only what is ticked."""

import asyncio

import flet as ft

from data.plan import PlanRoom
from data.repository import RepositoryError
from i18n import tr
from logic.furniture import KINDS
from logic.placing import piece_from_photo, same_room, without_repeats
from screens.common import TOUCH, muted


def _offer(app, title_text: str, found: list, label, save) -> None:
    if not found:
        app.notify(tr("The AI found nothing new."))
        return
    boxes = [ft.Checkbox(label=label(item), value=True) for item in found]

    def add(e):
        def action():
            for item, box in zip(found, boxes):
                if box.value:
                    save(item)

        app.close_dialog()
        app.attempt(action)
        app.render()

    app.page.show_dialog(ft.AlertDialog(
        title=ft.Text(title_text), scrollable=True,
        content=ft.Column(width=360, tight=True, controls=[
            muted(tr("Untick what is wrong. Positions are approximate: adjust them after.")),
            *boxes,
        ]),
        actions=[
            ft.TextButton(tr("Cancel"), height=TOUCH, on_click=lambda e: app.close_dialog()),
            ft.FilledButton(tr("Add ticked"), height=TOUCH, on_click=add),
        ],
    ))


def _run(app, ask, then) -> None:
    async def run() -> None:
        app.notify(tr("The local AI is looking. This can take a few minutes."))
        try:
            # In a thread: the model is slow and the screen must stay alive.
            found = await asyncio.to_thread(ask)
        except RepositoryError as error:
            app.notify(str(error))
            return
        then(found)

    app.page.run_task(run)


def furniture_button(app, room) -> ft.Control:
    house_id = app.house.id

    def ask():
        return app.repo.see_furniture(house_id, room.id)

    def then(seen):
        pieces = [piece_from_photo(room.id, wall, row) for wall, row in seen]
        there = [p for p in app.repo.furniture(house_id) if p.room_id == room.id]
        _offer(app, tr("Furniture seen in the photos"), without_repeats(pieces, there),
               lambda p: tr(KINDS[p.kind].name),
               lambda p: app.repo.save_furniture(house_id, p))

    return ft.OutlinedButton(
        tr("Suggest furniture from the photos"), icon=ft.Icons.AUTO_AWESOME_OUTLINED,
        height=TOUCH, on_click=lambda e: _run(app, ask, then))


def rooms_button(app, document) -> ft.Control:
    house_id = app.house.id

    def then(seen):
        there = app.repo.plan(house_id).rooms
        known = {r.name.casefold() for r in there}
        # A plan without written names gives "Room", so the place counts too.
        rooms = [r for r in seen if r["name"].casefold() not in known and not any(
            same_room((r["x"], r["y"], r["w"], r["h"]), (o.x, o.y, o.w, o.h)) for o in there)]
        _offer(app, tr("Rooms seen on the plan"), rooms, lambda r: r["name"],
               lambda r: app.repo.save_plan_room(
                   house_id, PlanRoom(None, r["name"], r["x"], r["y"], r["w"], r["h"])))

    return ft.OutlinedButton(
        tr("Find the rooms on the plan"), icon=ft.Icons.AUTO_AWESOME_OUTLINED, height=TOUCH,
        on_click=lambda e: _run(app, lambda: app.repo.see_rooms(house_id, document), then))
