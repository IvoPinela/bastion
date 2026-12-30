"""Inside a room: its photos, one per wall, turned with a transition, and next to
them the editor that furnishes the room as they show it."""

import flet as ft

from attachment import ALLOWED_EXTENSIONS
from data.plan import WALLS
from data.repository import RepositoryError
from i18n import tr
from logic.plan import DEFAULT_ASPECT
from screens.common import M, S, TOUCH, card, muted, secondary_button, title
from screens.furniture import Editor
from screens.suggestions import furniture_button

TURN = ("north", "east", "south", "west")


def _photo(app, photo, width: int, height: int) -> ft.Control:
    try:
        data = app.repo.photo_data(app.house.id, photo)
    except RepositoryError as error:
        data, problem = None, str(error)
    else:
        problem = tr("This photo cannot be shown.")
    if not data:
        return ft.Container(width=width, height=height, alignment=ft.Alignment.CENTER,
                            content=muted(problem))
    return ft.Image(src=data, width=width, height=height, fit=ft.BoxFit.COVER, border_radius=8)


def room_view(app, state, room, aspect: float = DEFAULT_ASPECT) -> list[ft.Control]:
    app.photo_room = room.id
    photos = [p for p in app.repo.photos(app.house.id) if p.room_id == room.id]
    available = (app.page.width or 360) - (97 if getattr(app, "wide", False) else 0) - 72
    two_columns = available >= 760
    width = int(max(240, min(720, available // 2 - 40 if two_columns else available)))
    height = width * 2 // 3
    wall = state.wall
    here = [p for p in photos if p.wall == wall]

    def back(e):
        state.inside = None
        app.render()

    def show(name: str) -> None:
        state.wall = app.wall = name
        switcher.content = face(name)
        label.value = tr(WALLS[name])
        try:
            switcher.update()
            label.update()
        except RuntimeError:  # not on a page
            pass

    def turn(step: int):
        def go(e):
            show(TURN[(TURN.index(state.wall) + step) % 4] if state.wall in TURN else TURN[0])
        return go

    def thumbnail(photo) -> ft.Control:
        return ft.Container(
            content=_photo(app, photo, 96, 72), tooltip=tr(WALLS[photo.wall]), ink=True,
            on_click=lambda e: show(photo.wall),
        )

    def face(name: str) -> ft.Control:
        found = [p for p in photos if p.wall == name]
        if not found:
            return ft.Container(
                key=name, width=width, height=height, border_radius=8,
                bgcolor=ft.Colors.SURFACE_CONTAINER, alignment=ft.Alignment.CENTER,
                content=muted(tr("No photo of this wall yet.")),
            )
        return ft.Container(key=name, content=_photo(app, found[-1], width, height))

    switcher = ft.AnimatedSwitcher(
        content=face(wall), duration=450, transition=ft.AnimatedSwitcherTransition.SCALE,
        switch_in_curve=ft.AnimationCurve.EASE_OUT, switch_out_curve=ft.AnimationCurve.EASE_IN,
    )
    label = ft.Text(tr(WALLS[wall]), size=16, weight=ft.FontWeight.W_600)
    app.wall = wall

    def delete(photo):
        def go(e):
            def action():
                app.repo.delete_photo(app.house.id, photo.id)
                app.render()
                app.notify(tr("Photo deleted."))
            app.attempt(action)
        return go

    rows = [
        ft.Row(wrap=True, spacing=S, controls=[
            muted(tr(WALLS[p.wall])),
            ft.IconButton(ft.Icons.DELETE_OUTLINE, tooltip=tr("Delete"), width=TOUCH,
                          height=TOUCH, on_click=delete(p)),
        ])
        for p in photos
    ]
    thumbnails = ft.Row(
        scroll=ft.ScrollMode.AUTO, spacing=S, controls=[thumbnail(p) for p in photos],
    ) if photos else None
    editor = Editor(app, state, room, aspect, width)
    columns = [
        card(
            ft.Row(alignment=ft.MainAxisAlignment.CENTER, controls=[switcher]),
            ft.Row(alignment=ft.MainAxisAlignment.CENTER, spacing=M, controls=[
                ft.IconButton(ft.Icons.ROTATE_LEFT, tooltip=tr("Turn left"), width=TOUCH,
                              height=TOUCH, on_click=turn(-1)),
                label,
                ft.IconButton(ft.Icons.ROTATE_RIGHT, tooltip=tr("Turn right"), width=TOUCH,
                              height=TOUCH, on_click=turn(1)),
            ]),
            muted(tr("Turn to the wall you want, then add its photo.")),
            ft.OutlinedButton(
                tr("Add photo of this wall"), icon=ft.Icons.ADD_A_PHOTO_OUTLINED, height=TOUCH,
                action=ft.PickFiles(
                    app.picker, file_type=ft.FilePickerFileType.CUSTOM,
                    allowed_extensions=[x for x in ALLOWED_EXTENSIONS
                                        if x in ("jpg", "jpeg", "png", "webp")],
                    with_data=True,
                ),
            ),
            *([furniture_button(app, room)] if photos else []),
            *rows,
            secondary_button(tr("Back to the floor plan"), back, ft.Icons.ARROW_BACK),
        ),
        ft.Column(horizontal_alignment=ft.CrossAxisAlignment.STRETCH,
                  controls=editor.controls(thumbnails)),
    ]
    for column in columns:
        column.col = {"xs": 12, "md": 6 if two_columns else 12}
    return [title(room.name), ft.ResponsiveRow(spacing=M, run_spacing=M, controls=columns)]
