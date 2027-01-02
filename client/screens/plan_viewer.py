"""The card that shows the plan: flat or 3D, turning it and marking rooms."""

import asyncio
import math
from pathlib import PurePosixPath

import flet as ft
import flet.canvas as cv

from data.plan import Plan
from data.repository import RepositoryError
from i18n import tr
from logic.furniture import Piece
from logic.plan import (
    DEFAULT_ASPECT, ease, frame_size, image_size, floor_at, rect_from_taps, room_at, scene,
)
from screens.common import S, card, muted, secondary_button
from screens.furniture import drag_turn, turn_buttons
from screens.plan_dialogs import edit_room
from screens.plan_drawing import _rects, room_marks, room_solids, shapes
from screens.plan_state import PlanState, _enter


PROPERTY_TAB = 3
MAX_FRAME_WIDTH = 720
MAX_FRAME_HEIGHT = 520
FRAMES = 36
TURN_FRAMES = 14
FRAME_SECONDS = 0.033
_SHOWABLE = {".png", ".jpg", ".jpeg", ".gif", ".webp", ".bmp"}


def _floor_plan(app, plan_house) -> tuple[bytes | None, str]:
    """The newest floor plan image, or why there is none to show."""
    documents = [d for d in app.repo.property(plan_house).documents if d.kind == "floor_plan"]
    if not documents:
        return None, tr("No floor plan yet. Upload a photo or a scan of it.")
    images = [d for d in documents if PurePosixPath(d.name).suffix.lower() in _SHOWABLE]
    if not images:
        return None, tr("The floor plan is a PDF or another format that cannot be drawn on. "
                        "Upload it as a JPEG or PNG image.")
    try:
        data = app.repo.plan_image(plan_house, images[-1])
    except RepositoryError as error:
        return None, str(error)
    if not data:
        return None, tr("The floor plan image cannot be shown.")
    return data, ""


def _aspect(data: bytes | None) -> float:
    """Width of the floor plan image divided by its height."""
    size = image_size(data) if data else None
    return size[0] / size[1] if size else DEFAULT_ASPECT


def _furniture(app) -> list[Piece]:
    try:
        return app.repo.furniture(app.house.id)
    except RepositoryError:
        return []  # the plan is still useful without the furniture


def _viewer(app, plan: Plan, state: PlanState) -> ft.Control:
    data, problem = _floor_plan(app, state.house_id)
    aspect = _aspect(data)
    available = (app.page.width or 360) - (97 if getattr(app, "wide", False) else 0) - 72
    width, height = frame_size(aspect, max(240, min(MAX_FRAME_WIDTH, available)), MAX_FRAME_HEIGHT)
    if state.marking:
        state.three_d, state.t = False, 0.0

    image = ft.Image(
        src=data, width=width, height=height, fit=ft.BoxFit.FILL, opacity=1 - state.t,
        semantics_label=tr("Floor plan"),
    ) if data else None
    marks = room_marks(app, plan)
    pieces = _furniture(app)
    canvas = cv.Canvas(
        width=width, height=height,
        shapes=shapes(plan, width, height, state.t, data is not None, state.first, marks,
                      pieces, state.yaw),
    )

    def tapped(e):
        if e.local_position is None:
            return
        point = (e.local_position.x, e.local_position.y)
        if state.three_d:
            # A tap on a floor of the turned view goes into that room.
            index = floor_at(scene(_rects(plan.rooms), width, height, 1.0,
                                   room_solids(plan, pieces, width / height),
                                   yaw=state.yaw, steady=True), *point)
            if state.t == 1 and index is not None:
                _enter(app, plan.rooms[index])
            return
        if state.t:
            return
        if not state.marking:
            found = room_at(_rects(plan.rooms), point[0] / width, point[1] / height)
            if found is not None:
                edit_room(app, plan.rooms[found])
        elif state.first is None:
            state.first = point
            app.render()
        else:
            rect = rect_from_taps(state.first, point, width, height)
            state.first = None
            if rect is None:
                app.render()
                app.notify(tr("The two corners are too close. Tap them again."))
                return
            state.marking = False
            app.render()
            edit_room(app, None, rect)

    def redraw(moving: bool = False) -> None:
        draw(moving)
        try:
            canvas.update()
        except RuntimeError:  # not on a page
            pass

    def turn(amount):
        """A drag: drawn lightly until the mouse is released."""
        if not state.three_d or state.t != 1:
            return
        state.yaw = math.remainder(state.yaw + amount, math.tau)
        redraw(moving=True)

    async def glide(change: float, run: int) -> None:
        start = state.yaw
        for step in range(1, TURN_FRAMES + 1):
            if run != state.run:
                return
            state.yaw = math.remainder(start + change * ease(step / TURN_FRAMES), math.tau)
            redraw(moving=step < TURN_FRAMES)
            await asyncio.sleep(FRAME_SECONDS)

    def step_turn(amount):
        """A turn button: the model glides there instead of jumping."""
        if not state.three_d or state.t != 1:
            return
        change = -state.yaw if amount is None else amount
        state.run += 1
        run_task = getattr(app.page, "run_task", None)
        if run_task:
            run_task(glide, change, state.run)
        else:
            state.yaw = math.remainder(state.yaw + change, math.tau)
            redraw()

    turning = turn_buttons(step_turn)
    turning.visible = state.three_d
    turn_hint = muted(tr("Drag the house to turn it. Tap a room to go in."))
    turn_hint.visible = state.three_d

    touch = ft.GestureDetector(
        drag_interval=20, on_tap_up=tapped,
        on_horizontal_drag_update=lambda e: turn(drag_turn(e)),
        on_horizontal_drag_end=lambda e: redraw(),
        content=ft.Container(width=width, height=height, bgcolor=ft.Colors.TRANSPARENT),
    )
    frame = ft.Container(
        width=width, height=height, border_radius=8, clip_behavior=ft.ClipBehavior.HARD_EDGE,
        bgcolor=ft.Colors.SURFACE_CONTAINER,
        content=ft.Stack(
            width=width, height=height,
            controls=[*([image] if image else []), canvas, touch],
        ),
    )

    def draw(moving: bool = False) -> None:
        canvas.shapes = shapes(plan, width, height, state.t, data is not None, marks=marks,
                               pieces=pieces, yaw=state.yaw, moving=moving)
        if image:
            image.opacity = round(1 - state.t, 3)

    def toggle_text() -> str:
        return tr("Show flat plan") if state.three_d else tr("Show in 3D")

    async def animate(target: float, run: int) -> None:
        start = state.t
        for step in range(1, FRAMES + 1):
            await asyncio.sleep(FRAME_SECONDS)
            if run != state.run:
                return
            state.t = start + (target - start) * ease(step / FRAMES)
            draw()
            try:
                canvas.update()
                if image:
                    image.update()
            except RuntimeError:  # the screen was left while turning
                state.t = target
                return

    def toggle(e):
        state.three_d, state.marking, state.first = not state.three_d, False, None
        state.run += 1
        toggle_button.content = toggle_text()
        turning.visible = turn_hint.visible = state.three_d
        target = 1.0 if state.three_d else 0.0
        run_task = getattr(app.page, "run_task", None)
        if run_task:
            app.page.update()
            run_task(animate, target, state.run)
        else:
            state.t = target
            draw()
            app.page.update()

    toggle_button = secondary_button(toggle_text(), toggle, ft.Icons.VIEW_IN_AR_OUTLINED)
    toggle_button.disabled = not plan.rooms

    def mark(e):
        state.marking, state.first = not state.marking, None
        state.run += 1
        app.render()

    if state.marking:
        hint = (tr("Now tap the opposite corner.") if state.first
                else tr("Tap one corner of the room on the plan."))
    elif plan.rooms:
        hint = tr("Tap a room to edit it.")
    else:
        hint = tr("Mark each room with two taps on opposite corners.")

    rows: list[ft.Control] = []
    if problem:
        rows += [
            muted(problem),
            secondary_button(tr("Go to documents"), lambda e: _to_documents(app),
                             ft.Icons.UPLOAD_FILE),
        ]
    if data or plan.rooms:
        rows.append(ft.Row(alignment=ft.MainAxisAlignment.CENTER, controls=[frame]))
    if plan.rooms:
        rows += [turning, turn_hint]
    rows.append(muted(hint))
    buttons = [toggle_button]
    if data:
        buttons.append(secondary_button(
            tr("Cancel marking") if state.marking else tr("Mark a room"), mark,
            ft.Icons.CLOSE if state.marking else ft.Icons.CROP_DIN,
        ))
    buttons.append(secondary_button(
        tr("Add room with sliders"), lambda e: edit_room(app, None), ft.Icons.TUNE))
    rows.append(ft.Row(wrap=True, spacing=S, run_spacing=S, controls=buttons))
    return card(*rows)


def _to_documents(app) -> None:
    app.document_kind = "floor_plan"
    app.go(PROPERTY_TAB)
