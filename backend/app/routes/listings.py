"""Homes similar to a house: the portals' e-mail alerts and Idealista's official API,
and the median price INE publishes for its municipality."""

from typing import Annotated, Literal
from uuid import UUID

import httpx
from fastapi import APIRouter, Depends, HTTPException

from app.config import Settings, get_settings
from app.routes import postal
from app.routes.common import User, UserDb, database, require_role
from app.services import alert_mail, ine, listings, similarity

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


@router.get("/reference")
def reference(house_id: UUID, db: UserDb, user: User) -> dict:
    with database():
        require_role(db, house_id, user, "owner", "editor")
        profile = _row(db, "house_profile", house_id)
    municipality = (profile.get("municipality") or profile.get("city") or "").strip()
    if not municipality:
        return {"status": "no_place"}
    try:
        found = ine.reference(municipality)
    except ine.ReferenceError_:
        return {"status": "unavailable"}
    return {"status": "ok", **found} if found else {"status": "not_found"}


@router.get("/{operation}")
def similar(
    house_id: UUID, operation: Literal["sale", "rent"], db: UserDb, user: User,
    settings: Annotated[Settings, Depends(get_settings)], force: bool = False,
) -> dict:
    # Owner and editor only: a search spends the monthly quota and reads the mailbox.
    with database():
        require_role(db, house_id, user, "owner", "editor")
        profile = _row(db, "house_profile", house_id)
        finance = _row(db, "house_finance", house_id)
    area = float(finance.get("area_m2") or 0)
    mine = {
        "rooms": similarity.rooms_of(profile.get("typology") or ""), "area": area,
    }
    places = [profile.get(k) or "" for k in ("municipality", "city", "postal_code")]
    answer = {
        "status": "not_configured", "listings": [], "fetched": "", "used": 0,
        "limit": settings.idealista_monthly_limit, "sources": [], "problem": "",
        "mailbox": settings.gmail_address if settings.uses_gmail else "",
    }
    rows: list[dict] = []

    if settings.uses_gmail:
        try:
            found = alert_mail.search(
                settings.gmail_address, settings.gmail_app_password.get_secret_value(),
                operation, force=force)
        except alert_mail.AlertsError as error:
            answer["problem"] = str(error)
        else:
            rows = [{**r, "match": similarity.score(r, places=places, **mine)}
                    for r in found["listings"]]
            answer.update(status="ok", fetched=found["fetched"], sources=["alerts"])

    key = settings.idealista_api_key.get_secret_value()
    secret = settings.idealista_api_secret.get_secret_value()
    if key and secret:
        code = profile.get("postal_code") or ""
        try:
            centre = _centre(code) if code else None
            if centre is None:
                if not answer["sources"]:
                    answer["status"] = "no_place"
            else:
                found = listings.search(
                    key, secret, settings.idealista_monthly_limit, operation=operation,
                    latitude=centre[0], longitude=centre[1], area_m2=area, force=force)
                known = {r["url"] for r in rows if r["url"]}
                rows += [
                    {**r, "source": "Idealista",
                     "match": similarity.score(r, places=[], nearby=True, **mine)}
                    for r in found["listings"] if r["url"] not in known]
                answer.update(
                    status="ok", fetched=found["fetched"], used=found["used"],
                    sources=[*answer["sources"], "idealista"])
        except listings.QuotaError:
            if not answer["sources"]:
                answer["status"] = "quota"
        except listings.ListingsError as error:
            answer["problem"] = str(error)
        except HTTPException as error:
            answer["problem"] = str(error.detail)

    if answer["problem"] and not answer["sources"]:
        raise HTTPException(503, answer["problem"])
    rows.sort(key=lambda r: r["match"] or 0, reverse=True)
    answer["listings"] = [{k: v for k, v in r.items() if k != "text"} for r in rows]
    return answer
