"""Invoice files in the private ``attachments`` bucket (US3).

The file is sent as the raw request body. It is opened only through a signed URL
that expires quickly.
"""

from contextlib import suppress
from typing import Annotated
from uuid import UUID, uuid4

import httpx
from fastapi import APIRouter, Depends, HTTPException, Query, Request, Response
from postgrest import APIError
from storage3.exceptions import StorageApiError
from supabase import Client

from app.routes.common import User, UserDb, database, one, require_role
from app.schemas import AttachmentRead, SignedUrlRead
from app.services.files import detect_type, safe_name

BUCKET = "attachments"
MAX_BYTES = 10 * 1024 * 1024  # the bucket enforces the same limit
URL_SECONDS = 120
REMOVE_BATCH = 100

router = APIRouter(
    prefix="/houses/{house_id}/expenses/{expense_id}/attachments", tags=["attachments"]
)


def remove_files(db: Client, paths: list[str]) -> None:
    """Remove stored files. A file that is already gone is not an error."""
    for start in range(0, len(paths), REMOVE_BATCH):
        db.storage.from_(BUCKET).remove(paths[start : start + REMOVE_BATCH])


def _find(db: Client, house_id: UUID, expense_id: UUID, attachment_id: UUID) -> dict:
    rows = (
        db.table(BUCKET)
        .select("*")
        .eq("house_id", str(house_id))
        .eq("expense_id", str(expense_id))
        .eq("id", str(attachment_id))
        .execute()
        .data
    )
    return one(rows, "Attachment")


def _too_large() -> HTTPException:
    return HTTPException(413, f"The file is larger than {MAX_BYTES // (1024 * 1024)} MB")


async def file_body(request: Request, db: UserDb) -> bytes:
    """Read the body, stopping at the limit. ``db`` makes authentication come first."""
    length = request.headers.get("content-length", "")
    if length.isdigit() and int(length) > MAX_BYTES:
        raise _too_large()
    body = bytearray()
    async for chunk in request.stream():
        body += chunk
        if len(body) > MAX_BYTES:
            raise _too_large()
    return bytes(body)


@router.post("", status_code=201, response_model=AttachmentRead)
def upload_attachment(
    house_id: UUID,
    expense_id: UUID,
    db: UserDb,
    user: User,
    data: Annotated[bytes, Depends(file_body)],
    filename: Annotated[str, Query(min_length=1, max_length=255)],
):
    if not data:
        raise HTTPException(422, "The file is empty")
    mime_type = detect_type(data)
    if mime_type is None:
        raise HTTPException(415, "Only PDF, JPEG, PNG, WebP and HEIC files are accepted")
    with database():
        require_role(db, house_id, user, "owner", "editor")
        expense = (
            db.table("expenses")
            .select("id")
            .eq("house_id", str(house_id))
            .eq("id", str(expense_id))
            .execute()
            .data
        )
        one(expense, "Expense")
        path = f"{house_id}/{expense_id}/{uuid4().hex}-{safe_name(filename, mime_type)}"
        db.storage.from_(BUCKET).upload(path, data, {"content-type": mime_type})
        row = {
            "house_id": str(house_id),
            "expense_id": str(expense_id),
            "storage_path": path,
            "mime_type": mime_type,
        }
        try:
            return one(db.table(BUCKET).insert(row).execute().data, "Attachment")
        except (APIError, httpx.HTTPError):
            with suppress(StorageApiError, httpx.HTTPError):
                remove_files(db, [path])
            raise


@router.get("/{attachment_id}/url", response_model=SignedUrlRead)
def attachment_url(
    house_id: UUID, expense_id: UUID, attachment_id: UUID, db: UserDb, response: Response
):
    with database():
        path = _find(db, house_id, expense_id, attachment_id)["storage_path"]
        signed = db.storage.from_(BUCKET).create_signed_url(path, URL_SECONDS)
    response.headers["Cache-Control"] = "no-store"
    return {"url": signed["signedURL"], "expires_in": URL_SECONDS}


@router.delete("/{attachment_id}", status_code=204)
def delete_attachment(
    house_id: UUID, expense_id: UUID, attachment_id: UUID, db: UserDb, user: User
) -> None:
    with database():
        require_role(db, house_id, user, "owner", "editor")
        path = _find(db, house_id, expense_id, attachment_id)["storage_path"]
        remove_files(db, [path])
        rows = db.table(BUCKET).delete().eq("id", str(attachment_id)).execute().data
        one(rows, "Attachment")
