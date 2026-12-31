"""Tenants, their photos and papers, and the tidy copy in a drive folder."""

import time
from contextlib import suppress
from datetime import date
from pathlib import Path
from typing import Annotated, Literal
from uuid import UUID, uuid4

import httpx
from fastapi import APIRouter, Depends, HTTPException, Query, Response
from postgrest import APIError
from storage3.exceptions import StorageApiError

from app.config import Settings, get_settings
from app.routes.attachments import URL_SECONDS, file_body
from app.routes.common import User, UserDb, database, every, one, require_role
from app.schemas import SignedUrlRead
from app.schemas.tenants import (
    EventRead,
    EventWrite,
    PersonRead,
    PersonWrite,
    TenantFileRead,
    TenantRead,
    TenantWrite,
)
from app.services.files import detect_type, safe_name
from app.services.gmail_files import GmailError
from app.services.tenants import Tenant, folder
from app.storage import Files

router = APIRouter(prefix="/houses/{house_id}", tags=["tenants"])
FILE_TYPES = {"image/jpeg", "image/png", "image/webp", "application/pdf"}
Phase = Literal["before", "after", "deposit", "contract", "other"]


def _rows(db, table: str, house_id: UUID, order: str) -> list[dict]:
    return every(lambda: db.table(table).select("*").eq("house_id", str(house_id))
                 .order(order).order("id"))


def _row(db, table: str, house_id: UUID, item_id: UUID, what: str) -> dict:
    query = db.table(table).select("*").eq("house_id", str(house_id)).eq("id", str(item_id))
    return one(query.execute().data, what)


def _copy_to_drive(root: str, house: str, tenant: dict, phase: str, name: str,
                   data: bytes) -> None:
    """A second copy in the owner's synced folder. A problem there never loses the upload."""
    who = Tenant(None, tenant["name"], date.fromisoformat(str(tenant["start_date"])))
    with suppress(OSError):
        if not Path(root).is_dir():
            return
        target = Path(root).joinpath(*folder(house, who, phase))
        target.mkdir(parents=True, exist_ok=True)
        (target / name).write_bytes(data)


@router.get("/tenants", response_model=list[TenantRead])
def read_tenants(house_id: UUID, db: UserDb, user: User):
    with database():
        require_role(db, house_id, user, "owner", "editor", "viewer")
        return _rows(db, "tenants", house_id, "start_date")


@router.post("/tenants", status_code=201, response_model=TenantRead)
def add_tenant(house_id: UUID, body: TenantWrite, db: UserDb, user: User):
    with database():
        require_role(db, house_id, user, "owner", "editor")
        row = {"house_id": str(house_id), **body.model_dump(mode="json")}
        return one(db.table("tenants").insert(row).execute().data, "Tenant")


@router.put("/tenants/{tenant_id}", response_model=TenantRead)
def change_tenant(house_id: UUID, tenant_id: UUID, body: TenantWrite, db: UserDb, user: User):
    with database():
        require_role(db, house_id, user, "owner", "editor")
        query = db.table("tenants").update(body.model_dump(mode="json"))
        query = query.eq("house_id", str(house_id)).eq("id", str(tenant_id))
        return one(query.execute().data, "Tenant")


@router.delete("/tenants/{tenant_id}", status_code=204)
def delete_tenant(house_id: UUID, tenant_id: UUID, db: UserDb, user: User, files: Files) -> None:
    with database():
        require_role(db, house_id, user, "owner", "editor")
        _row(db, "tenants", house_id, tenant_id, "Tenant")
        paths = [r["storage_path"] for r in _rows(db, "tenant_files", house_id, "storage_path")
                 if r["tenant_id"] == str(tenant_id)]
        files.remove(paths)
        query = db.table("tenants").delete().eq("house_id", str(house_id))
        one(query.eq("id", str(tenant_id)).execute().data, "Tenant")


@router.get("/tenant-files", response_model=list[TenantFileRead])
def read_files(house_id: UUID, db: UserDb, user: User):
    with database():
        require_role(db, house_id, user, "owner", "editor", "viewer")
        return _rows(db, "tenant_files", house_id, "storage_path")


@router.post("/tenants/{tenant_id}/files", status_code=201, response_model=TenantFileRead)
def add_file(
    house_id: UUID, tenant_id: UUID, db: UserDb, user: User, files: Files,
    data: Annotated[bytes, Depends(file_body)],
    filename: Annotated[str, Query(min_length=1, max_length=255)],
    phase: Phase,
    settings: Annotated[Settings, Depends(get_settings)],
):
    mime_type = detect_type(data) if data else None
    if mime_type not in FILE_TYPES:
        raise HTTPException(415, "Only JPEG, PNG, WebP and PDF files are accepted")
    with database():
        require_role(db, house_id, user, "owner", "editor")
        tenant = _row(db, "tenants", house_id, tenant_id, "Tenant")
        name = safe_name(filename, mime_type)
        path = f"{house_id}/documents/{time.time_ns():020d}-{uuid4().hex[:8]}-{name}"
        files.upload(path, data, mime_type, "Tenant file")
        row = {"house_id": str(house_id), "tenant_id": str(tenant_id), "phase": phase,
               "name": name, "storage_path": path}
        try:
            saved = one(db.table("tenant_files").insert(row).execute().data, "File")
        except (APIError, httpx.HTTPError):
            with suppress(StorageApiError, GmailError, httpx.HTTPError):
                files.remove([path])
            raise
        if settings.drive_folder:
            house = _row_house(db, house_id)
            _copy_to_drive(settings.drive_folder, house, tenant, phase, name, data)
        return saved


def _row_house(db, house_id: UUID) -> str:
    return one(db.table("houses").select("name").eq("id", str(house_id)).execute().data,
               "House")["name"]


@router.get("/tenant-files/{file_id}/url", response_model=SignedUrlRead)
def file_url(house_id: UUID, file_id: UUID, db: UserDb, files: Files, response: Response):
    with database():
        url = files.link(
            _row(db, "tenant_files", house_id, file_id, "File")["storage_path"], URL_SECONDS)
    response.headers["Cache-Control"] = "no-store"
    return {"url": url, "expires_in": URL_SECONDS}


@router.delete("/tenant-files/{file_id}", status_code=204)
def delete_file(house_id: UUID, file_id: UUID, db: UserDb, user: User, files: Files) -> None:
    with database():
        require_role(db, house_id, user, "owner", "editor")
        row = _row(db, "tenant_files", house_id, file_id, "File")
        files.remove([row["storage_path"]])
        query = db.table("tenant_files").delete().eq("house_id", str(house_id))
        one(query.eq("id", str(file_id)).execute().data, "File")


@router.get("/tenant-events", response_model=list[EventRead])
def read_events(house_id: UUID, db: UserDb, user: User):
    with database():
        require_role(db, house_id, user, "owner", "editor", "viewer")
        return _rows(db, "tenant_events", house_id, "happened")


@router.post("/tenant-events", status_code=201, response_model=EventRead)
def add_event(house_id: UUID, body: EventWrite, db: UserDb, user: User):
    with database():
        require_role(db, house_id, user, "owner", "editor")
        _row(db, "tenants", house_id, body.tenant_id, "Tenant")
        row = {"house_id": str(house_id), **body.model_dump(mode="json")}
        return one(db.table("tenant_events").insert(row).execute().data, "Event")


@router.delete("/tenant-events/{event_id}", status_code=204)
def delete_event(house_id: UUID, event_id: UUID, db: UserDb, user: User) -> None:
    with database():
        require_role(db, house_id, user, "owner", "editor")
        query = db.table("tenant_events").delete().eq("house_id", str(house_id))
        one(query.eq("id", str(event_id)).execute().data, "Event")


@router.get("/tenant-people", response_model=list[PersonRead])
def read_people(house_id: UUID, db: UserDb, user: User):
    with database():
        require_role(db, house_id, user, "owner", "editor", "viewer")
        return _rows(db, "tenant_people", house_id, "name")


@router.post("/tenant-people", status_code=201, response_model=PersonRead)
def add_person(house_id: UUID, body: PersonWrite, db: UserDb, user: User):
    with database():
        require_role(db, house_id, user, "owner", "editor")
        _row(db, "tenants", house_id, body.tenant_id, "Tenant")
        row = {"house_id": str(house_id), **body.model_dump(mode="json")}
        return one(db.table("tenant_people").insert(row).execute().data, "Person")


@router.delete("/tenant-people/{person_id}", status_code=204)
def delete_person(house_id: UUID, person_id: UUID, db: UserDb, user: User) -> None:
    with database():
        require_role(db, house_id, user, "owner", "editor")
        query = db.table("tenant_people").delete().eq("house_id", str(house_id))
        one(query.eq("id", str(person_id)).execute().data, "Person")
