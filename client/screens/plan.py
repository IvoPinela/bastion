"""Floor plan: mark the rooms, record what is in them, and see them in 3D."""

import asyncio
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
from logic.plan import (
    DEFAULT_ASPECT, Rect, clamp_rect, demo_plan_png, ease, frame_size, image_size,
    rect_from_taps, room_at, scene,
)
from screens.common import M, S, TOUCH, card, grid, heading, muted, secondary_button, title

PROPERTY_TAB = 3
MAX_FRAME_WIDTH = 720
MAX_FRAME_HEIGHT = 520
FRAMES = 24
FRAME_SECONDS = 0.033
_SHOWABLE = {".png", ".jpg", ".jpeg", ".gif", ".webp", ".bmp"}

_FLOORS = ("#FFCC80", "#A5D6A7", "#90CAF9", "#F48FB1", "#CE93D8", "#80CBC4", "#FFF59D")
_WALLS = {"north": "#ECEFF1", "west": "#CFD8DC", "east": "#90A4AE", "south": "#A7B9C2"}
_WALL_TOP = "#FFFFFF"
_OUTLINE = "#37474F"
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
    marking: bool = False
    first: tuple[float, float] | None = None
    """First corner tapped, in pixels of the frame."""
    run: int = 0
    """Changes when a new animation replaces the current one."""


def _state(app) -> PlanState:
    state = getattr(app, "plan_state", None)
    if state is None or state.house_id != app.house.id:
        state = app.plan_state = PlanState(app.house.id)
    return state


# The drawing


def _rects(rooms) -> list[Rect]:
    return [Rect(r.x, r.y, r.w, r.h) for r in rooms]


def shapes(plan: Plan, width: int, height: int, t: float, over_image: bool,
           first: tuple[float, float] | None = None,
           marks: dict | None = None) -> list[cv.Shape]:
    """``marks`` maps a room id to the (text, colour) of what is in that room."""
    drawn = scene(_rects(plan.rooms), width, height, t)
    floor_opacity = (0.35 + 0.65 * t) if over_image else 1.0
    result: list[cv.Shape] = []
    labels = {index: (x, y) for index, x, y in drawn.labels}

    def path(points, style, color, stroke=0.0):
        elements = [cv.Path.MoveTo(*points[0])]
        elements += [cv.Path.LineTo(*p) for p in points[1:]]
        elements.append(cv.Path.Close())
        return cv.Path(elements, paint=ft.Paint(color=color, style=style, stroke_width=stroke))

    def pill(x, y, text, dot=None, bold=False):
        wide = len(text) * 6.4 + 14 + (11 if dot else 0)
        left = x - wide / 2
        result.append(cv.Rect(
            left, y - 9, wide, 18, border_radius=ft.BorderRadius.all(9),
            paint=ft.Paint(color=ft.Colors.with_opacity(0.92, "#FFFFFF")),
        ))
        if dot:
            result.append(cv.Circle(left + 10, y, 4, paint=ft.Paint(color=dot)))
        result.append(cv.Text(
            x + (5 if dot else 0), y, text, alignment=ft.Alignment.CENTER,
            style=ft.TextStyle(
                size=12 if bold else 11, color=_INK,
                weight=ft.FontWeight.W_700 if bold else ft.FontWeight.W_500,
            ),
        ))

    def label(index):
        room = plan.rooms[index]
        here = (marks or {}).get(room.id, [])
        count = len(plan.in_room(room.id))
        x, y = labels[index]
        shown = here[:MAX_CHIPS]
        y -= 10 * len(shown)
        pill(x, y, f"{room.name} ({count})" if count else room.name, bold=True)
        for line, (text, colour) in enumerate(shown, 1):
            more = f" +{len(here) - MAX_CHIPS}" if line == MAX_CHIPS < len(here) else ""
            pill(x, y + 20 * line, text[:18] + more, dot=colour)

    # A soft shadow under the house gives the turned view some depth.
    if t > 0:
        for face in drawn.faces:
            if face.part == "floor":
                result.append(path(
                    [(x + 10 * t, y + 16 * t) for x, y in face.points],
                    ft.PaintingStyle.FILL, ft.Colors.with_opacity(round(0.28 * t, 3), "#000000"),
                ))

    for face in drawn.faces:
        if face.part == "floor":
            color = _FLOORS[face.room % len(_FLOORS)]
            fill = ft.Colors.with_opacity(round(floor_opacity, 3), color)
        else:
            fill = _WALLS[face.part]
        result.append(path(face.points, ft.PaintingStyle.FILL, fill))
        result.append(path(face.points, ft.PaintingStyle.STROKE,
                           ft.Colors.with_opacity(0.55, _OUTLINE), 1.0))
        if face.part != "floor":  # the light top edge of the wall
            result.append(cv.Line(*face.points[3], *face.points[2],
                                  paint=ft.Paint(color=_WALL_TOP, stroke_width=3)))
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


def _viewer(app, plan: Plan, state: PlanState) -> ft.Control:
    data, problem = _floor_plan(app, state.house_id)
    size = image_size(data) if data else None
    aspect = size[0] / size[1] if size else DEFAULT_ASPECT
    available = (app.page.width or 360) - (97 if getattr(app, "wide", False) else 0) - 72
    width, height = frame_size(aspect, max(240, min(MAX_FRAME_WIDTH, available)), MAX_FRAME_HEIGHT)
    if state.marking:
        state.three_d, state.t = False, 0.0

    image = ft.Image(
        src=data, width=width, height=height, fit=ft.BoxFit.FILL, opacity=1 - state.t,
        semantics_label=tr("Floor plan"),
    ) if data else None
    marks = room_marks(app, plan)
    canvas = cv.Canvas(
        width=width, height=height,
        shapes=shapes(plan, width, height, state.t, data is not None, state.first, marks),
    )

    def tapped(e):
        if state.three_d or state.t or e.local_position is None:
            return
        point = (e.local_position.x, e.local_position.y)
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

    touch = ft.GestureDetector(
        on_tap_up=tapped,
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

    def draw() -> None:
        canvas.shapes = shapes(plan, width, height, state.t, data is not None, marks=marks)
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
            app.repo.delete_plan_room(house_id, room.id)
            app.render()

            def undo():
                again = app.repo.save_plan_room(house_id, replace(room, id=None))
                for item in items:
                    app.repo.save_plan_item(house_id, replace(item, id=None, room_id=again.id))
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


def _room_card(app, plan: Plan, room: PlanRoom) -> ft.Control:
    rows = [_item_row(app, ITEM_KINDS, i) for i in plan.in_room(room.id)]
    return card(
        heading(room.name),
        *(rows or [muted(tr("Nothing recorded in this room yet."))]),
        ft.Row(wrap=True, spacing=S, run_spacing=S, controls=[
            secondary_button(tr("Add record"),
                             lambda e: edit_item(app, ITEM_KINDS, room_id=room.id), ft.Icons.ADD),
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


def plan_view(app) -> list[ft.Control]:
    plan = app.repo.plan(app.house.id)
    state = _state(app)
    if not plan.rooms:
        state.three_d, state.t = False, 0.0
    return [
        title(tr("Floor plan")),
        _viewer(app, plan, state),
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
