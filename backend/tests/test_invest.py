"""The renting scenario record of a house."""

from uuid import uuid4

import pytest

from app.main import create_app
from app.routes import invest
from tests.test_api import api, base, db, house, ok  # noqa: F401

RENTAL = {"purchase_date": "2021-06-01", "rent": "750.00", "empty_months": "1",
          "tax_rate": "25", "appreciation_low": "2", "appreciation_base": "10.2",
          "appreciation_high": "15.2", "years": 10, "sale_tax_rate": "35", "other_return": "2"}


@pytest.fixture
def url(api, db, base):
    db.tables["house_invest"] = []
    # Works before and after main.py includes the router.
    if "/houses/{house_id}/invest" not in create_app().openapi()["paths"]:
        api.app.include_router(invest.router)
    return f"{base}/invest"


def test_save_read_change_and_delete(api, db, url):
    assert api.get(url).json() is None
    ok(api.put(url, json=RENTAL))
    ok(api.put(url, json={**RENTAL, "rent": "800"}))
    found = ok(api.get(url))
    assert (str(found["rent"]), found["contract"], found["purchase_date"],
            len(db.tables["house_invest"])) == ("800", "standard", "2021-06-01", 1)
    ok(api.delete(url), 204)
    ok(api.delete(url), 404)


@pytest.mark.parametrize("change", [
    {"rent": "-1"}, {"empty_months": "13"}, {"tax_rate": "101"}, {"contract": "free"},
    {"years": 0}, {"years": 41}, {"appreciation_base": "51"}, {"rent": "1.234"}, {"iban": "x"},
])
def test_bad_figures_are_refused(api, url, change):
    ok(api.put(url, json={**RENTAL, **change}), 422)


def test_falling_prices_and_no_date_are_accepted(api, url):
    ok(api.put(url, json={**RENTAL, "appreciation_low": "-3", "purchase_date": None}))


def test_viewers_read_but_do_not_write(api, db, house, url):
    ok(api.put(url, json=RENTAL))
    db.set_role(house["id"], "viewer")
    ok(api.get(url))
    ok(api.put(url, json=RENTAL), 403)
    ok(api.delete(url), 403)


def test_other_houses_are_not_found_and_a_token_is_needed(api, url):
    ok(api.get(f"/houses/{uuid4()}/invest"), 404)
    ok(api.put(f"/houses/{uuid4()}/invest", json=RENTAL), 404)
    del api.headers["Authorization"]
    ok(api.get(url), 401)
