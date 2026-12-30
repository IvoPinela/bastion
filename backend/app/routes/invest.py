"""The renting scenario of a house: at most one record per house."""

from uuid import UUID

from fastapi import APIRouter

from app.routes.common import User, UserDb, database, one, require_role
from app.schemas.invest import RentalRead, RentalWrite

router = APIRouter(prefix="/houses/{house_id}/invest", tags=["invest"])
TABLE = "house_invest"


@router.get("", response_model=RentalRead | None)
def read_rental(house_id: UUID, db: UserDb, user: User):
    with database():
        # A house that is not visible is "not found", not one without figures.
        require_role(db, house_id, user, "owner", "editor", "viewer")
        rows = db.table(TABLE).select("*").eq("house_id", str(house_id)).execute().data
        return rows[0] if rows else None


@router.put("", response_model=RentalRead)
def write_rental(house_id: UUID, body: RentalWrite, db: UserDb, user: User):
    values = body.model_dump(mode="json")
    with database():
        require_role(db, house_id, user, "owner", "editor")
        table = db.table(TABLE)
        if table.select("*").eq("house_id", str(house_id)).execute().data:
            query = db.table(TABLE).update(values).eq("house_id", str(house_id))
        else:
            query = db.table(TABLE).insert({"house_id": str(house_id), **values})
        return one(query.execute().data, "Renting figures")


@router.delete("", status_code=204)
def delete_rental(house_id: UUID, db: UserDb, user: User) -> None:
    with database():
        require_role(db, house_id, user, "owner", "editor")
        query = db.table(TABLE).delete().eq("house_id", str(house_id))
        one(query.execute().data, "Renting figures")
