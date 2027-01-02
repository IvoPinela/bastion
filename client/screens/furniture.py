"""Furnishing a room: the drawing of rooms and furniture, and the editor shown next
to the photos of the room. Nothing is rebuilt from the photos; the user adds the
pieces they see in them and picks matching colours."""

import asyncio
import math
from dataclasses import replace

import flet as ft
import flet.canvas as cv

from data.repository import RepositoryError
from i18n import tr
from logic.furniture import (
    COLORS, KINDS, MAX_ROOM_WIDTH, MAX_SIDE, MAX_TALL, MIN_ROOM_WIDTH, MIN_SIDE, ROOM_HEIGHT,
    Piece, footprint, is_color, new_piece, piece_at, placed, room_size, solids,
)
from logic.plan import (
    BACK_WALL, DEFAULT_ASPECT, Rect, Scene, ease, frame_size, scene, shade, solid_at,
)
from screens.common import M, S, TOUCH, card, heading, muted, secondary_button

FLOORS = ("#FFCC80", "#A5D6A7", "#90CAF9", "#F48FB1", "#CE93D8", "#80CBC4", "#FFF59D")
WALL = "#ECEFF1"
_WALL_LIGHT = {"north": 1.0, "west": 0.9, "east": 0.72, "south": 0.8}
_OUTLINE = "#37474F"
_INK = "#1F2933"
_SELECTED = "#00695C"
_NUDGE = 10
"""Centimetres moved by one tap on an arrow."""
_WHOLE = Rect(0, 0, 1, 1)


# Drawing


def path(points, color=None, *, stroke=0.0, gradient=None) -> cv.Path:
    """A closed outline: filled, or drawn when ``stroke`` gives a line width."""
    elements = [cv.Path.MoveTo(*points[0])]
    elements += [cv.Path.LineTo(*p) for p in points[1:]]
    elements.append(cv.Path.Close())
    style = ft.PaintingStyle.STROKE if stroke else ft.PaintingStyle.FILL
    return cv.Path(elements, paint=ft.Paint(
        color=color, gradient=gradient, style=style, stroke_width=stroke))


def _middle(a, b) -> tuple[float, float]:
    return (a[0] + b[0]) / 2, (a[1] + b[1]) / 2


_TILED = ("kitchen", "bath", "wc", "toilet", "laundry", "balcony", "cozinha", "banho",
          "lavandaria", "varanda", "terraço")
_WOOD, _TILE = "#C49A6C", "#CFD3D1"


def _between(a, b, share: float) -> tuple[float, float]:
    return a[0] + (b[0] - a[0]) * share, a[1] + (b[1] - a[1]) * share


def _dress_floor(points, tiled: bool, strength: float) -> list[cv.Shape]:
    """Boards or tiles on a floor, and the shade where it meets the walls. The view
    keeps parallel lines parallel, so dividing the edges places them exactly."""
    a, b, c, d = points
    step = 24 if tiled else 13
    joint = ft.Paint(color=ft.Colors.with_opacity(round(0.14 * strength, 3), "#000000"),
                     stroke_width=1)

    def lines(start, end, other_start, other_end) -> list[cv.Shape]:
        count = min(max(int(math.dist(start, end) / step), 2), 40)
        return [cv.Line(*_between(start, end, k / count),
                        *_between(other_start, other_end, k / count), paint=joint)
                for k in range(1, count)]

    shapes = lines(a, d, b, c)
    if tiled:
        shapes += lines(a, b, d, c)
    across, down = max(math.dist(a, b), 1.0), max(math.dist(a, d), 1.0)
    for inset, alpha in ((2, 0.14), (6, 0.08), (11, 0.04)):
        u, v = min(inset / across, 0.45), min(inset / down, 0.45)

        def at(x: float, y: float):
            return _between(_between(a, b, x), _between(d, c, x), y)

        shapes.append(path(
            [at(u, v), at(1 - u, v), at(1 - u, 1 - v), at(u, 1 - v)],
            ft.Colors.with_opacity(round(alpha * strength, 3), "#000000"), stroke=5))
    return shapes


def paint_scene(drawn: Scene, rooms, t: float, floor_opacity: float = 1.0,
                moving: bool = False) -> list[cv.Shape]:
    """The shapes of rooms and furniture. ``rooms`` are the plan rooms in the order
    given to ``scene``. While the model turns, ``moving`` leaves the fine detail out
    so that every frame is quick."""
    result: list[cv.Shape] = []
    edge = ft.Colors.with_opacity(0.55, _OUTLINE)
    if t > 0:  # soft shadow under the house, in two steps
        for reach, strength in ((1.0, 0.28),) if moving else ((1.0, 0.18), (0.5, 0.16)):
            for face in drawn.faces:
                if face.part == "floor":
                    result.append(path(
                        [(x + 14 * t * reach, y + 22 * t * reach) for x, y in face.points],
                        ft.Colors.with_opacity(round(strength * t, 3), "#000000")))
    for face in drawn.faces:
        points = face.points
        if face.part == "shadow":
            result.append(path(points, ft.Colors.with_opacity(0.22, "#000000")))
            continue
        if face.part == "solid":
            result.append(path(points, face.color))
            if t == 1 and not moving:  # outlines only when still, to keep the turn smooth
                result.append(path(points, ft.Colors.with_opacity(0.35, "#000000"), stroke=0.7))
            continue
        room = rooms[face.room]
        if face.part == "floor":
            tiled = any(word in getattr(room, "name", "").lower() for word in _TILED)
            base = room.floor_color or (_TILE if tiled else _WOOD)
            colors = [base, base]
            if t > 0:  # darker far from the eye
                colors = [shade(base, 1 - 0.22 * t), shade(base, 1 + 0.2 * t)]
            top, bottom = (points[0], points[2]) if t == 0 else (
                min(points, key=lambda p: p[1]), max(points, key=lambda p: p[1]))
            fill = ft.PaintLinearGradient(
                begin=top, end=bottom,
                colors=[ft.Colors.with_opacity(round(floor_opacity, 3), c) for c in colors])
            result.append(path(points, gradient=fill))
            if t > 0 and len(points) == 4 and not moving:
                result += _dress_floor(points, tiled, t)
        else:
            base = shade(room.wall_color or WALL, _WALL_LIGHT[face.part])
            fill = ft.PaintLinearGradient(
                begin=_middle(points[0], points[1]), end=_middle(points[3], points[2]),
                colors=[shade(base, 0.74), shade(base, 1.06)])
            result.append(path(points, gradient=fill))
        result.append(path(points, edge, stroke=1.0))
        if face.part != "floor":  # the light top edge of the wall
            result.append(cv.Line(*points[3], *points[2],
                                  paint=ft.Paint(color="#FFFFFF", stroke_width=3)))
            # The skirting board at the foot of the wall.
            result.append(cv.Line(*points[0], *points[1], paint=ft.Paint(
                color=ft.Colors.with_opacity(0.18, "#000000"), stroke_width=3)))
    return result


def room_scene(room, pieces: list[Piece], width: int, height: int, t: float,
               yaw: float = 0.0) -> Scene:
    """One room alone, in a frame with the proportions of the room. The ``tag`` of a
    solid face is the position of its piece in ``pieces``."""
    room_w = room.width_cm or room_size(_WHOLE, 1)[0]
    aspect = width / height
    inside = [replace(s, tag=i) for i, p in enumerate(pieces)
              for s in solids(p, _WHOLE, aspect, int(room_w))]
    # The same proportion between heights and floor as in the whole plan.
    walls = 0.58 * ROOM_HEIGHT * width / (room_w * BACK_WALL * max(width, height))
    return scene([_WHOLE], width, height, t, {0: inside}, walls=min(walls, 3.0), yaw=yaw,
                 steady=True)


def room_shapes(room, pieces: list[Piece], width: int, height: int, t: float,
                yaw: float = 0.0) -> list[cv.Shape]:
    return paint_scene(room_scene(room, pieces, width, height, t, yaw), [room], t)


TURN_STEP = math.pi / 8
"""One tap on a turn button, in radians."""
_DRAG_TURN = 0.012
"""Radians turned by each pixel dragged."""


def drag_turn(e) -> float:
    """How much a horizontal drag event turns the model."""
    delta = e.primary_delta
    if delta is None:
        delta = e.local_delta.x if e.local_delta else 0.0
    return delta * _DRAG_TURN


def turn_buttons(turn) -> ft.Row:
    """``turn(radians)`` turns by that much; ``turn(None)`` goes back to the start."""
    def button(icon, text: str, amount) -> ft.Control:
        return ft.IconButton(icon, tooltip=tr(text), width=TOUCH, height=TOUCH,
                             on_click=lambda e: turn(amount))

    return ft.Row(alignment=ft.MainAxisAlignment.CENTER, spacing=M, controls=[
        button(ft.Icons.ROTATE_LEFT, "Rotate the 3D view left", -TURN_STEP),
        button(ft.Icons.RESTART_ALT, "Reset the 3D view", None),
        button(ft.Icons.ROTATE_RIGHT, "Rotate the 3D view right", TURN_STEP),
    ])


def map_shapes(pieces: list[Piece], size: tuple[float, float], width: int, height: int,
               selected) -> list[cv.Shape]:
    """The room seen from above, to choose where each piece stands."""
    scale = width / size[0]
    result: list[cv.Shape] = []
    for piece in sorted(pieces, key=lambda p: (p.kind != "rug", p.id == selected)):
        left, top, w, d = (v * scale for v in footprint(piece, size))
        chosen = piece.id == selected
        result.append(cv.Rect(left, top, w, d, paint=ft.Paint(color=piece.color)))
        result.append(cv.Rect(left, top, w, d, paint=ft.Paint(
            color=_SELECTED if chosen else _OUTLINE, style=ft.PaintingStyle.STROKE,
            stroke_width=4 if chosen else 1)))
        back = {  # the side that was the back when the piece was added
            0: (left, top, left + w, top), 90: (left + w, top, left + w, top + d),
            180: (left, top + d, left + w, top + d), 270: (left, top, left, top + d),
        }[piece.rotation]
        result.append(cv.Line(*back, paint=ft.Paint(color=_INK, stroke_width=5)))
        label = tr(KINDS[piece.kind].name)[:max(3, int(w / 7))]
        half = len(label) * 3.3 + 3
        x, y = left + w / 2, top + d / 2
        result.append(cv.Rect(x - half, y - 8, 2 * half, 16, paint=ft.Paint(
            color=ft.Colors.with_opacity(0.85, "#FFFFFF"))))
        result.append(cv.Text(x, y, label, alignment=ft.Alignment.CENTER,
                              style=ft.TextStyle(size=11, color=_INK)))
    return result


def _light(color: str) -> bool:
    r, g, b = (int(color[i:i + 2], 16) for i in (1, 3, 5))
    return 0.299 * r + 0.587 * g + 0.114 * b > 140


def swatches(chosen: str, pick) -> ft.Row:
    """Colours to tap. The chosen one has a tick, so colour is not the only signal."""
    def swatch(color: str, name: str) -> ft.Control:
        here = color == chosen.upper()
        return ft.Container(
            width=TOUCH, height=TOUCH, border_radius=TOUCH // 2, bgcolor=color,
            alignment=ft.Alignment.CENTER, tooltip=tr(name), ink=True,
            border=ft.Border.all(3 if here else 1,
                                 ft.Colors.PRIMARY if here else ft.Colors.OUTLINE),
            on_click=lambda e: pick(color),
            content=ft.Icon(ft.Icons.CHECK, color="#000000" if _light(color) else "#FFFFFF")
            if here else None,
        )

    return ft.Row(wrap=True, spacing=S, run_spacing=S,
                  controls=[swatch(c, n) for c, n in COLORS.items()])


def _update(control) -> None:
    try:
        control.update()
    except RuntimeError:  # not on a page: in a test, or the screen was left
        pass


# Editor


class Editor:
    """Changes the furniture of one room in place, so the page does not scroll back
    to the top. ``state.piece`` keeps the selection between renders."""

    def __init__(self, app, state, room, aspect: float, width: int):
        self.app, self.state, self.room = app, state, room
        self.house_id = state.house_id
        self.size = room_size(Rect(room.x, room.y, room.w, room.h), aspect or DEFAULT_ASPECT,
                              room.width_cm)
        self.width = width
        self.problem = ""
        try:
            self.pieces = [p for p in app.repo.furniture(self.house_id) if p.room_id == room.id]
        except RepositoryError as error:
            self.pieces, self.problem = [], str(error)
        preview_w, preview_h = frame_size(self.size[0] / self.size[1], width, 360)
        self.preview = cv.Canvas(width=preview_w, height=preview_h, shapes=[])
        self.body = ft.Column(spacing=M, horizontal_alignment=ft.CrossAxisAlignment.STRETCH)
        self.map: cv.Canvas | None = None

    def controls(self, thumbnails: ft.Control | None = None) -> list[ft.Control]:
        self.thumbnails = thumbnails
        entering = getattr(self.state, "entering", False)
        self.state.entering = False
        run = getattr(self.app.page, "run_task", None)
        self.draw_preview(0.0 if entering and run else 1.0)
        if entering and run:
            run(self._grow)
        self.build()
        return [self.body]

    async def _grow(self) -> None:
        """The walls rise and the furniture pops up when the room is entered."""
        frames = 24
        for step in range(1, frames + 1):
            await asyncio.sleep(0.033)
            self.draw_preview(ease(step / frames))
            try:
                self.preview.update()
            except RuntimeError:
                return

    def draw_preview(self, t: float = 1.0) -> None:
        self.preview.shapes = room_shapes(
            self.room, self.pieces, self.preview.width, self.preview.height, t,
            getattr(self.state, "room_yaw", 0.0))

    def turn(self, amount: float | None) -> None:
        yaw = getattr(self.state, "room_yaw", 0.0)
        self.state.room_yaw = 0.0 if amount is None else math.remainder(yaw + amount, math.tau)
        self.draw_preview()
        _update(self.preview)

    def pick_at(self, x: float, y: float) -> None:
        """Select the piece seen at a point of the 3D view."""
        found = solid_at(room_scene(
            self.room, self.pieces, self.preview.width, self.preview.height, 1.0,
            getattr(self.state, "room_yaw", 0.0)), x, y)
        if found is not None:
            self.state.piece = self.pieces[found].id
            self.build()
            _update(self.body)

    def _turnable(self) -> ft.Control:
        width, height = self.preview.width, self.preview.height

        def tapped(e):
            if e.local_position is not None:
                self.pick_at(e.local_position.x, e.local_position.y)

        return ft.Container(width=width, height=height, content=ft.Stack(
            width=width, height=height, controls=[
                self.preview,
                ft.GestureDetector(
                    drag_interval=30, on_tap_up=tapped,
                    on_horizontal_drag_update=lambda e: self.turn(drag_turn(e)),
                    content=ft.Container(width=width, height=height,
                                         bgcolor=ft.Colors.TRANSPARENT),
                ),
            ]))

    # Data

    def selected(self) -> Piece | None:
        return next((p for p in self.pieces if p.id == self.state.piece), None)

    def save(self, piece: Piece, rebuild: bool = True) -> None:
        def act():
            saved = self.app.repo.save_furniture(self.house_id, placed(piece, self.size))
            if piece.id is None:
                self.pieces.append(saved)
            else:
                self.pieces = [saved if p.id == saved.id else p for p in self.pieces]
            self.state.piece = saved.id

        self.app.attempt(act)
        self.draw_preview()
        if rebuild:
            self.build()
        _update(self.preview)
        _update(self.body)

    def change(self, **values) -> None:
        piece = self.selected()
        if piece:
            self.save(replace(piece, **values))

    def add(self, kind: str) -> None:
        self.save(new_piece(kind, self.room.id))

    def move(self, dx: int, dy: int) -> None:
        piece = self.selected()
        if piece:
            self.change(x=min(max(piece.x + dx * _NUDGE / self.size[0], 0.0), 1.0),
                        y=min(max(piece.y + dy * _NUDGE / self.size[1], 0.0), 1.0))

    def tap(self, x: float, y: float) -> None:
        """``x`` and ``y`` are fractions of the room. A tap on a piece selects it;
        on the empty floor or a rug it moves the selected one there."""
        found = piece_at(self.pieces, self.size, x, y)
        current = self.selected()
        if found and (current is None or (found.id != current.id and found.kind != "rug")):
            self.state.piece = found.id
            self.build()
            _update(self.body)
        elif current:
            self.change(x=min(max(x, 0.0), 1.0), y=min(max(y, 0.0), 1.0))

    def delete(self) -> None:
        piece = self.selected()
        if not piece:
            return

        def act():
            self.app.repo.delete_furniture(self.house_id, piece.id)
            self.pieces = [p for p in self.pieces if p.id != piece.id]
            self.state.piece = None
            self.draw_preview()
            self.build()
            _update(self.preview)
            _update(self.body)

            def undo():
                self.app.repo.save_furniture(self.house_id, replace(piece, id=None))
                self.app.render()

            self.app.notify(tr("{0} deleted.", tr(KINDS[piece.kind].name)), undo)

        self.app.attempt(act)

    def paint_room(self, **values) -> None:
        def act():
            style = {"wall_color": self.room.wall_color, "floor_color": self.room.floor_color,
                     "width_cm": self.room.width_cm, **values}
            self.room = self.app.repo.save_room_style(self.house_id, self.room.id, **style)
            if "width_cm" in values:
                self.app.render()  # every size on screen changes

        self.app.attempt(act)
        self.draw_preview()
        self.build()
        _update(self.preview)
        _update(self.body)

    # Controls

    def build(self) -> None:
        add = ft.Dropdown(
            label=tr("Add a piece of furniture"), expand=True,
            options=[ft.DropdownOption(key=k, text=tr(v.name)) for k, v in KINDS.items()],
        )
        add.on_select = lambda e: self.add(add.value) if add.value else None
        items: list[ft.Control] = [
            heading(tr("Furniture")),
            muted(tr("Look at your photos, add each piece you see and match its colour.")),
        ]
        if self.problem:
            items.append(ft.Text(self.problem, color=ft.Colors.ERROR))
        if self.thumbnails:
            items.append(self.thumbnails)
        items += [
            ft.Row(alignment=ft.MainAxisAlignment.CENTER, controls=[self._turnable()]),
            turn_buttons(self.turn),
            muted(tr("Drag the model to turn it. Tap a piece to choose it.")),
            ft.Row(controls=[add]),
        ]
        if self.pieces:
            items += self._pieces()
        else:
            self.map = None
            items.append(muted(tr("This room has no furniture yet.")))
        self.body.controls = [card(*items), self._room_card()]

    def _pieces(self) -> list[ft.Control]:
        chips, seen = [], {}
        for piece in self.pieces:
            seen[piece.kind] = number = seen.get(piece.kind, 0) + 1
            name = tr(KINDS[piece.kind].name)

            def pick(e, piece_id=piece.id):
                self.state.piece = piece_id
                self.build()
                _update(self.body)

            chips.append(ft.Chip(
                label=ft.Text(f"{name} {number}" if number > 1 else name),
                selected=piece.id == self.state.piece, on_select=pick,
            ))
        width, height = frame_size(self.size[0] / self.size[1], self.width, 320)
        self.map = cv.Canvas(width=width, height=height, shapes=map_shapes(
            self.pieces, self.size, width, height, self.state.piece))

        def tapped(e):
            if e.local_position is not None:
                self.tap(e.local_position.x / width, e.local_position.y / height)

        plan = ft.Container(
            width=width, height=height, bgcolor=ft.Colors.SURFACE_CONTAINER,
            border=ft.Border.all(2, ft.Colors.OUTLINE),
            content=ft.Stack(width=width, height=height, controls=[
                self.map,
                ft.GestureDetector(on_tap_up=tapped, content=ft.Container(
                    width=width, height=height, bgcolor=ft.Colors.TRANSPARENT)),
            ]),
        )
        result: list[ft.Control] = [
            ft.Row(wrap=True, spacing=S, run_spacing=S, controls=chips),
            muted(tr("Seen from above. Tap a piece to choose it, then tap where it goes.")),
            ft.Row(alignment=ft.MainAxisAlignment.CENTER, controls=[plan]),
        ]
        piece = self.selected()
        if piece:
            result += self._panel(piece)
        return result

    def _panel(self, piece: Piece) -> list[ft.Control]:
        def arrow(icon, text, dx, dy):
            return ft.IconButton(icon, tooltip=tr(text), width=TOUCH, height=TOUCH,
                                 on_click=lambda e: self.move(dx, dy))

        def size(text: str, field: str, low: int, high: int) -> ft.Control:
            value = getattr(piece, field)
            label = muted(f"{tr(text)}: {value} cm")
            slider = ft.Slider(min=low, max=high, value=value, label="{value} cm",
                               round=0, divisions=high - low)

            def moving(e):
                number = round(slider.value)
                label.value = f"{tr(text)}: {number} cm"
                changed = replace(self.selected(), **{field: number})
                self.pieces = [changed if p.id == changed.id else p for p in self.pieces]
                self.draw_preview()
                _update(label)
                _update(self.preview)

            slider.on_change = moving
            slider.on_change_end = lambda e: self.change(**{field: round(slider.value)})
            return ft.Column(tight=True, spacing=0, controls=[label, slider])

        code = ft.TextField(label=tr("Colour code (#RRGGBB)"), value=piece.color, max_length=7)

        def typed(e):
            text = (code.value or "").strip()
            if is_color(text):
                self.change(color=text)
            else:
                code.error = tr("Use a code like {0}.", "#A1794F")
                _update(code)

        code.on_submit = typed
        return [
            ft.Row(wrap=True, spacing=S, alignment=ft.MainAxisAlignment.CENTER, controls=[
                arrow(ft.Icons.ARROW_BACK, "Move left", -1, 0),
                arrow(ft.Icons.ARROW_UPWARD, "Move up", 0, -1),
                arrow(ft.Icons.ARROW_DOWNWARD, "Move down", 0, 1),
                arrow(ft.Icons.ARROW_FORWARD, "Move right", 1, 0),
            ]),
            ft.Row(wrap=True, spacing=S, run_spacing=S, controls=[
                secondary_button(tr("Rotate 90°"),
                                 lambda e: self.change(rotation=(piece.rotation + 90) % 360),
                                 ft.Icons.ROTATE_90_DEGREES_CW_OUTLINED),
                secondary_button(tr("Duplicate"), lambda e: self.save(replace(
                    piece, id=None, x=min(piece.x + 0.1, 1.0), y=min(piece.y + 0.1, 1.0))),
                    ft.Icons.COPY_OUTLINED),
                secondary_button(tr("Remove piece"), lambda e: self.delete(),
                                 ft.Icons.DELETE_OUTLINE),
            ]),
            size("Width", "width", MIN_SIDE, MAX_SIDE),
            size("Depth", "depth", MIN_SIDE, MAX_SIDE),
            size("Height", "height", 1, MAX_TALL),
            muted(tr("Colour")),
            swatches(piece.color, lambda color: self.change(color=color)),
            code,
        ]

    def _room_card(self) -> ft.Control:
        metres = ft.TextField(
            label=tr("Width of the room in metres"),
            value=f"{self.size[0] / 100:g}", keyboard_type=ft.KeyboardType.PHONE,
        )

        def measured(e):
            try:
                number = round(float((metres.value or "").replace(",", ".")) * 100)
            except (ValueError, OverflowError):
                number = 0
            if not MIN_ROOM_WIDTH <= number <= MAX_ROOM_WIDTH:
                metres.error = tr("Use a width between {0} and {1} metres.",
                                  MIN_ROOM_WIDTH // 100, MAX_ROOM_WIDTH // 100)
                _update(metres)
            elif number != round(self.size[0]):
                self.paint_room(width_cm=number)

        metres.on_submit = metres.on_blur = measured
        return card(
            heading(tr("Walls, floor and size")),
            muted(tr("Wall colour")),
            swatches(self.room.wall_color, lambda c: self.paint_room(wall_color=c)),
            muted(tr("Floor colour")),
            swatches(self.room.floor_color, lambda c: self.paint_room(floor_color=c)),
            secondary_button(tr("Standard colours"),
                             lambda e: self.paint_room(wall_color="", floor_color=""),
                             ft.Icons.FORMAT_COLOR_RESET_OUTLINED),
            metres,
        )
