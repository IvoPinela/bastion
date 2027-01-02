"""The signed-in person's own budget. Row Level Security keeps it private."""

from typing import Annotated

from fastapi import APIRouter, Body, HTTPException

from app.routes.common import User, UserDb, database
from app.schemas.budget import BudgetDocument
from app.services import vision

router = APIRouter(prefix="/budget", tags=["budget"])


CHANGED = ("The budget was changed on another device. "
           "The latest one was loaded; check it and try again.")
OUTDATED = "The budget cannot be saved until the database is updated"


def _document(row: dict) -> dict:
    # Without the column (migration not applied) reading works and saving is refused.
    return {**row["data"], "version": row.get("version", 1)}


@router.get("", response_model=BudgetDocument | None)
def read_budget(db: UserDb, user: User):
    with database():
        rows = db.table("user_budgets").select("*").eq("user_id", str(user.id)).execute().data
        return _document(rows[0]) if rows else None


@router.put("", response_model=BudgetDocument)
def write_budget(body: BudgetDocument, db: UserDb, user: User):
    """Saves only over the version the sender had read. The check is part of the
    write itself (one UPDATE, or the primary key on the first save), so two devices
    saving at once cannot both succeed."""
    data = body.model_dump(mode="json", exclude={"version", "applied"})
    if body.applied is not None:
        data["applied"] = [str(item) for item in body.applied]
    mine = str(user.id)
    with database({"23505": (409, CHANGED), "42703": (503, OUTDATED)}):
        if body.version:
            if body.applied is None:
                # The version check below refuses the save if this is already stale.
                rows = db.table("user_budgets").select("*").eq("user_id", mine).execute().data
                if rows and "applied" in rows[0]["data"]:
                    data["applied"] = rows[0]["data"]["applied"]
            query = (db.table("user_budgets").update({"data": data})
                     .eq("user_id", mine).eq("version", body.version))
        else:
            query = db.table("user_budgets").insert({"user_id": mine, "data": data})
        rows = query.execute().data
    if not rows:
        raise HTTPException(409, CHANGED)
    return _document(rows[0])


@router.post("/statement-image")
def read_statement_image(
    user: User, image: Annotated[bytes, Body(media_type="application/octet-stream")]
) -> dict:
    """Lines of text seen in a screenshot. Nothing is saved; the owner checks them."""
    if len(image) > 10_000_000 or not image.startswith((b"\x89PNG", b"\xff\xd8")):
        raise HTTPException(422, "Send a PNG or JPEG picture of up to 10 MB")
    try:
        return {"text": vision.lines_in(image)}
    except vision.VisionError as error:
        raise HTTPException(503, str(error)) from None
