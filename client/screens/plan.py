"""Floor plan: mark the rooms, record what is in them, and see them in 3D with their
colours and furniture.

This module puts the screen and its lists together; see the ``plan_*`` modules.
"""

from dataclasses import replace
from datetime import date
from pathlib import PurePosixPath

import flet as ft

from data.plan import (
    ALL_KINDS, FEATURE_KINDS, ITEM_KINDS, STATUSES, WORK_KINDS, Plan, PlanItem, PlanRoom,
)
from i18n import tr
from screens.common import S, TOUCH, card, grid, heading, muted, secondary_button, title
from screens.plan_demo import seed_plan
from screens.plan_dialogs import _dialog, edit_item, edit_room
from screens.plan_drawing import room_marks, shapes
from screens.plan_state import PlanState, _enter, _state
from screens.plan_viewer import _SHOWABLE, _aspect, _floor_plan, _viewer
from screens.room_photos import room_view
from screens.suggestions import rooms_button

__all__ = ["PlanState", "_dialog", "plan_view", "room_marks", "seed_plan", "shapes"]


_STATUS_ICONS = {"done": ft.Icons.CHECK_CIRCLE_OUTLINE, "planned": ft.Icons.SCHEDULE}


# Lists


def _item_row(app, kinds: dict[str, str], item: PlanItem) -> ft.Control:
    house_id = app.house.id
    name = tr(ALL_KINDS[item.kind])
    facts = [item.detail]
    if item.status:
        facts.append(tr(STATUSES[item.status]))
    if item.year:
        facts.append(str(item.year))
        if item.kind == "paint" and item.year <= date.today().year:
            age = date.today().year - item.year
            facts.append(tr("1 year") if age == 1 else tr("{0} years", age))

    def delete(e):
        def act():
            app.repo.delete_plan_item(house_id, item.id)
            app.render()

            def undo():
                app.repo.save_plan_item(house_id, replace(item, id=None))
                app.render()

            app.notify(tr("{0} deleted.", name), undo)

        app.attempt(act)

    return ft.Row(
        spacing=S,
        controls=[
            *([ft.Icon(_STATUS_ICONS[item.status], size=18)] if item.status else []),
            ft.Column(expand=True, spacing=0, controls=[
                ft.Text(name), muted(" · ".join(filter(None, facts)) or "-"),
            ]),
            ft.IconButton(ft.Icons.EDIT_OUTLINED, tooltip=tr("Edit {0}", name), width=TOUCH,
                          height=TOUCH, on_click=lambda e: edit_item(app, kinds, item)),
            ft.IconButton(ft.Icons.DELETE_OUTLINE, tooltip=tr("Delete {0}", name), width=TOUCH,
                          height=TOUCH, on_click=delete),
        ],
    )


def _room_card(app, plan: Plan, room: PlanRoom) -> ft.Control:
    rows = [_item_row(app, ITEM_KINDS, i) for i in plan.in_room(room.id)]
    return card(
        heading(room.name),
        *(rows or [muted(tr("Nothing recorded in this room yet."))]),
        ft.Row(wrap=True, spacing=S, run_spacing=S, controls=[
            secondary_button(tr("Add record"),
                             lambda e: edit_item(app, ITEM_KINDS, room_id=room.id), ft.Icons.ADD),
            secondary_button(tr("Photos and furniture"), lambda e: _enter(app, room),
                             ft.Icons.PHOTO_CAMERA_OUTLINED),
            secondary_button(tr("Edit room"), lambda e: edit_room(app, room),
                             ft.Icons.EDIT_OUTLINED),
        ]),
    )


def _house_card(app, plan: Plan, text: str, kinds: dict[str, str], empty: str) -> ft.Control:
    rows = [_item_row(app, kinds, i) for i in plan.of_kinds(kinds)]
    return card(
        heading(text),
        *(rows or [muted(empty)]),
        secondary_button(tr("Add record"), lambda e: edit_item(app, kinds), ft.Icons.ADD),
    )


def _suggest_rooms(app, state) -> list[ft.Control]:
    documents = [
        d for d in app.repo.property(state.house_id).documents if d.kind == "floor_plan"
        # The model reads pictures, not PDF files.
        and PurePosixPath(d.name).suffix.lower() in _SHOWABLE
    ]
    return [rooms_button(app, documents[-1])] if documents else []


def plan_view(app) -> list[ft.Control]:
    plan = app.repo.plan(app.house.id)
    state = _state(app)
    room = next((r for r in plan.rooms if r.id == state.inside), None)
    if room:
        return room_view(app, state, room, _aspect(_floor_plan(app, state.house_id)[0]))
    if not plan.rooms:
        state.three_d, state.t = False, 0.0
    return [
        title(tr("Floor plan")),
        _viewer(app, plan, state),
        *_suggest_rooms(app, state),
        grid([
            *[_room_card(app, plan, room) for room in plan.rooms],
            _house_card(app, plan, tr("Whole house"), ITEM_KINDS,
                        tr("Water heater, heating and anything that serves the whole house.")),
            _house_card(app, plan, tr("Features"), FEATURE_KINDS,
                        tr("Attic, garage and parking.")),
            _house_card(app, plan, tr("Building works"), WORK_KINDS,
                        tr("Insulation, roof, lift and facade, done or planned.")),
        ]),
    ]
