"""Look up a Portuguese postal code in the public geoapi.pt service.

Only the postal code leaves the computer, and only when the user asks.
"""

from typing import Annotated

import httpx
from fastapi import APIRouter, HTTPException, Path

from app.routes.common import User

SERVICE = "https://json.geoapi.pt/cp/"
MAX_STREETS = 30

router = APIRouter(tags=["postal codes"])


def fetch(code: str) -> httpx.Response:
    return httpx.get(SERVICE + code, timeout=10, headers={"User-Agent": "Bastion"})


@router.get("/postal-codes/{code}")
def postal_code(code: Annotated[str, Path(pattern=r"^\d{4}-\d{3}$")], user: User) -> dict:
    try:
        response = fetch(code)
        if response.status_code == 404:
            raise HTTPException(404, "Postal code not found")
        response.raise_for_status()
        body = response.json()
        streets = [str(p.get("Artéria", "")).strip() for p in body.get("partes", [])]
        return {
            "city": str(body.get("Localidade", "")),
            "municipality": str(body.get("Concelho", "")),
            "district": str(body.get("Distrito", "")),
            "streets": list(dict.fromkeys(s for s in streets if s))[:MAX_STREETS],
        }
    except (httpx.HTTPError, ValueError, AttributeError, TypeError):
        raise HTTPException(503, "The postal code service is unavailable") from None
