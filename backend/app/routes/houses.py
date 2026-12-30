"""Houses, rooms and materials (US1, US2)."""

from uuid import UUID

from fastapi import APIRouter, HTTPException, Response, status

from app.routes.common import User, UserDb, database, every, one, require_role
from app.schemas import (
    HouseCreate,
    HouseRead,
    HouseUpdate,
    MaterialCreate,
    MaterialRead,
    RoomCreate,
    RoomRead,
    RoomUpdate,
)
from app.storage import Files

router = APIRouter()

ROOM_EXISTS = {"23505": (409, "A room with this name already exists.")}


# --- Houses ----------------------------------------------------------------------


@router.get("/houses", response_model=list[HouseRead], tags=["houses"])
def list_houses(db: UserDb):
    with database():
        return every(lambda: db.table("houses").select("*").order("created_at").order("id"))


@router.post("/houses", status_code=201, response_model=HouseRead, tags=["houses"])
def create_house(body: HouseCreate, db: UserDb):
    """The database makes the creator the owner."""
    with database():
        return one(db.table("houses").insert(body.model_dump(mode="json")).execute().data, "House")


@router.patch("/houses/{house_id}", response_model=HouseRead, tags=["houses"])
def update_house(house_id: UUID, body: HouseUpdate, db: UserDb):
    changes = body.model_dump(mode="json", exclude_unset=True)
    with database():
        rows = db.table("houses").update(changes).eq("id", str(house_id)).execute().data
    return one(rows, "House")


@router.delete("/houses/{house_id}", status_code=204, tags=["houses"])
def delete_house(house_id: UUID, db: UserDb, user: User, files: Files) -> None:
    """Owner only. The files go first: afterwards nobody would have access to them."""
    with database():
        require_role(db, house_id, user, "owner")
        attachments = every(
            lambda: db.table("attachments")
            .select("storage_path")
            .eq("house_id", str(house_id))
            .order("storage_path")
        )
        documents = every(
            lambda: db.table("house_documents")
            .select("storage_path")
            .eq("house_id", str(house_id))
            .order("storage_path")
        )
        photos = every(
            lambda: db.table("tenant_files")
            .select("storage_path")
            .eq("house_id", str(house_id))
            .order("storage_path")
        )
        files.remove([a["storage_path"] for a in attachments + documents + photos])
        one(db.table("houses").delete().eq("id", str(house_id)).execute().data, "House")


# --- Rooms -----------------------------------------------------------------------


@router.get("/houses/{house_id}/rooms", response_model=list[RoomRead], tags=["rooms"])
def list_rooms(house_id: UUID, db: UserDb):
    with database():
        return every(
            lambda: db.table("rooms")
            .select("*")
            .eq("house_id", str(house_id))
            .order("name")
            .order("id")
        )


@router.post(
    "/houses/{house_id}/rooms", status_code=201, response_model=RoomRead, tags=["rooms"]
)
def create_room(house_id: UUID, body: RoomCreate, db: UserDb):
    row = {"house_id": str(house_id), **body.model_dump(mode="json")}
    with database(ROOM_EXISTS):
        return one(db.table("rooms").insert(row).execute().data, "Room")


@router.patch("/houses/{house_id}/rooms/{room_id}", response_model=RoomRead, tags=["rooms"])
def update_room(house_id: UUID, room_id: UUID, body: RoomUpdate, db: UserDb):
    changes = body.model_dump(mode="json", exclude_unset=True)
    with database(ROOM_EXISTS):
        rows = (
            db.table("rooms")
            .update(changes)
            .eq("house_id", str(house_id))
            .eq("id", str(room_id))
            .execute()
            .data
        )
    return one(rows, "Room")


@router.delete("/houses/{house_id}/rooms/{room_id}", status_code=204, tags=["rooms"])
def delete_room(house_id: UUID, room_id: UUID, db: UserDb) -> None:
    """Refused while expenses use the room."""
    in_use = {"23503": (409, "The room cannot be deleted because it is in use.")}
    with database(in_use):
        lines = every(
            lambda: db.table("expense_lines")
            .select("id,expense_id")
            .eq("house_id", str(house_id))
            .eq("room_id", str(room_id))
            .order("id")
        )
        used = len({line["expense_id"] for line in lines})
        if used:
            raise HTTPException(
                status.HTTP_409_CONFLICT,
                "The room cannot be deleted because "
                f"{used} expense{'s use' if used > 1 else ' uses'} it. "
                "Delete those expenses first.",
            )
        rows = (
            db.table("rooms")
            .delete()
            .eq("house_id", str(house_id))
            .eq("id", str(room_id))
            .execute()
            .data
        )
        one(rows, "Room")


# --- Materials -------------------------------------------------------------------


def _materials(db, house_id: UUID) -> list[dict]:
    return every(
        lambda: db.table("materials")
        .select("*")
        .eq("house_id", str(house_id))
        .order("name")
        .order("id")
    )


@router.get(
    "/houses/{house_id}/materials", response_model=list[MaterialRead], tags=["materials"]
)
def list_materials(house_id: UUID, db: UserDb):
    with database():
        return _materials(db, house_id)


@router.post(
    "/houses/{house_id}/materials",
    status_code=201,
    response_model=MaterialRead,
    tags=["materials"],
)
def create_material(house_id: UUID, body: MaterialCreate, db: UserDb, response: Response):
    """Return the material with this name (200), creating it if needed (201)."""
    with database():
        for material in _materials(db, house_id):
            if material["name"].strip().casefold() == body.name.casefold():
                response.status_code = status.HTTP_200_OK
                return material
        row = {"house_id": str(house_id), "name": body.name}
        return one(db.table("materials").insert(row).execute().data, "Material")


@router.patch(
    "/houses/{house_id}/materials/{material_id}",
    response_model=MaterialRead,
    tags=["materials"],
)
def update_material(house_id: UUID, material_id: UUID, body: MaterialCreate, db: UserDb):
    with database():
        rows = (
            db.table("materials")
            .update({"name": body.name})
            .eq("house_id", str(house_id))
            .eq("id", str(material_id))
            .execute()
            .data
        )
    return one(rows, "Material")


@router.delete(
    "/houses/{house_id}/materials/{material_id}", status_code=204, tags=["materials"]
)
def delete_material(house_id: UUID, material_id: UUID, db: UserDb) -> None:
    in_use = {"23503": (409, "The material cannot be deleted because expenses use it.")}
    with database(in_use):
        rows = (
            db.table("materials")
            .delete()
            .eq("house_id", str(house_id))
            .eq("id", str(material_id))
            .execute()
            .data
        )
        one(rows, "Material")
