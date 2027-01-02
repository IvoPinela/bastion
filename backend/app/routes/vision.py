"""Suggestions of the AI running on this computer. Nothing is saved here."""

from typing import Annotated
from uuid import UUID

from fastapi import APIRouter, Depends, HTTPException, Query

from app.routes.attachments import file_body
from app.routes.common import User, UserDb, database, one, require_role
from app.services import pdf_image, vision
from app.services.files import detect_type
from app.storage import Files

router = APIRouter(prefix="/houses/{house_id}/vision", tags=["vision"])


def _content(files, path: str) -> bytes:
    data = files.download(path)
    if not data:
        raise HTTPException(404, "File not found")
    return data


@router.post("/invoice")
def read_invoice(
    house_id: UUID, db: UserDb, user: User, data: Annotated[bytes, Depends(file_body)]
) -> dict:
    """What an invoice says. The picture is not kept and nothing is saved."""
    with database():
        require_role(db, house_id, user, "owner", "editor")
    kind = detect_type(data)
    if kind == "application/pdf":
        data = pdf_image.first_page_png(data)
    elif kind not in ("image/png", "image/jpeg"):
        data = None
    if not data:
        raise HTTPException(422, "Send a JPEG or PNG picture, or a PDF that opens")
    try:
        return vision.invoice_in(data)
    except vision.VisionError as error:
        raise HTTPException(503, str(error)) from None


@router.post("/rooms/{room_id}")
def see_furniture(
    house_id: UUID, room_id: UUID, db: UserDb, user: User, files: Files,
    kinds: Annotated[str, Query(max_length=500, pattern=r"^[a-z_,]+$")],
) -> list[dict]:
    with database():
        require_role(db, house_id, user, "owner", "editor")
        query = db.table("room_photos").select("*").eq("house_id", str(house_id))
        rows = query.eq("room_id", str(room_id)).order("storage_path").execute().data
        newest = {r["wall"]: r["storage_path"] for r in rows}
        try:
            return [
                {"wall": wall, **seen}
                for wall, path in newest.items()
                for seen in vision.furniture_in(_content(files, path), kinds.split(","))
            ]
        except vision.VisionError as error:
            raise HTTPException(503, str(error)) from None


@router.post("/plan/{document_id}")
def see_rooms(
    house_id: UUID, document_id: UUID, db: UserDb, user: User, files: Files
) -> list[dict]:
    with database():
        require_role(db, house_id, user, "owner", "editor")
        query = db.table("house_documents").select("*").eq("house_id", str(house_id))
        row = one(query.eq("id", str(document_id)).execute().data, "Document")
        try:
            return vision.rooms_in(_content(files, row["storage_path"]))
        except vision.VisionError as error:
            raise HTTPException(503, str(error)) from None
