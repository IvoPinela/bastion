"""The shapes of the flat and 3D plan, and the marks of what is in each room."""

from dataclasses import replace

import flet as ft
import flet.canvas as cv

from data.plan import ITEM_KINDS, Plan
from data.repository import RepositoryError
from i18n import tr
from logic.furniture import solids
from logic.plan import Rect, scene
from screens.furniture import paint_scene


_INK = "#1F2933"
_DEVICE, _DEVICE_ALERT, _EQUIPMENT = "#00796B", "#C62828", "#EF6C00"
MAX_CHIPS = 3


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
