"""Dialogs to add, edit and delete plan rooms and the records in them."""

from dataclasses import replace
from uuid import UUID

import flet as ft

from data.plan import (
    FIRST_YEAR, LAST_YEAR, MAX_DETAIL, MAX_NAME, STATUSES, PlanItem, PlanRoom,
)
from data.repository import RepositoryError
from i18n import tr
from logic.plan import Rect, clamp_rect
from screens.common import M, TOUCH, muted


def _dialog(app, text: str, fields: list[ft.Control], submit, delete=None) -> None:
    """``submit`` returns False after marking the fields that are wrong."""
    problem = ft.Text(color=ft.Colors.ERROR, visible=False)

    def save(e):
        try:
            if submit() is False:
                app.page.update()
                return
        except RepositoryError as error:
            problem.value, problem.visible = str(error), True
            app.page.update()
            return
        app.close_dialog()
        app.render()
        app.notify(tr("Saved."))

    actions: list[ft.Control] = [
        ft.TextButton(tr("Cancel"), height=TOUCH, on_click=lambda e: app.close_dialog()),
        ft.FilledButton(tr("Save"), height=TOUCH, on_click=save),
    ]
    if delete:
        actions.insert(0, ft.TextButton(tr("Delete"), height=TOUCH, on_click=lambda e: delete()))
    app.page.show_dialog(
        ft.AlertDialog(
            title=ft.Text(text),
            scrollable=True,
            content=ft.Column(
                width=360, tight=True, spacing=M, controls=[*fields, problem],
                horizontal_alignment=ft.CrossAxisAlignment.STRETCH,
            ),
            actions=actions,
        )
    )


def edit_room(app, room: PlanRoom | None, rect: Rect | None = None) -> None:
    house_id = app.house.id
    rect = rect or (Rect(room.x, room.y, room.w, room.h) if room else Rect(0.3, 0.3, 0.4, 0.4))
    name = ft.TextField(
        label=tr("Name"), value=room.name if room else "", autofocus=room is None,
        max_length=MAX_NAME,
    )
    fields: list[ft.Control] = [name]
    known = [r.name for r in app.repo.list_rooms(house_id)]
    if known:
        pick = ft.Dropdown(
            label=tr("Or pick a room of the house"),
            options=[ft.DropdownOption(key=n, text=n) for n in known],
        )

        def picked(e):
            name.value = pick.value
            app.page.update()

        pick.on_select = picked
        fields.append(pick)

    side = 200
    box = ft.Container(bgcolor=ft.Colors.with_opacity(0.4, ft.Colors.PRIMARY),
                       border=ft.Border.all(2, ft.Colors.PRIMARY))
    preview = ft.Container(
        width=side, height=side * 3 // 4, bgcolor=ft.Colors.SURFACE_CONTAINER,
        content=ft.Stack(controls=[box]),
    )
    labels = (tr("From the left"), tr("From the top"), tr("Width"), tr("Height"))
    sliders = [
        ft.Slider(min=0, max=100, divisions=100, value=round(v * 100), label="{value}%")
        for v in (rect.x, rect.y, rect.w, rect.h)
    ]

    def current() -> Rect:
        if all(round(s.value) == round(v * 100)
               for s, v in zip(sliders, (rect.x, rect.y, rect.w, rect.h))):
            return clamp_rect(rect.x, rect.y, rect.w, rect.h)  # untouched: keep it exact
        return clamp_rect(*(s.value / 100 for s in sliders))

    def place() -> None:
        r = current()
        box.left, box.top = r.x * side, r.y * side * 0.75
        box.width, box.height = r.w * side, r.h * side * 0.75

    def moved(e):
        place()
        app.page.update()

    place()
    fields.append(ft.Row(alignment=ft.MainAxisAlignment.CENTER, controls=[preview]))
    for text, slider in zip(labels, sliders):
        slider.on_change = moved
        fields.append(ft.Column(tight=True, spacing=0, controls=[muted(text), slider]))

    def submit():
        name.error = None if (name.value or "").strip() else tr("Enter a name.")
        if name.error:
            return False
        r = current()
        app.repo.save_plan_room(
            house_id,
            PlanRoom(room.id if room else None, name.value.strip(), r.x, r.y, r.w, r.h),
        )
        return True

    def delete():
        app.close_dialog()

        def act():
            items = app.repo.plan(house_id).in_room(room.id)
            try:
                pieces = [p for p in app.repo.furniture(house_id) if p.room_id == room.id]
            except RepositoryError:
                pieces = []
            app.repo.delete_plan_room(house_id, room.id)
            app.render()

            def undo():
                again = app.repo.save_plan_room(house_id, replace(room, id=None))
                for item in items:
                    app.repo.save_plan_item(house_id, replace(item, id=None, room_id=again.id))
                if room.wall_color or room.floor_color or room.width_cm:
                    app.repo.save_room_style(house_id, again.id, room.wall_color,
                                             room.floor_color, room.width_cm)
                for piece in pieces:
                    app.repo.save_furniture(house_id, replace(piece, id=None, room_id=again.id))
                app.render()

            app.notify(tr("{0} deleted.", room.name), undo)

        app.attempt(act)

    _dialog(app, tr("Edit room") if room else tr("New room"), fields, submit,
            delete if room else None)


def edit_item(app, kinds: dict[str, str], item: PlanItem | None = None,
              room_id: UUID | None = None) -> None:
    house_id = app.house.id
    kind = ft.Dropdown(
        label=tr("What"), value=item.kind if item else next(iter(kinds)),
        options=[ft.DropdownOption(key=k, text=tr(t)) for k, t in kinds.items()],
    )
    detail = ft.TextField(
        label=tr("Details (brand, type, colour...)"), value=item.detail if item else "",
        max_length=MAX_DETAIL,
    )
    year = ft.TextField(
        label=tr("Year (optional)"), value=str(item.year or "") if item else "",
        keyboard_type=ft.KeyboardType.NUMBER,
    )
    status = ft.Dropdown(
        label=tr("Status"), value=item.status if item else "",
        options=[ft.DropdownOption(key=k, text=tr(t)) for k, t in STATUSES.items()],
    )

    def submit():
        text = (year.value or "").strip()
        valid = not text or (text.isdigit() and FIRST_YEAR <= int(text) <= LAST_YEAR)
        year.error = None if valid else tr("Use a year between {0} and {1}.",
                                           FIRST_YEAR, LAST_YEAR)
        if not valid:
            return False
        app.repo.save_plan_item(house_id, PlanItem(
            item.id if item else None, kind.value, item.room_id if item else room_id,
            (detail.value or "").strip(), int(text or 0), status.value or "",
        ))
        return True

    _dialog(app, tr("Edit record") if item else tr("Add record"),
            [kind, detail, year, status], submit)
