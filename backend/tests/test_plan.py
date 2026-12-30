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
    db.tables.update(plan_rooms=[], plan_items=[])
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
