"""Homes similar to a house, from Idealista's official API."""

from typing import Annotated, Literal
from uuid import UUID

import httpx
from fastapi import APIRouter, Depends, HTTPException

from app.config import Settings, get_settings
from app.routes import postal
from app.routes.common import User, UserDb, database, require_role
from app.services import listings

router = APIRouter(prefix="/houses/{house_id}/similar", tags=["similar homes"])


def _row(db, table: str, house_id: UUID) -> dict:
    rows = db.table(table).select("*").eq("house_id", str(house_id)).execute().data
    return rows[0] if rows else {}


def _centre(code: str) -> tuple[float, float] | None:
    try:
        response = postal.fetch(code)
        response.raise_for_status()
        found = postal._centre(response.json().get("pontos", []))
    except (httpx.HTTPError, ValueError, AttributeError, TypeError, KeyError):
        raise HTTPException(503, "The postal code service is unavailable") from None
    if found["latitude"] is None:
        return None
    return found["latitude"], found["longitude"]


@router.get("/{operation}")
def similar(
    house_id: UUID, operation: Literal["sale", "rent"], db: UserDb, user: User,
    settings: Annotated[Settings, Depends(get_settings)], force: bool = False,
) -> dict:
    # Owner and editor only: a search spends the monthly quota.
    with database():
        require_role(db, house_id, user, "owner", "editor")
        profile = _row(db, "house_profile", house_id)
        finance = _row(db, "house_finance", house_id)
    empty = {"listings": [], "fetched": "", "used": 0, "limit": settings.idealista_monthly_limit}
    key = settings.idealista_api_key.get_secret_value()
    secret = settings.idealista_api_secret.get_secret_value()
    if not key or not secret:
        return {"status": "not_configured", **empty}
    code = profile.get("postal_code") or ""
    centre = _centre(code) if code else None
    if centre is None:
        return {"status": "no_place", **empty}
    try:
        found = listings.search(
            key, secret, settings.idealista_monthly_limit, operation=operation,
            latitude=centre[0], longitude=centre[1],
            area_m2=float(finance.get("area_m2") or 0), force=force)
    except listings.QuotaError:
        return {"status": "quota", **empty}
    except listings.ListingsError as error:
        raise HTTPException(503, str(error)) from None
    return {"status": "ok", **found}
