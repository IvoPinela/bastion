"""Factors of the property and condominium works of a house."""

from uuid import UUID

from fastapi import APIRouter

from app.routes.common import User, UserDb, database, every, one, require_role
from app.schemas.outlook import FactorsRead, FactorsWrite, WorkRead, WorkWrite

router = APIRouter(prefix="/houses/{house_id}/outlook", tags=["outlook"])


@router.get("/factors", response_model=FactorsRead | None)
def read_factors(house_id: UUID, db: UserDb, user: User):
    with database():
        require_role(db, house_id, user, "owner", "editor", "viewer")
        rows = db.table("house_factors").select("*").eq("house_id", str(house_id)).execute().data
        return rows[0] if rows else None


@router.put("/factors", response_model=FactorsRead)
def write_factors(house_id: UUID, body: FactorsWrite, db: UserDb, user: User):
    values = body.model_dump(mode="json")
    with database():
        require_role(db, house_id, user, "owner", "editor")
        found = db.table("house_factors").select("*").eq("house_id", str(house_id)).execute().data
        if found:
            query = db.table("house_factors").update(values).eq("house_id", str(house_id))
        else:
            query = db.table("house_factors").insert({"house_id": str(house_id), **values})
        return one(query.execute().data, "Factors")


@router.get("/works", response_model=list[WorkRead])
def read_works(house_id: UUID, db: UserDb, user: User):
    with database():
        require_role(db, house_id, user, "owner", "editor", "viewer")
        return every(
            lambda: db.table("condo_works").select("*").eq("house_id", str(house_id))
            .order("year").order("month").order("id")
        )


@router.post("/works", status_code=201, response_model=WorkRead)
def add_work(house_id: UUID, body: WorkWrite, db: UserDb, user: User):
    with database():
        require_role(db, house_id, user, "owner", "editor")
        row = {"house_id": str(house_id), **body.model_dump(mode="json")}
        return one(db.table("condo_works").insert(row).execute().data, "Work")


@router.delete("/works/{work_id}", status_code=204)
def delete_work(house_id: UUID, work_id: UUID, db: UserDb, user: User) -> None:
    with database():
        require_role(db, house_id, user, "owner", "editor")
        query = db.table("condo_works").delete().eq("house_id", str(house_id))
        one(query.eq("id", str(work_id)).execute().data, "Work")
