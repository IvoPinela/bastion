"""Suggestions of the local AI, without the model."""

from pathlib import Path
from uuid import uuid4

import pytest

from data.demo import demo_repository
from logic import pdf_image, vision
from logic.furniture import valid
from logic.placing import piece_from_photo, without_repeats

SEEN = {"kind": "sofa", "color": "#607d8b", "x1": 0.1, "y1": 0.3, "x2": 0.3, "y2": 0.6}


def test_photo_positions_follow_the_wall():
    at = {w: piece_from_photo(uuid4(), w, SEEN) for w in ("north", "east", "south", "west")}
    assert [(p.x, p.y, p.rotation) for p in at.values()] == [
        (0.2, 0.1, 0), (0.9, 0.2, 90), (0.8, 0.9, 180), (0.1, 0.8, 270)]
    assert all(valid(p) for p in at.values())
    assert without_repeats([at["north"], at["north"], at["east"]], []) == [at["north"], at["east"]]


def test_answers_of_the_model_are_checked(monkeypatch):
    plan = [
        {"label": "Room", "bbox_2d": [-5, 0, 500, 2000]},
        {"label": "Room", "bbox_2d": [500, 0, 900, 500]},
        {"label": "", "bbox_2d": [0, 0, 500, 500]},
        {"label": "Thin", "bbox_2d": [0, 0, 1, 500]},
        {"label": "Short", "bbox_2d": [0, 0]},
    ]
    monkeypatch.setattr(vision, "_ask", lambda *a: {"items": plan})
    assert vision.rooms_in(b"x") == [
        {"name": "Room", "x": 0.0, "y": 0.0, "w": 0.5, "h": 1.0},
        {"name": "Room 2", "x": 0.5, "y": 0.0, "w": 0.4, "h": 0.5},
    ]
    raw = {"kind": "sofa", "color": "#607d8b", "bbox_2d": [100, 300, 300, 600]}
    rows = [raw, {**raw, "kind": "rocket"}, {**raw, "bbox_2d": [100, 300, 50, 600]}]
    monkeypatch.setattr(vision, "_ask", lambda *a: {"items": rows, "floor_line": 700})
    assert vision.furniture_in(b"x", ["sofa"]) == [{**SEEN, "floor": 0.7}]
    monkeypatch.setattr(vision, "_ask", lambda *a: {"items": [raw]})
    assert vision.furniture_in(b"x", ["sofa"]) == [SEEN]


def test_depth_follows_the_floor_line_of_each_photo():
    def away(y2, foot):
        return piece_from_photo(uuid4(), "north", {**SEEN, "y2": y2, "floor": foot}).y

    assert away(0.78, 0.75) == 0.1  # just below the line: against the wall
    assert away(1.0, 0.75) > away(0.9, 0.75) > away(0.9, 0.85)


def test_demo_repository_uses_the_newest_photo_of_each_wall(monkeypatch):
    from attachment import Attachment, Kind

    repo = demo_repository()
    house = repo.list_houses()[0]
    room = repo.plan(house.id).rooms[0]
    for data in (b"old", b"new"):
        repo.add_photo(house.id, room.id, "north", Attachment("a.jpg", 3, Kind.IMAGE, data=data))
    asked = []
    monkeypatch.setattr(vision, "furniture_in", lambda image, kinds: asked.append(image) or [SEEN])
    assert repo.see_furniture(house.id, room.id) == [("north", SEEN)]
    assert asked == [b"new"]


def _pdf() -> bytes:
    from logic.export import pdf

    return pdf("Plan", [("Kitchen", ["3 x 4"])])


def test_pdf_floor_plan_gets_a_picture_next_to_it():
    from attachment import Attachment, Kind

    pytest.importorskip("pypdfium2")
    repo = demo_repository()
    house = repo.list_houses()[0]
    data = _pdf()
    repo.add_document(house.id, "floor_plan", Attachment("flat.pdf", len(data), Kind.PDF, data=data))
    pdf_document, picture = repo.property(house.id).documents[-2:]
    assert (pdf_document.name, picture.name) == ("flat.pdf", "flat.png")
    assert repo.plan_image(house.id, picture).startswith(b"\x89PNG")


def test_damaged_pdf_and_missing_library_render_nothing(monkeypatch):
    assert pdf_image.first_page_png(b"%PDF-1.4 broken") is None
    monkeypatch.setattr(pdf_image, "pypdfium2", None)
    assert pdf_image.first_page_png(_pdf()) is None


def test_backend_copies_are_the_same():
    root = Path(__file__).resolve().parents[2]
    for name in ("vision.py", "pdf_image.py"):
        assert (root / "client/logic" / name).read_bytes() == (
            root / "backend/app/services" / name).read_bytes()


def test_a_room_already_on_the_plan_is_recognised_by_its_place():
    from logic.placing import same_room

    assert same_room((0.0, 0.0, 0.5, 0.5), (0.02, 0.01, 0.5, 0.5))
    assert not same_room((0.0, 0.0, 0.5, 0.5), (0.5, 0.0, 0.5, 0.5))
