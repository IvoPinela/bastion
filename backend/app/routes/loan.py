"""The home loan of a house: at most one record per house."""

from uuid import UUID

from fastapi import APIRouter

from app.routes.common import User, UserDb, database, every, one, require_role
from app.schemas.loan import LoanChangeRead, LoanChangeWrite, LoanRead, LoanWrite

router = APIRouter(prefix="/houses/{house_id}/loan", tags=["loan"])
TABLE = "house_loan"


@router.get("", response_model=LoanRead | None)
def read_loan(house_id: UUID, db: UserDb, user: User):
    with database():
        # A house that is not visible is "not found", not one without a loan.
        require_role(db, house_id, user, "owner", "editor", "viewer")
        rows = db.table(TABLE).select("*").eq("house_id", str(house_id)).execute().data
        return rows[0] if rows else None


@router.put("", response_model=LoanRead)
def write_loan(house_id: UUID, body: LoanWrite, db: UserDb, user: User):
    values = body.model_dump(mode="json")
    with database():
        require_role(db, house_id, user, "owner", "editor")
        table = db.table(TABLE)
        if table.select("*").eq("house_id", str(house_id)).execute().data:
            query = db.table(TABLE).update(values).eq("house_id", str(house_id))
        else:
            query = db.table(TABLE).insert({"house_id": str(house_id), **values})
        return one(query.execute().data, "Loan")


@router.delete("", status_code=204)
def delete_loan(house_id: UUID, db: UserDb, user: User) -> None:
    with database():
        require_role(db, house_id, user, "owner", "editor")
        query = db.table(TABLE).delete().eq("house_id", str(house_id))
        one(query.execute().data, "Loan")


CHANGES = "loan_changes"


@router.get("/changes", response_model=list[LoanChangeRead])
def read_changes(house_id: UUID, db: UserDb, user: User):
    with database():
        require_role(db, house_id, user, "owner", "editor", "viewer")
        return every(
            lambda: db.table(CHANGES).select("*").eq("house_id", str(house_id))
            .order("on_date").order("id")
        )


@router.post("/changes", status_code=201, response_model=LoanChangeRead)
def add_change(house_id: UUID, body: LoanChangeWrite, db: UserDb, user: User):
    with database():
        require_role(db, house_id, user, "owner", "editor")
        row = {"house_id": str(house_id), **body.model_dump(mode="json")}
        return one(db.table(CHANGES).insert(row).execute().data, "Change")


@router.delete("/changes/{change_id}", status_code=204)
def delete_change(house_id: UUID, change_id: UUID, db: UserDb, user: User) -> None:
    with database():
        require_role(db, house_id, user, "owner", "editor")
        query = db.table(CHANGES).delete().eq("house_id", str(house_id)).eq("id", str(change_id))
        one(query.execute().data, "Change")
