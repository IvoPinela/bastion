"""The signed-in person's own budget. Row Level Security keeps it private."""

from typing import Annotated

from fastapi import APIRouter, Body, HTTPException

from app.routes.common import User, UserDb, database, one
from app.schemas.budget import BudgetData
from app.services import vision

router = APIRouter(prefix="/budget", tags=["budget"])


@router.get("", response_model=BudgetData | None)
def read_budget(db: UserDb, user: User):
    with database():
        rows = db.table("user_budgets").select("*").eq("user_id", str(user.id)).execute().data
        return rows[0]["data"] if rows else None


@router.put("", response_model=BudgetData)
def write_budget(body: BudgetData, db: UserDb, user: User):
    data = body.model_dump(mode="json")
    mine = str(user.id)
    with database():
        found = db.table("user_budgets").select("*").eq("user_id", mine).execute().data
        if found:
            query = db.table("user_budgets").update({"data": data}).eq("user_id", mine)
        else:
            query = db.table("user_budgets").insert({"user_id": mine, "data": data})
        return one(query.execute().data, "Budget")["data"]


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
