"""Floor plan: mark the rooms, record what is in them, and see them in 3D with their
colours and furniture."""

import asyncio
import math
from dataclasses import dataclass, replace
from datetime import date
from pathlib import PurePosixPath
from uuid import UUID

import flet as ft
import flet.canvas as cv

from attachment import Attachment, Kind
from data.plan import (
    ALL_KINDS, FEATURE_KINDS, FIRST_YEAR, ITEM_KINDS, LAST_YEAR, MAX_DETAIL, MAX_NAME,
    STATUSES, WORK_KINDS, Plan, PlanItem, PlanRoom,
)
from data.repository import RepositoryError
from i18n import tr
from logic.furniture import Piece, new_piece, solids
from logic.plan import (
    DEFAULT_ASPECT, Rect, clamp_rect, demo_plan_png, ease, frame_size, image_size,
    floor_at, rect_from_taps, room_at, scene,
)
from screens.suggestions import rooms_button
from screens.furniture import drag_turn, paint_scene, turn_buttons
from screens.room_photos import room_view
from screens.common import M, S, TOUCH, card, grid, heading, muted, secondary_button, title

PROPERTY_TAB = 3
MAX_FRAME_WIDTH = 720
MAX_FRAME_HEIGHT = 520
FRAMES = 36
TURN_FRAMES = 14
FRAME_SECONDS = 0.033
_SHOWABLE = {".png", ".jpg", ".jpeg", ".gif", ".webp", ".bmp"}

_INK = "#1F2933"
_DEVICE, _DEVICE_ALERT, _EQUIPMENT = "#00796B", "#C62828", "#EF6C00"
MAX_CHIPS = 3

_STATUS_ICONS = {"done": ft.Icons.CHECK_CIRCLE_OUTLINE, "planned": ft.Icons.SCHEDULE}


@dataclass
class PlanState:
    """What the screen remembers between renders."""

    house_id: UUID
    three_d: bool = False
    t: float = 0.0
    """How far the view has turned: 0 flat, 1 isometric."""
    yaw: float = 0.0
    """Extra turn of the 3D house, in radians."""
    room_yaw: float = 0.0
    """The same for the room being visited."""
    marking: bool = False
    first: tuple[float, float] | None = None
    """First corner tapped, in pixels of the frame."""
    inside: UUID | None = None
    """Room being visited through its photos."""
    wall: str = "north"
    run: int = 0
    """Changes when a new animation replaces the current one."""
    piece: UUID | None = None
    """Furniture selected in the room being visited."""
    entering: bool = False
    """True when the room has just been entered, to animate it."""


def _state(app) -> PlanState:
    state = getattr(app, "plan_state", None)
    if state is None or state.house_id != app.house.id:
        state = app.plan_state = PlanState(app.house.id)
    return state


# The drawing


def _rects(rooms) -> list[Rect]:
    return [Rect(r.x, r.y, r.w, r.h) for r in rooms]


def room_solids(plan: Plan, pieces, aspect: float) -> dict:
    """The solids of the furniture, by the position of its room in the plan."""
    found: dict = {}
    for index, room in enumerate(plan.rooms):
        rect = Rect(room.x, room.y, room.w, room.h)
        for number, piece in enumerate(pieces):
            if piece.room_id == room.id:
                found.setdefault(index, []).extend(
                    replace(s, tag=number)
                    for s in solids(piece, rect, aspect, room.width_cm))
    return found


def shapes(plan: Plan, width: int, height: int, t: float, over_image: bool,
           first: tuple[float, float] | None = None,
           marks: dict | None = None, pieces=(), yaw: float = 0.0,
           moving: bool = False) -> list[cv.Shape]:
    """``marks`` maps a room id to the (text, colour) of what is in that room."""
    furniture = room_solids(plan, pieces, width / height)
    drawn = scene(_rects(plan.rooms), width, height, t, furniture, yaw=yaw, steady=True)
    floor_opacity = (0.35 + 0.65 * t) if over_image else 1.0
    result = paint_scene(drawn, plan.rooms, t, floor_opacity, moving)
    labels = {index: (x, y) for index, x, y in drawn.labels}

    taken: list[tuple[float, float, float]] = []

    def pill(x, y, text, dot=None, bold=False):
        """A name on a white tag, kept inside the frame and off the other tags."""
        char, extra = (7.6, 16) if bold else (6.4, 14)
        extra += 11 if dot else 0
        most = max(int((width - extra - 4) / char), 4)
        if len(text) > most:
            text = text[:most - 1] + "…"
        wide = len(text) * char + extra
        x = min(max(x, wide / 2 + 2), width - wide / 2 - 2)

        def clear(at: float) -> bool:
            return all(abs(at - other_y) >= 20 or abs(x - other_x) >= (wide + other) / 2
                       for other_x, other_y, other in taken)

        y = min(max(y, 11), height - 11)
        y = next((at for step in (0, 20, -20, 40, -40, 60, -60)
                  if 11 <= (at := y + step) <= height - 11 and clear(at)), y)
        taken.append((x, y, wide))
        left = x - wide / 2
        for colour, style in ((ft.Colors.with_opacity(0.95, "#FFFFFF"), ft.PaintingStyle.FILL),
                              (ft.Colors.with_opacity(0.45, _INK), ft.PaintingStyle.STROKE)):
            result.append(cv.Rect(
                left, y - 10, wide, 20, border_radius=ft.BorderRadius.all(10),
                paint=ft.Paint(color=colour, style=style, stroke_width=1),
            ))
        if dot:
            result.append(cv.Circle(left + 10, y, 4, paint=ft.Paint(color=dot)))
        result.append(cv.Text(
            x + (5 if dot else 0), y, text, alignment=ft.Alignment.CENTER,
            style=ft.TextStyle(
                size=13 if bold else 11, color=_INK,
                weight=ft.FontWeight.W_700 if bold else ft.FontWeight.W_500,
            ),
        ))
        return x, y

    def label(index):
        room = plan.rooms[index]
        here = (marks or {}).get(room.id, [])
        count = len(plan.in_room(room.id))
        x, y = labels[index]
        if t and furniture.get(index):
            # Only dots beside the name: texts would cover the furniture.
            name = f"{room.name} ({count})" if count else room.name
            x, y = pill(x, y, name, bold=True)
            for place, (_, colour) in enumerate(here[:MAX_CHIPS]):
                result.append(cv.Circle(x - 8 * (min(len(here), MAX_CHIPS) - 1) + 16 * place,
                                        y + 16, 5, paint=ft.Paint(color=colour)))
            return
        shown = here[:MAX_CHIPS]
        y -= 10 * len(shown)
        pill(x, y, f"{room.name} ({count})" if count else room.name, bold=True)
        for line, (text, colour) in enumerate(shown, 1):
            more = f" +{len(here) - MAX_CHIPS}" if line == MAX_CHIPS < len(here) else ""
            pill(x, y + 20 * line, text[:18] + more, dot=colour)

    for index in labels:
        label(index)
    if first:
        result.append(cv.Circle(*first, 8, paint=ft.Paint(color=ft.Colors.RED_700)))
    return result


def room_marks(app, plan: Plan) -> dict:
    """Network devices and equipment of each plan room. A device belongs to the
    plan room with the same name as the house room it was assigned to."""
    by_name = {r.name.casefold(): r.id for r in plan.rooms}
    marks: dict = {}
    try:
        names = {r.id: r.name.casefold() for r in app.repo.list_rooms(app.house.id)}
        alerted = {a.device_id for a in app.repo.list_alerts(app.house.id)
                   if a.acknowledged_at is None}
        for device in app.repo.list_devices(app.house.id):
            room = by_name.get(names.get(device.room_id))
            if room:
                marks.setdefault(room, []).append((
                    device.name or device.hostname or device.ip or device.mac,
                    _DEVICE_ALERT if device.id in alerted else _DEVICE,
                ))
    except RepositoryError:
        pass  # the plan is still useful without the network devices
    for room in plan.rooms:
        for item in plan.in_room(room.id):
            kind = tr(ITEM_KINDS.get(item.kind, item.kind))
            short = kind.partition(" (")[2].rstrip(")") or kind  # "... (AQS)" is "AQS"
            marks.setdefault(room.id, []).append((short, _EQUIPMENT))
    return marks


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


# Dialogs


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


def _enter(app, room: PlanRoom) -> None:
    state = _state(app)
    state.inside, state.wall = room.id, "north"
    state.piece, state.entering, state.room_yaw = None, True, 0.0
    app.render()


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


# Demo


def seed_plan(repo, house_id: UUID) -> None:
    """Invented plan for the demo. Does nothing outside the in-memory repository."""
    keep = getattr(repo, "keep_plan_image", None)
    if keep is None:
        return
    rooms = {
        "Living room": Rect(0.04, 0.05, 0.52, 0.5),
        "Kitchen": Rect(0.56, 0.05, 0.40, 0.38),
        "Bathroom": Rect(0.56, 0.43, 0.40, 0.24),
        "Bedroom": Rect(0.04, 0.55, 0.52, 0.40),
        "Hall": Rect(0.56, 0.67, 0.40, 0.28),
    }
    data = demo_plan_png(list(rooms.values()))
    file = Attachment("floor_plan.png", len(data), Kind.IMAGE, data=data)
    repo.add_document(house_id, "floor_plan", file)
    keep(house_id, "floor_plan", file)
    ids = {
        name: repo.save_plan_room(house_id, PlanRoom(None, name, r.x, r.y, r.w, r.h)).id
        for name, r in rooms.items()
    }
    for name, wall, floor, width_cm in (
        ("Living room", "#FAF3E0", "#C8A27A", 460),
        ("Kitchen", "#FAFAFA", "#D7CCC8", 340),
        ("Bathroom", "#CDE7F0", "#B0BEC5", 300),
        ("Bedroom", "#E3E3E8", "#C8A27A", 420),
        ("Hall", "#FAF3E0", "#A1887F", 270),
    ):
        repo.save_room_style(house_id, ids[name], wall, floor, width_cm)
    _seed_furniture(repo, house_id, ids)
    for room, kind, detail, year, status in (
        ("Kitchen", "water_heater", "Gas water heater, 11 L", 2019, "done"),
        ("Kitchen", "window", "PVC, double glazing", 2025, "done"),
        ("Living room", "paint", "White, matte", 2023, "done"),
        ("Living room", "window", "Aluminium, single glazing", 0, ""),
        ("Bathroom", "plumbing", "Replace old pipes", 2027, "planned"),
        ("Bedroom", "paint", "Light grey", 2021, "done"),
        (None, "central_heating", "Radiators, gas boiler", 2015, "done"),
        (None, "electrics", "New distribution board", 2027, "planned"),
        (None, "attic", "Accessible, not insulated", 0, ""),
        (None, "parking", "Space 12, basement", 0, ""),
        (None, "insulation", "Front and back walls", 2028, "planned"),
        (None, "roof", "Tiles replaced", 2018, "done"),
        (None, "lift", "Serves all floors", 2022, "done"),
    ):
        repo.save_plan_item(
            house_id, PlanItem(None, kind, ids.get(room), detail, year, status))


# Room, kind, centre (fractions of the room), rotation, colour and, when not the
# standard ones, width, depth and height in centimetres.
_DEMO_FURNITURE = (
    ("Living room", "rug", 0.45, 0.5, 0, "#BF6B4A", 220, 160, 2),
    ("Living room", "sofa", 0.45, 0.14, 0, "#546E7A", 220, 90, 80),
    ("Living room", "table", 0.45, 0.48, 0, "#C8A27A", 110, 60, 45),
    ("Living room", "tv_unit", 0.45, 0.82, 180, "#6D4C41"),
    ("Living room", "shelf", 0.05, 0.45, 270, "#C8A27A"),
    ("Living room", "plant", 0.93, 0.1, 0, "#2E7D32"),
    ("Kitchen", "fridge", 0.1, 0.14, 0, "#CFD8DC"),
    ("Kitchen", "counter", 0.42, 0.13, 0, "#FAF3E0", 100, 60, 90),
    ("Kitchen", "oven", 0.66, 0.13, 0, "#B0BEC5"),
    ("Kitchen", "sink", 0.87, 0.13, 0, "#FAF3E0"),
    ("Kitchen", "table", 0.55, 0.7, 0, "#A1794F", 100, 70, 75),
    ("Kitchen", "chair", 0.34, 0.7, 270, "#6D4C41"),
    ("Kitchen", "chair", 0.76, 0.7, 90, "#6D4C41"),
    ("Bathroom", "bathtub", 0.29, 0.28, 0, "#FAFAFA", 165, 70, 55),
    ("Bathroom", "sink", 0.76, 0.2, 0, "#C8A27A", 70, 48, 85),
    ("Bathroom", "toilet", 0.92, 0.66, 90, "#FAFAFA"),
    ("Bedroom", "rug", 0.45, 0.6, 0, "#90CAF9", 240, 140, 2),
    ("Bedroom", "bed", 0.42, 0.44, 0, "#283593"),
    ("Bedroom", "box", 0.66, 0.11, 0, "#C8A27A", 45, 40, 50),
    ("Bedroom", "wardrobe", 0.07, 0.4, 270, "#D7CCC8"),
    ("Bedroom", "desk", 0.84, 0.8, 90, "#FAFAFA", 100, 55, 75),
    ("Hall", "shelf", 0.5, 0.12, 0, "#6D4C41", 100, 30, 90),
    ("Hall", "plant", 0.9, 0.8, 0, "#2E7D32"),
)


def _seed_furniture(repo, house_id: UUID, ids: dict) -> None:
    for room, kind, x, y, rotation, colour, *size in _DEMO_FURNITURE:
        piece = replace(new_piece(kind, ids[room]), x=x, y=y, rotation=rotation, color=colour)
        if size:
            piece = replace(piece, width=size[0], depth=size[1], height=size[2])
        repo.save_furniture(house_id, piece)
