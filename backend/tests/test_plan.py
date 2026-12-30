"""Floor plan rooms and records. The policies are tested by supabase/tests/004_plan.sql."""

import pytest

from app.main import create_app
from app.routes import plan as routes
from tests.fake_supabase import api_error
from tests.test_api import api, base, db, house, ok  # noqa: F401

ROOM = {"name": "Kitchen", "x": 0.1, "y": 0.2, "w": 0.3, "h": 0.4}


@pytest.fixture
def plan(api, db, base):
    """The plan URL, with the new tables and their room foreign key in the fake."""
    db.tables.update(plan_rooms=[], plan_items=[], room_photos=[])
    check = db.check

    def checked(table, row):
        if table == "plan_items" and row.get("room_id") and not any(
            r["id"] == row["room_id"] and r["house_id"] == row["house_id"]
            for r in db.tables["plan_rooms"]
        ):
            raise api_error("23503")
        check(table, row)

    db.check = checked
    # Until main.py includes the router, the test does.
    if not any(getattr(r, "path", "").endswith("/plan") for r in create_app().routes):
        api.app.include_router(routes.router)
    return f"{base}/plan"


def test_rooms_and_records(api, plan):
    assert ok(api.get(plan)) == {"rooms": [], "items": []}
    room = ok(api.post(f"{plan}/rooms", json=ROOM), 201)
    moved = ok(api.put(f"{plan}/rooms/{room['id']}", json={**ROOM, "x": 0.5}))
    assert (moved["x"], moved["w"]) == (0.5, 0.3)
    item = ok(api.post(f"{plan}/items", json={
        "kind": "paint", "room_id": room["id"], "detail": " White ", "year": 2023}), 201)
    assert item["detail"] == "White"
    done = ok(api.put(f"{plan}/items/{item['id']}", json={
        "kind": "paint", "room_id": room["id"], "status": "done"}))
    assert done["status"] == "done"
    ok(api.post(f"{plan}/items", json={"kind": "insulation", "status": "planned"}), 201)
    read = ok(api.get(plan))
    assert len(read["rooms"]) == 1 and len(read["items"]) == 2
    ok(api.delete(f"{plan}/items/{item['id']}"), 204)
    ok(api.delete(f"{plan}/items/{item['id']}"), 404)
    ok(api.delete(f"{plan}/rooms/{room['id']}"), 204)
    ok(api.put(f"{plan}/rooms/{room['id']}", json=ROOM), 404)


@pytest.mark.parametrize("change", [
    {"x": 0.8}, {"y": -0.1}, {"w": 0}, {"w": 0.00001}, {"h": 2}, {"name": "  "}, {"extra": 1},
])
def test_bad_rooms_are_refused(api, plan, change):
    ok(api.post(f"{plan}/rooms", json={**ROOM, **change}), 422)


@pytest.mark.parametrize("body", [
    {"kind": "pool"}, {"kind": "roof", "year": 12}, {"kind": "roof", "status": "maybe"},
    {"kind": "roof", "detail": "x" * 201},
    {"kind": "roof", "room_id": "00000000-0000-0000-0000-000000000001"},
])
def test_bad_records_are_refused(api, plan, body):
    ok(api.post(f"{plan}/items", json=body), 422)


def test_viewers_read_but_do_not_write(api, db, house, plan):
    room = ok(api.post(f"{plan}/rooms", json=ROOM), 201)
    db.set_role(house["id"], "viewer")
    ok(api.get(plan))
    ok(api.post(f"{plan}/rooms", json=ROOM), 403)
    ok(api.put(f"{plan}/rooms/{room['id']}", json=ROOM), 403)
    ok(api.post(f"{plan}/items", json={"kind": "roof"}), 403)


def test_another_house_is_not_found(api, plan):
    ok(api.get("/houses/00000000-0000-0000-0000-000000000009/plan"), 404)


def test_room_photos(api, db, plan):
    room = ok(api.post(f"{plan}/rooms", json=ROOM), 201)
    png = b"\x89PNG\r\n\x1a\n" + bytes(40)
    upload = f"{plan}/rooms/{room['id']}/photos"
    ok(api.post(upload, params={"filename": "a.pdf", "wall": "north"}, content=b"%PDF-1.4"), 415)
    photo = ok(api.post(upload, params={"filename": "a.png", "wall": "north"}, content=png), 201)
    assert ok(api.get(f"{plan}/photos"))[0]["wall"] == "north"
    assert ok(api.get(f"{plan}/photos/{photo['id']}/url"))["url"]
    ok(api.delete(f"{plan}/rooms/{room['id']}"), 409)
    ok(api.delete(f"{plan}/photos/{photo['id']}"), 204)
    ok(api.delete(f"{plan}/rooms/{room['id']}"), 204)


PIECE = {"kind": "sofa", "x": 0.5, "y": 0.5, "width": 200, "depth": 90, "height": 80,
         "rotation": 90, "color": "#607d8b"}


def furnished(api, db, plan):
    db.tables["plan_furniture"] = []
    room = ok(api.post(f"{plan}/rooms", json=ROOM), 201)
    return room, {**PIECE, "room_id": room["id"]}


def test_furniture(api, db, plan):
    room, body = furnished(api, db, plan)
    piece = ok(api.post(f"{plan}/furniture", json=body), 201)
    assert piece["color"] == "#607D8B"
    moved = ok(api.put(f"{plan}/furniture/{piece['id']}", json={**body, "x": 0.2}))
    assert moved["x"] == 0.2
    assert len(ok(api.get(f"{plan}/furniture"))) == 1
    ok(api.delete(f"{plan}/furniture/{piece['id']}"), 204)
    ok(api.delete(f"{plan}/furniture/{piece['id']}"), 404)
    ok(api.put(f"{plan}/furniture/{piece['id']}", json=body), 404)


@pytest.mark.parametrize("change", [
    {"kind": "piano"}, {"x": 1.5}, {"width": 5}, {"depth": 601}, {"height": 0},
    {"rotation": 45}, {"color": "red"}, {"extra": 1},
])
def test_bad_furniture_is_refused(api, db, plan, change):
    _, body = furnished(api, db, plan)
    ok(api.post(f"{plan}/furniture", json={**body, **change}), 422)


def test_room_style(api, db, plan):
    room, _ = furnished(api, db, plan)
    url = f"{plan}/rooms/{room['id']}/style"
    styled = ok(api.put(url, json={"wall_color": "#faf3e0", "width_cm": 400}))
    assert (styled["wall_color"], styled["floor_color"], styled["width_cm"]) == (
        "#FAF3E0", "", 400)
    # Renaming the room keeps its colours.
    assert ok(api.put(f"{plan}/rooms/{room['id']}", json=ROOM))["wall_color"] == "#FAF3E0"
    ok(api.put(url, json={"wall_color": "red"}), 422)
    ok(api.put(url, json={"width_cm": 20}), 422)


def test_viewers_do_not_furnish(api, db, house, plan):
    room, body = furnished(api, db, plan)
    piece = ok(api.post(f"{plan}/furniture", json=body), 201)
    db.set_role(house["id"], "viewer")
    ok(api.get(f"{plan}/furniture"))
    ok(api.post(f"{plan}/furniture", json=body), 403)
    ok(api.put(f"{plan}/furniture/{piece['id']}", json=body), 403)
    ok(api.put(f"{plan}/rooms/{room['id']}/style", json={"width_cm": 400}), 403)
    assert ok(api.delete(f"{plan}/furniture/{piece['id']}"), 404) is not None
    assert len(db.tables["plan_furniture"]) == 1
