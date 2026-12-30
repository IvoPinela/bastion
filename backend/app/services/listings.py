"""Idealista's official Search API, with a cache and a monthly request limit.

Each search is one request against the quota Idealista grants to the key, so
answers are kept for a day, also across restarts, and counted by calendar month.
"""

import json
import time
from contextlib import suppress
from datetime import UTC, datetime
from pathlib import Path
from threading import Lock

import httpx

TOKEN_URL = "https://api.idealista.com/oauth/token"
SEARCH_URL = "https://api.idealista.com/3.5/pt/search"
STATE_FILE = Path.home() / ".bastion" / "idealista.json"
KEEP_SECONDS = 24 * 3600
FRESH_SECONDS = 3600
"""Even a forced search is not repeated sooner."""
PAGE = 50
_lock = Lock()


class ListingsError(Exception):
    """``str`` is a sentence for the owner."""


class QuotaError(ListingsError):
    pass


def parse(element: dict) -> dict | None:
    """One advert, or None when it has no price or address."""
    try:
        url = str(element["url"])
        price = float(element["price"])
        if not url.startswith("https://") or price <= 0:
            return None
        text = element.get("suggestedTexts") or {}
        title = str(text.get("title") or element.get("address") or "Idealista")
        return {
            "id": str(element["propertyCode"]), "title": title[:120], "url": url,
            "price": price, "area_m2": float(element.get("size") or 0),
            "rooms": int(element.get("rooms") or 0),
            "latitude": element.get("latitude"), "longitude": element.get("longitude"),
        }
    except (KeyError, TypeError, ValueError, AttributeError):
        return None


def _load(path: Path) -> dict:
    try:
        state = json.loads(path.read_text(encoding="utf-8"))
        return state if isinstance(state, dict) else {}
    except (OSError, ValueError):
        return {}


def _save(path: Path, state: dict) -> None:
    with suppress(OSError):
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(json.dumps(state), encoding="utf-8")


def _fetch(key: str, secret: str, params: dict) -> dict:
    try:
        token = httpx.post(
            TOKEN_URL, auth=(key, secret), timeout=20,
            data={"grant_type": "client_credentials", "scope": "read"})
        token.raise_for_status()
        answer = httpx.post(
            SEARCH_URL, data=params, timeout=30,
            headers={"Authorization": f"Bearer {token.json()['access_token']}"})
        answer.raise_for_status()
        return answer.json()
    except (httpx.HTTPError, ValueError, KeyError, TypeError):
        # No detail: it could repeat the key.
        raise ListingsError("Idealista did not answer. Check the key in .env.") from None


def search(
    key: str, secret: str, limit: int, *, operation: str, latitude: float, longitude: float,
    area_m2: float = 0, distance: int = 2000, force: bool = False, path: Path | None = None,
) -> dict:
    path = path or STATE_FILE
    params = {
        "country": "pt", "operation": operation, "propertyType": "homes",
        "center": f"{latitude:.5f},{longitude:.5f}", "distance": str(distance),
        "maxItems": str(PAGE), "numPage": "1", "language": "pt",
    }
    if area_m2:
        params["minSize"] = str(int(area_m2 * 0.75))
        params["maxSize"] = str(int(area_m2 * 1.25) + 1)
    name = "&".join(f"{k}={v}" for k, v in sorted(params.items()))
    with _lock:
        state, now = _load(path), time.time()
        month = datetime.now(UTC).strftime("%Y-%m")
        if state.get("month") != month:
            state["month"], state["used"] = month, 0
        cache = {k: v for k, v in state.get("cache", {}).items()
                 if now - v["at"] < KEEP_SECONDS}
        kept = cache.get(name)
        if kept is None or (force and now - kept["at"] >= FRESH_SECONDS):
            if state["used"] >= limit:
                raise QuotaError("The monthly Idealista requests are used up.")
            # Counted before asking: a failed request may still count there.
            state["used"] += 1
            state["cache"] = cache
            _save(path, state)
            found = _fetch(key, secret, params).get("elementList") or []
            kept = {"at": now, "rows": [r for r in map(parse, found) if r]}
            cache[name] = kept
        state["cache"] = cache
        _save(path, state)
    return {
        "listings": kept["rows"], "used": state["used"], "limit": limit,
        "fetched": datetime.fromtimestamp(kept["at"], UTC).isoformat(),
    }
