"""Similar homes: the quota guard and the route, without calling Idealista."""

import pytest
from pydantic import SecretStr

from app.routes import listings as route
from app.services import listings
from tests.test_api import api, base, db, house, ok  # noqa: F401

ADVERT = {"propertyCode": "1", "url": "https://www.idealista.pt/imovel/1/", "price": 200000,
          "size": 90, "rooms": 3, "latitude": 38.7, "longitude": -9.1}


def test_quota_and_cache(monkeypatch, tmp_path):
    calls = []
    monkeypatch.setattr(listings, "_fetch", lambda k, s, p: calls.append(p) or {
        "elementList": [ADVERT, {**ADVERT, "url": "javascript:x"}]})
    ask = lambda **more: listings.search(  # noqa: E731
        "k", "s", 2, operation="sale", latitude=38.7, longitude=-9.1,
        path=tmp_path / "state.json", **more)
    assert [x["id"] for x in ask()["listings"]] == ["1"]
    assert ask(force=True)["used"] == 1 and len(calls) == 1
    assert ask(area_m2=100)["used"] == 2
    assert calls[1]["minSize"] == "75"
    with pytest.raises(listings.QuotaError):
        ask(area_m2=60)


def test_route(api, db, settings, house, base, monkeypatch):
    settings.gmail_address = ""
    db.tables.update(house_profile=[], house_finance=[])
    url = f"{base}/similar/sale"
    # Never the key of the .env file.
    settings.idealista_api_key = settings.idealista_api_secret = SecretStr("")
    assert ok(api.get(url))["status"] == "not_configured"
    settings.idealista_api_key, settings.idealista_api_secret = SecretStr("k"), SecretStr("s")
    assert ok(api.get(url))["status"] == "no_place"
    db.tables["house_profile"].append({"house_id": house["id"], "postal_code": "1000-001"})
    monkeypatch.setattr(route, "_centre", lambda code: (38.7, -9.1))
    monkeypatch.setattr(listings, "search", lambda *a, **k: {
        "listings": [], "used": 1, "limit": 100, "fetched": ""})
    assert ok(api.get(url))["status"] == "ok"
    db.set_role(house["id"], "viewer")
    ok(api.get(url), 403)
