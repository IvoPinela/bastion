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
    monkeypatch.setattr(vision, "_ask", lambda *a: [
        {"name": "Kitchen", "x1": -5, "y1": 0, "x2": 500, "y2": 2000},
        {"name": "", "x1": 0, "y1": 0, "x2": 500, "y2": 500},
        {"name": "Thin", "x1": 0, "y1": 0, "x2": 1, "y2": 500},
    ])
    assert vision.rooms_in(b"x") == [{"name": "Kitchen", "x": 0.0, "y": 0.0, "w": 0.5, "h": 1.0}]
    raw = {**SEEN, "x1": 100, "y1": 300, "x2": 300, "y2": 600}
    monkeypatch.setattr(vision, "_ask", lambda *a: [
        raw, {**raw, "kind": "rocket"}, {**raw, "x2": 50}])
    assert vision.furniture_in(b"x", ["sofa"]) == [SEEN]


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
