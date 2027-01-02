"""Median price per m² of homes sold in a municipality, from Statistics Portugal (INE).

Open data, CC BY 4.0. Nothing about the owner is sent: the whole latest quarter is
asked for and the municipality is picked here.
"""

import time
from threading import Lock

import httpx

from app.services.similarity import plain

URL = "https://www.ine.pt/ine/json_indicador/pindica.jsp"
INDICATOR = "0012234"
"""Median value of dwelling sales per m², last 12 months, quarterly."""
KEEP_SECONDS = 7 * 24 * 3600
_lock = Lock()
_kept: tuple[float, dict] | None = None


class ReferenceError_(Exception):
    """INE did not answer with figures."""


def pick(answer, municipality: str) -> dict | None:
    """The total of the municipality in the latest period, or None."""
    try:
        periods = answer[0]["Dados"]
        period, rows = list(periods.items())[-1]
        wanted = plain(municipality).strip()
        matches = [
            r for r in rows
            if plain(r.get("geodsg", "")).strip() == wanted and r.get("valor")
            and plain(r.get("dim_3_t", "total")) == "total"
        ]
        if not matches:
            return None
        # A region can share its name with a municipality, whose code is longer.
        best = max(matches, key=lambda r: len(str(r.get("geocod", ""))))
        return {"value": float(best["valor"]), "period": str(period),
                "municipality": str(best["geodsg"])}
    except (KeyError, IndexError, TypeError, ValueError, AttributeError):
        raise ReferenceError_("INE answered in an unexpected way.") from None


def _fetch() -> list:
    try:
        response = httpx.get(
            URL, params={"op": "2", "varcd": INDICATOR, "lang": "PT"}, timeout=20,
            follow_redirects=True)
        response.raise_for_status()
        return response.json()
    except (httpx.HTTPError, ValueError):
        raise ReferenceError_("INE did not answer.") from None


def reference(municipality: str) -> dict | None:
    global _kept
    with _lock:
        if _kept is None or time.time() - _kept[0] >= KEEP_SECONDS:
            answer = _fetch()
            found = pick(answer, municipality)  # a wrong answer is not kept
            _kept = (time.time(), answer)
            return found
        return pick(_kept[1], municipality)
