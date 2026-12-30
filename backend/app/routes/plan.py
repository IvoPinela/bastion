"""Rooms drawn on the floor plan, what is recorded in them, their photos and furniture."""

import time
from contextlib import suppress
from typing import Annotated
from uuid import UUID, uuid4

import httpx
from fastapi import APIRouter, Depends, HTTPException, Query, Response
from postgrest import APIError
from storage3.exceptions import StorageApiError
from supabase import Client

from app.routes.attachments import URL_SECONDS, file_body
from app.routes.common import User, UserDb, database, every, one, require_role
from app.schemas import SignedUrlRead
from app.schemas.plan import (
    FurnitureRead,
    FurnitureWrite,
    PhotoRead,
    PlanItemRead,
    PlanItemWrite,
    PlanRead,
    PlanRoomRead,
    PlanRoomWrite,
    RoomStyleWrite,
    Wall,
)
from app.services.files import detect_type, safe_name
from app.services.gmail_files import GmailError
from app.storage import Files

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
    """The database removes the room's records with it. Photos are removed by hand
    first, so no file is left behind."""
    with database():
        query = db.table("room_photos").select("id").eq("house_id", str(house_id))
        if query.eq("room_id", str(room_id)).execute().data:
            raise HTTPException(409, "Delete the photos of this room first")
    _delete(db, "plan_rooms", house_id, room_id, "Room")


@router.put("/rooms/{room_id}/style", response_model=PlanRoomRead)
def change_room_style(
    house_id: UUID, room_id: UUID, body: RoomStyleWrite, db: UserDb, user: User
):
    return _change(db, "plan_rooms", house_id, room_id, user, body, "Room")


@router.get("/furniture", response_model=list[FurnitureRead])
def read_furniture(house_id: UUID, db: UserDb, user: User):
    with database():
        require_role(db, house_id, user, "owner", "editor", "viewer")
        return _rows(db, "plan_furniture", house_id, "kind")


@router.post("/furniture", status_code=201, response_model=FurnitureRead)
def add_furniture(house_id: UUID, body: FurnitureWrite, db: UserDb):
    return _add(db, "plan_furniture", house_id, body, "Furniture")


@router.put("/furniture/{piece_id}", response_model=FurnitureRead)
def change_furniture(
    house_id: UUID, piece_id: UUID, body: FurnitureWrite, db: UserDb, user: User
):
    return _change(db, "plan_furniture", house_id, piece_id, user, body, "Furniture")


@router.delete("/furniture/{piece_id}", status_code=204)
def delete_furniture(house_id: UUID, piece_id: UUID, db: UserDb) -> None:
    _delete(db, "plan_furniture", house_id, piece_id, "Furniture")


@router.post("/items", status_code=201, response_model=PlanItemRead)
def add_item(house_id: UUID, body: PlanItemWrite, db: UserDb):
    return _add(db, "plan_items", house_id, body, "Record")


@router.put("/items/{item_id}", response_model=PlanItemRead)
def change_item(house_id: UUID, item_id: UUID, body: PlanItemWrite, db: UserDb, user: User):
    return _change(db, "plan_items", house_id, item_id, user, body, "Record")


@router.delete("/items/{item_id}", status_code=204)
def delete_item(house_id: UUID, item_id: UUID, db: UserDb) -> None:
    _delete(db, "plan_items", house_id, item_id, "Record")


PHOTO_TYPES = {"image/jpeg", "image/png", "image/webp"}


def _photo(db: Client, house_id: UUID, photo_id: UUID) -> dict:
    query = db.table("room_photos").select("*").eq("house_id", str(house_id))
    return one(query.eq("id", str(photo_id)).execute().data, "Photo")


@router.get("/photos", response_model=list[PhotoRead])
def read_photos(house_id: UUID, db: UserDb, user: User):
    with database():
        require_role(db, house_id, user, "owner", "editor", "viewer")
        return _rows(db, "room_photos", house_id, "storage_path")


@router.post("/rooms/{room_id}/photos", status_code=201, response_model=PhotoRead)
def upload_photo(
    house_id: UUID,
    room_id: UUID,
    db: UserDb,
    user: User,
    files: Files,
    data: Annotated[bytes, Depends(file_body)],
    filename: Annotated[str, Query(min_length=1, max_length=255)],
    wall: Wall,
):
    mime_type = detect_type(data) if data else None
    if mime_type not in PHOTO_TYPES:
        raise HTTPException(415, "Only JPEG, PNG and WebP photos are accepted")
    with database(WRONG_ROOM):
        require_role(db, house_id, user, "owner", "editor")
        query = db.table("plan_rooms").select("id").eq("house_id", str(house_id))
        one(query.eq("id", str(room_id)).execute().data, "Room")
        # Time ordered names, so the newest photo of a wall sorts last.
        stamp = f"{time.time_ns():020d}-{uuid4().hex[:8]}"
        path = f"{house_id}/documents/{stamp}-{safe_name(filename, mime_type)}"
        files.upload(path, data, mime_type, "Room photo")
        row = {"house_id": str(house_id), "room_id": str(room_id), "wall": wall,
               "storage_path": path, "mime_type": mime_type}
        try:
            return one(db.table("room_photos").insert(row).execute().data, "Photo")
        except (APIError, httpx.HTTPError):
            with suppress(StorageApiError, GmailError, httpx.HTTPError):
                files.remove([path])
            raise


@router.get("/photos/{photo_id}/url", response_model=SignedUrlRead)
def photo_url(house_id: UUID, photo_id: UUID, db: UserDb, files: Files, response: Response):
    with database():
        url = files.link(_photo(db, house_id, photo_id)["storage_path"], URL_SECONDS)
    response.headers["Cache-Control"] = "no-store"
    return {"url": url, "expires_in": URL_SECONDS}


@router.delete("/photos/{photo_id}", status_code=204)
def delete_photo(
    house_id: UUID, photo_id: UUID, db: UserDb, user: User, files: Files
) -> None:
    with database():
        require_role(db, house_id, user, "owner", "editor")
        files.remove([_photo(db, house_id, photo_id)["storage_path"]])
    _delete(db, "room_photos", house_id, photo_id, "Photo")
