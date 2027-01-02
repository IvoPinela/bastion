"""Purchase and value of a house, and its documents (specs/007-property)."""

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
from app.schemas.property import (
    ComparableCreate,
    ComparableRead,
    CostCreate,
    CostRead,
    DocumentKind,
    DocumentRead,
    FinanceRead,
    FinanceWrite,
    PaymentCreate,
    PaymentRead,
    ProfileRead,
    ProfileWrite,
    PropertyRead,
)
from app.services.files import detect_type, safe_name
from app.services.gmail_files import GmailError
from app.services.pdf_image import first_page_png
from app.storage import Files

router = APIRouter(prefix="/houses/{house_id}/property", tags=["property"])


def _rows(db: Client, table: str, house_id: UUID, order: str) -> list[dict]:
    return every(
        lambda: db.table(table).select("*").eq("house_id", str(house_id)).order(order).order("id")
    )


def _single(db: Client, table: str, house_id: UUID) -> dict | None:
    """The one row a house has in ``table``, if any."""
    rows = db.table(table).select("*").eq("house_id", str(house_id)).execute().data
    return rows[0] if rows else None


def _put(db: Client, table: str, house_id: UUID, user, body) -> dict:
    values = body.model_dump(mode="json")
    with database():
        require_role(db, house_id, user, "owner", "editor")
        if _single(db, table, house_id):
            query = db.table(table).update(values).eq("house_id", str(house_id))
        else:
            query = db.table(table).insert({"house_id": str(house_id), **values})
        return one(query.execute().data, "House")


def _delete(db: Client, table: str, house_id: UUID, item_id: UUID, what: str) -> None:
    with database():
        query = db.table(table).delete().eq("house_id", str(house_id)).eq("id", str(item_id))
        one(query.execute().data, what)


def _add(db: Client, table: str, house_id: UUID, body, what: str) -> dict:
    with database():
        # An empty end date is left out, so that it does not depend on the newer column.
        skip = {"ends_on"} if getattr(body, "ends_on", 0) is None else None
        row = {"house_id": str(house_id), **body.model_dump(mode="json", exclude=skip)}
        return one(db.table(table).insert(row).execute().data, what)


@router.get("", response_model=PropertyRead)
def read_property(house_id: UUID, db: UserDb, user: User):
    with database():
        # A house that is not visible is "not found", not an empty one.
        require_role(db, house_id, user, "owner", "editor", "viewer")
        return {
            "finance": _single(db, "house_finance", house_id) or {},
            "profile": _single(db, "house_profile", house_id) or {},
            "costs": _rows(db, "fixed_costs", house_id, "kind"),
            "payments": _rows(db, "payments", house_id, "paid_on"),
            "comparables": _rows(db, "comparables", house_id, "seen_on"),
            "documents": sorted(
                _rows(db, "house_documents", house_id, "kind"),
                key=lambda d: (d["kind"], d["storage_path"]),
            ),
        }


@router.put("/finance", response_model=FinanceRead)
def write_finance(house_id: UUID, body: FinanceWrite, db: UserDb, user: User):
    return _put(db, "house_finance", house_id, user, body)


@router.put("/profile", response_model=ProfileRead)
def write_profile(house_id: UUID, body: ProfileWrite, db: UserDb, user: User):
    return _put(db, "house_profile", house_id, user, body)


@router.post("/costs", status_code=201, response_model=CostRead)
def add_cost(house_id: UUID, body: CostCreate, db: UserDb):
    return _add(db, "fixed_costs", house_id, body, "Cost")


@router.delete("/costs/{cost_id}", status_code=204)
def delete_cost(house_id: UUID, cost_id: UUID, db: UserDb) -> None:
    _delete(db, "fixed_costs", house_id, cost_id, "Cost")


@router.post("/payments", status_code=201, response_model=PaymentRead)
def add_payment(house_id: UUID, body: PaymentCreate, db: UserDb):
    return _add(db, "payments", house_id, body, "Payment")


@router.delete("/payments/{payment_id}", status_code=204)
def delete_payment(house_id: UUID, payment_id: UUID, db: UserDb) -> None:
    _delete(db, "payments", house_id, payment_id, "Payment")


@router.post("/comparables", status_code=201, response_model=ComparableRead)
def add_comparable(house_id: UUID, body: ComparableCreate, db: UserDb):
    return _add(db, "comparables", house_id, body, "Comparable")


@router.delete("/comparables/{comparable_id}", status_code=204)
def delete_comparable(house_id: UUID, comparable_id: UUID, db: UserDb) -> None:
    _delete(db, "comparables", house_id, comparable_id, "Comparable")


@router.post("/documents", status_code=201, response_model=DocumentRead)
def upload_document(
    house_id: UUID,
    db: UserDb,
    user: User,
    files: Files,
    data: Annotated[bytes, Depends(file_body)],
    filename: Annotated[str, Query(min_length=1, max_length=255)],
    kind: DocumentKind,
):
    if not data:
        raise HTTPException(422, "The file is empty")
    mime_type = detect_type(data)
    if mime_type is None:
        raise HTTPException(415, "Only PDF, JPEG, PNG, WebP and HEIC files are accepted")
    with database():
        require_role(db, house_id, user, "owner", "editor")
        stored = _store(db, files, house_id, kind, filename, data, mime_type)
        if kind.value == "floor_plan" and mime_type == "application/pdf":
            png = first_page_png(data)
            if png:  # the picture of the page, to draw the rooms on
                name = f"{filename.rsplit('.', 1)[0]}.png"
                _store(db, files, house_id, kind, name, png, "image/png")
        return stored


def _store(db: Client, files, house_id: UUID, kind, filename: str, data: bytes,
           mime_type: str) -> dict:
    # Time first, so the newest document of a kind sorts last.
    stamp = f"{time.time_ns():016x}{uuid4().hex[:16]}"
    path = f"{house_id}/documents/{stamp}-{safe_name(filename, mime_type)}"
    files.upload(path, data, mime_type, f"House document ({kind.value.replace('_', ' ')})")
    row = {
        "house_id": str(house_id),
        "kind": kind.value,
        "storage_path": path,
        "mime_type": mime_type,
    }
    try:
        return one(db.table("house_documents").insert(row).execute().data, "Document")
    except (APIError, httpx.HTTPError):
        with suppress(StorageApiError, GmailError, httpx.HTTPError):
            files.remove([path])
        raise


def _document(db: Client, house_id: UUID, document_id: UUID) -> dict:
    query = db.table("house_documents").select("*").eq("house_id", str(house_id))
    return one(query.eq("id", str(document_id)).execute().data, "Document")


@router.get("/documents/{document_id}/url", response_model=SignedUrlRead)
def document_url(
    house_id: UUID, document_id: UUID, db: UserDb, files: Files, response: Response
):
    with database():
        url = files.link(_document(db, house_id, document_id)["storage_path"], URL_SECONDS)
    response.headers["Cache-Control"] = "no-store"
    return {"url": url, "expires_in": URL_SECONDS}


@router.delete("/documents/{document_id}", status_code=204)
def delete_document(
    house_id: UUID, document_id: UUID, db: UserDb, user: User, files: Files
) -> None:
    with database():
        require_role(db, house_id, user, "owner", "editor")
        files.remove([_document(db, house_id, document_id)["storage_path"]])
    _delete(db, "house_documents", house_id, document_id, "Document")
