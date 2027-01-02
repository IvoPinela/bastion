"""Expenses and their lines (US3).

The database has no multi-table transaction through this API, so a failed second
step is compensated by undoing the first.
"""

from contextlib import suppress
from uuid import UUID, uuid5

import httpx
from fastapi import APIRouter, HTTPException
from postgrest import APIError
from supabase import Client

from app.routes.common import User, UserDb, database, every, one, require_role
from app.schemas import ExpenseCreate, ExpenseLineCreate, ExpenseRead, ExpenseUpdate
from app.storage import Files

router = APIRouter(prefix="/houses/{house_id}/expenses", tags=["expenses"])

COLUMNS = "*,lines:expense_lines(*),attachments(*)"


def _read(db: Client, house_id: UUID, expense_id: UUID | str) -> dict:
    rows = (
        db.table("expenses")
        .select(COLUMNS)
        .eq("house_id", str(house_id))
        .eq("id", str(expense_id))
        .execute()
        .data
    )
    return one(rows, "Expense")


def _line_rows(house_id: UUID, expense_id: str, lines: list[ExpenseLineCreate]) -> list[dict]:
    return [
        {"house_id": str(house_id), "expense_id": expense_id, **line.model_dump(mode="json")}
        for line in lines
    ]


def _insert_once(db: Client, house_id: UUID, body: ExpenseCreate) -> dict:
    """An expense with an id from the sender: a repeat returns what the first one saved.

    The line ids come from the expense id, so two copies of the request running at
    once cannot both add lines, and an attempt that stopped after the header is
    completed by the next one.
    """
    expense_id = str(body.id)
    query = (db.table("expenses").select(COLUMNS)
             .eq("house_id", str(house_id)).eq("id", expense_id))
    found = query.execute().data
    if found and found[0]["lines"]:
        return found[0]
    if not found:
        header = {"house_id": str(house_id),
                  **body.model_dump(mode="json", exclude={"lines"})}
        try:
            db.table("expenses").insert(header).execute()
        except APIError as error:
            if error.code != "23505":
                raise
            # Saved meanwhile by another copy, or the id is taken in another house.
            if not query.execute().data:
                raise HTTPException(409, "This expense id is already in use") from None
    rows = _line_rows(house_id, expense_id, body.lines)
    for index, row in enumerate(rows):
        row["id"] = str(uuid5(body.id, str(index)))
    try:
        db.table("expense_lines").insert(rows).execute()
    except APIError as error:
        if error.code != "23505":
            if not found:
                with suppress(APIError, httpx.HTTPError):
                    db.table("expenses").delete().eq("id", expense_id).execute()
            raise
    # A lost answer (httpx error) leaves the header: the next attempt finishes it.
    return _read(db, house_id, expense_id)


def _delete_lines(db: Client, house_id: UUID, ids: list[str]) -> None:
    db.table("expense_lines").delete().eq("house_id", str(house_id)).in_("id", ids).execute()


def _replace_lines(
    db: Client, house_id: UUID, expense_id: str, lines: list[ExpenseLineCreate]
) -> None:
    """Add the new lines before removing the old ones, so none are ever lost."""
    old = (
        db.table("expense_lines")
        .select("id")
        .eq("house_id", str(house_id))
        .eq("expense_id", expense_id)
        .execute()
        .data
    )
    added = db.table("expense_lines").insert(_line_rows(house_id, expense_id, lines)).execute().data
    try:
        _delete_lines(db, house_id, [row["id"] for row in old])
    except (APIError, httpx.HTTPError):
        with suppress(APIError, httpx.HTTPError):
            _delete_lines(db, house_id, [row["id"] for row in added])
        raise


@router.get("", response_model=list[ExpenseRead])
def list_expenses(house_id: UUID, db: UserDb):
    """Newest first."""
    with database():
        return every(
            lambda: db.table("expenses")
            .select(COLUMNS)
            .eq("house_id", str(house_id))
            .order("spent_on", desc=True)
            .order("id")
        )


@router.get("/{expense_id}", response_model=ExpenseRead)
def get_expense(house_id: UUID, expense_id: UUID, db: UserDb):
    with database():
        return _read(db, house_id, expense_id)


@router.post("", status_code=201, response_model=ExpenseRead)
def create_expense(house_id: UUID, body: ExpenseCreate, db: UserDb):
    if body.id is not None:
        with database():
            return _insert_once(db, house_id, body)
    header = {"house_id": str(house_id),
              **body.model_dump(mode="json", exclude={"id", "lines"})}
    with database():
        expense_id = one(db.table("expenses").insert(header).execute().data, "Expense")["id"]
        try:
            rows = _line_rows(house_id, expense_id, body.lines)
            db.table("expense_lines").insert(rows).execute()
        except (APIError, httpx.HTTPError):
            with suppress(APIError, httpx.HTTPError):
                db.table("expenses").delete().eq("id", expense_id).execute()
            raise
        return _read(db, house_id, expense_id)


@router.patch("/{expense_id}", response_model=ExpenseRead)
def update_expense(house_id: UUID, expense_id: UUID, body: ExpenseUpdate, db: UserDb, user: User):
    """Only the fields sent change. ``lines``, if sent, replaces all of them."""
    changes = body.model_dump(mode="json", exclude_unset=True, exclude={"lines"})
    with database():
        require_role(db, house_id, user, "owner", "editor")
        _read(db, house_id, expense_id)
        if body.lines is not None:
            _replace_lines(db, house_id, str(expense_id), body.lines)
        if changes:
            db.table("expenses").update(changes).eq("house_id", str(house_id)).eq(
                "id", str(expense_id)
            ).execute()
        return _read(db, house_id, expense_id)


@router.delete("/{expense_id}", status_code=204)
def delete_expense(
    house_id: UUID, expense_id: UUID, db: UserDb, user: User, files: Files
) -> None:
    """The stored files are removed first; if that fails, the expense is kept."""
    with database():
        require_role(db, house_id, user, "owner", "editor")
        expense = _read(db, house_id, expense_id)
        files.remove([a["storage_path"] for a in expense["attachments"]])
        rows = (
            db.table("expenses")
            .delete()
            .eq("house_id", str(house_id))
            .eq("id", str(expense_id))
            .execute()
            .data
        )
        one(rows, "Expense")
