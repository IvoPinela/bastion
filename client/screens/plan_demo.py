"""Invented floor plan, records and furniture for the demo."""

from dataclasses import replace
from uuid import UUID

from attachment import Attachment, Kind
from i18n import tr
from data.plan import PlanItem, PlanRoom
from logic.furniture import new_piece
from logic.plan import Rect, demo_plan_png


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
        name: repo.save_plan_room(house_id, PlanRoom(None, tr(name), r.x, r.y, r.w, r.h)).id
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
            house_id, PlanItem(None, kind, ids.get(room), tr(detail), year, status))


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
