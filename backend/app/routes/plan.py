"""Rooms drawn on the floor plan and what is recorded in them."""

from uuid import UUID

from fastapi import APIRouter
from supabase import Client

from app.routes.common import User, UserDb, database, every, one, require_role
from app.schemas.plan import (
    PlanItemRead,
    PlanItemWrite,
    PlanRead,
    PlanRoomRead,
    PlanRoomWrite,
)

router = APIRouter(prefix="/houses/{house_id}/plan", tags=["plan"])

WRONG_ROOM = {"23503": (422, "The room does not belong to this house")}


def _rows(db: Client, table: str, house_id: UUID, order: str) -> list[dict]:
    return every(
        lambda: db.table(table).select("*").eq("house_id", str(house_id)).order(order).order("id")
    )


def _add(db: Client, table: str, house_id: UUID, body, what: str) -> dict:
    with database(WRONG_ROOM):
        row = {"house_id": str(house_id), **body.model_dump(mode="json")}
        return one(db.table(table).insert(row).execute().data, what)


def _change(db: Client, table: str, house_id: UUID, item_id: UUID, user, body, what: str) -> dict:
    with database(WRONG_ROOM):
        require_role(db, house_id, user, "owner", "editor")
        query = db.table(table).update(body.model_dump(mode="json"))
        query = query.eq("house_id", str(house_id)).eq("id", str(item_id))
        return one(query.execute().data, what)


def _delete(db: Client, table: str, house_id: UUID, item_id: UUID, what: str) -> None:
    with database():
        query = db.table(table).delete().eq("house_id", str(house_id)).eq("id", str(item_id))
        one(query.execute().data, what)


@router.get("", response_model=PlanRead)
def read_plan(house_id: UUID, db: UserDb, user: User):
    with database():
        # A house that is not visible is "not found", not an empty plan.
        require_role(db, house_id, user, "owner", "editor", "viewer")
        return {
            "rooms": _rows(db, "plan_rooms", house_id, "name"),
            "items": _rows(db, "plan_items", house_id, "kind"),
        }


@router.post("/rooms", status_code=201, response_model=PlanRoomRead)
def add_room(house_id: UUID, body: PlanRoomWrite, db: UserDb):
    return _add(db, "plan_rooms", house_id, body, "Room")


@router.put("/rooms/{room_id}", response_model=PlanRoomRead)
def change_room(house_id: UUID, room_id: UUID, body: PlanRoomWrite, db: UserDb, user: User):
    return _change(db, "plan_rooms", house_id, room_id, user, body, "Room")


@router.delete("/rooms/{room_id}", status_code=204)
def delete_room(house_id: UUID, room_id: UUID, db: UserDb) -> None:
    """The database removes the room's records with it."""
    _delete(db, "plan_rooms", house_id, room_id, "Room")


@router.post("/items", status_code=201, response_model=PlanItemRead)
def add_item(house_id: UUID, body: PlanItemWrite, db: UserDb):
    return _add(db, "plan_items", house_id, body, "Record")


@router.put("/items/{item_id}", response_model=PlanItemRead)
def change_item(house_id: UUID, item_id: UUID, body: PlanItemWrite, db: UserDb, user: User):
    return _change(db, "plan_items", house_id, item_id, user, body, "Record")


@router.delete("/items/{item_id}", status_code=204)
def delete_item(house_id: UUID, item_id: UUID, db: UserDb) -> None:
    _delete(db, "plan_items", house_id, item_id, "Record")
