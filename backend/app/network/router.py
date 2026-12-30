"""Scanner registration, scan ingestion, devices and alerts.

User endpoints run with the caller's own JWT, so Row Level Security decides what
they can see and change. ``POST /scans`` uses the anon key and can only call the
two database functions that check the scanner token.
"""

import hashlib
import re
import secrets
from collections.abc import Iterator
from contextlib import contextmanager
from datetime import UTC, datetime
from typing import Annotated
from uuid import UUID, uuid4

import httpx
from fastapi import APIRouter, Depends, Header, HTTPException, Query, Request, Response, status
from postgrest import APIError
from pydantic import ValidationError
from supabase import Client

from app.db import get_supabase
from app.network.db import get_anon_client
from app.network.schemas import (
    AlertRead,
    AlertUpdate,
    DeviceRead,
    DeviceUpdate,
    ScannerCreate,
    ScannerCreated,
    ScannerRead,
    ScanResult,
    ScanUpload,
)
from app.security_rules import analyse

MAX_BODY_BYTES = 1024 * 1024
TOKEN_BYTES = 32
TOKEN_FORMAT = re.compile(r"[A-Za-z0-9_-]{32,200}")
# Error codes raised by scanner_state and submit_scan; 22023 is covered by the general rule.
SCANNER_ERRORS = {
    "28000": (status.HTTP_401_UNAUTHORIZED, "Invalid scanner token"),
    "54000": (413, "The scan exceeds the limits for this house"),
}
SCANNER_COLUMNS = "id,house_id,name,revoked_at,last_seen_at"
DEVICE_COLUMNS = "*,ports:device_ports(port,protocol,service,open,first_seen_at,last_seen_at)"

router = APIRouter(tags=["network"])

UserDb = Annotated[Client, Depends(get_supabase)]
AnonDb = Annotated[Client, Depends(get_anon_client)]
Limit = Annotated[int, Query(ge=1, le=500)]
Offset = Annotated[int, Query(ge=0)]


def hash_token(token: str) -> str:
    return hashlib.sha256(token.encode()).hexdigest()


def _unavailable() -> HTTPException:
    return HTTPException(status.HTTP_503_SERVICE_UNAVAILABLE, "The database is unavailable")


def _database_error(error: APIError, known: dict[str, tuple[int, str]]) -> HTTPException:
    """Translate without passing the database's own message on to the caller."""
    code = error.code or ""
    if code in known:
        return HTTPException(*known[code])
    if code.startswith(("22", "23")):  # data exception, constraint violation
        return HTTPException(422, "The data was rejected")
    return _unavailable()


@contextmanager
def _database(known: dict[str, tuple[int, str]]) -> Iterator[None]:
    try:
        yield
    except APIError as error:
        raise _database_error(error, known) from None
    except httpx.HTTPError:
        raise _unavailable() from None


USER_ERRORS = {"42501": (status.HTTP_403_FORBIDDEN, "Not allowed for this house")}


def _one(rows: list[dict], what: str) -> dict:
    """RLS hides rows rather than refusing, so no row means not found or not allowed."""
    if not rows:
        raise HTTPException(status.HTTP_404_NOT_FOUND, f"{what} not found")
    return rows[0]


# --- Scanners --------------------------------------------------------------------


@router.post(
    "/houses/{house_id}/scanners",
    status_code=status.HTTP_201_CREATED,
    response_model=ScannerCreated,
)
def register_scanner(house_id: UUID, body: ScannerCreate, db: UserDb, response: Response):
    """The token is in this response and nowhere else: only its hash is stored."""
    token = secrets.token_urlsafe(TOKEN_BYTES)
    scanner_id = str(uuid4())
    row = {
        "id": scanner_id,
        "house_id": str(house_id),
        "name": body.name,
        "token_hash": hash_token(token),
    }
    with _database(USER_ERRORS):
        # Minimal return: the hash never needs to be read back.
        db.table("scanners").insert(row, returning="minimal").execute()
        rows = db.table("scanners").select(SCANNER_COLUMNS).eq("id", scanner_id).execute().data
    response.headers["Cache-Control"] = "no-store"
    return {**_one(rows, "Scanner"), "token": token}


@router.get("/houses/{house_id}/scanners", response_model=list[ScannerRead])
def list_scanners(house_id: UUID, db: UserDb):
    with _database(USER_ERRORS):
        return (
            db.table("scanners")
            .select(SCANNER_COLUMNS)
            .eq("house_id", str(house_id))
            .order("name")
            .execute()
            .data
        )


@router.delete(
    "/houses/{house_id}/scanners/{scanner_id}", status_code=status.HTTP_204_NO_CONTENT
)
def revoke_scanner(house_id: UUID, scanner_id: UUID, db: UserDb) -> None:
    """The scanner is kept, marked revoked, and its token stops working."""
    with _database(USER_ERRORS):
        # Only a count comes back: returning the row would need to read token_hash.
        revoked = (
            db.table("scanners")
            .update(
                {"revoked_at": datetime.now(UTC).isoformat()},
                count="exact",
                returning="minimal",
            )
            .eq("house_id", str(house_id))
            .eq("id", str(scanner_id))
            .is_("revoked_at", "null")
            .execute()
            .count
        )
    if not revoked:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Active scanner not found")


# --- Scan ingestion --------------------------------------------------------------


def _bad_token() -> HTTPException:
    return HTTPException(status.HTTP_401_UNAUTHORIZED, "Invalid scanner token")


def _scanner_rpc(db: Client, function: str, params: dict) -> dict:
    with _database(SCANNER_ERRORS):
        data = db.rpc(function, params).execute().data
    if data is None:
        raise _bad_token()
    return data


def scanner_token(
    token: Annotated[str | None, Header(alias="X-Scanner-Token")] = None,
) -> str:
    if token is None or not TOKEN_FORMAT.fullmatch(token):
        raise _bad_token()
    return token


ScannerToken = Annotated[str, Depends(scanner_token)]


def scanner_state(token: ScannerToken, db: AnonDb) -> dict:
    """Authenticates the scanner, so it runs before the body is read."""
    return _scanner_rpc(db, "scanner_state", {"p_token": token})


async def scan_body(
    request: Request, state: Annotated[dict, Depends(scanner_state)]
) -> ScanUpload:
    body = bytearray()
    async for chunk in request.stream():
        body += chunk
        if len(body) > MAX_BODY_BYTES:
            raise HTTPException(413, "Scan too large")
    try:
        return ScanUpload.model_validate_json(bytes(body))
    except ValidationError as error:
        problems = error.errors(include_url=False, include_context=False, include_input=False)
        detail = [
            {"loc": [str(part)[:50] for part in p["loc"]], "msg": p["msg"][:200]}
            for p in problems[:10]
        ]
        raise HTTPException(422, detail) from None


@router.post(
    "/scans",
    response_model=ScanResult,
    openapi_extra={
        "requestBody": {
            "required": True,
            "description": "Scan upload (specification 003, data contract)",
            "content": {"application/json": {"schema": {"type": "object"}}},
        }
    },
)
def submit_scan(
    token: ScannerToken,
    state: Annotated[dict, Depends(scanner_state)],
    upload: Annotated[ScanUpload, Depends(scan_body)],
    db: AnonDb,
):
    scan = upload.model_dump(mode="json")
    alerts = analyse(state, scan)
    return _scanner_rpc(
        db, "submit_scan", {"p_token": token, "p_scan": scan, "p_alerts": alerts}
    )


# --- Devices ---------------------------------------------------------------------


@router.get("/houses/{house_id}/devices", response_model=list[DeviceRead])
def list_devices(
    house_id: UUID, db: UserDb, known: bool | None = None,
    limit: Limit = 100, offset: Offset = 0,
):
    with _database(USER_ERRORS):
        query = db.table("devices").select(DEVICE_COLUMNS).eq("house_id", str(house_id))
        if known is not None:
            query = query.eq("known", known)
        return (
            query.order("last_seen_at", desc=True)
            .order("id")
            .range(offset, offset + limit - 1)
            .execute()
            .data
        )


@router.patch("/houses/{house_id}/devices/{device_id}", response_model=DeviceRead)
def update_device(house_id: UUID, device_id: UUID, body: DeviceUpdate, db: UserDb):
    changes = body.model_dump(mode="json", exclude_unset=True)
    errors = {**USER_ERRORS, "23503": (422, "That room does not belong to this house")}
    with _database(errors):
        updated = (
            db.table("devices")
            .update(changes)
            .eq("house_id", str(house_id))
            .eq("id", str(device_id))
            .execute()
            .data
        )
        _one(updated, "Device")
        rows = (
            db.table("devices")
            .select(DEVICE_COLUMNS)
            .eq("house_id", str(house_id))
            .eq("id", str(device_id))
            .execute()
            .data
        )
    return _one(rows, "Device")


# --- Alerts ----------------------------------------------------------------------


@router.get("/houses/{house_id}/alerts", response_model=list[AlertRead])
def list_alerts(
    house_id: UUID, db: UserDb, acknowledged: bool | None = None,
    limit: Limit = 100, offset: Offset = 0,
):
    with _database(USER_ERRORS):
        query = db.table("alerts").select("*").eq("house_id", str(house_id))
        if acknowledged is False:
            query = query.is_("acknowledged_at", "null")
        elif acknowledged:
            query = query.filter("acknowledged_at", "not.is", "null")
        return (
            query.order("created_at", desc=True)
            .order("id")
            .range(offset, offset + limit - 1)
            .execute()
            .data
        )


@router.patch("/houses/{house_id}/alerts/{alert_id}", response_model=AlertRead)
def update_alert(house_id: UUID, alert_id: UUID, body: AlertUpdate, db: UserDb):
    acknowledged_at = datetime.now(UTC).isoformat() if body.acknowledged else None
    with _database(USER_ERRORS):
        rows = (
            db.table("alerts")
            .update({"acknowledged_at": acknowledged_at})
            .eq("house_id", str(house_id))
            .eq("id", str(alert_id))
            .execute()
            .data
        )
    return _one(rows, "Alert")
