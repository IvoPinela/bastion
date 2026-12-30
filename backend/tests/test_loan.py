"""The home loan record of a house."""

from uuid import uuid4

import pytest

from app.main import create_app
from app.routes import loan
from tests.test_api import api, base, db, house, ok  # noqa: F401

LOAN = {"capital": "100000.00", "rate_type": "variable", "rate": "2.150", "spread": "0.900",
        "months": 360}


@pytest.fixture
def url(api, db, base):
    db.tables["house_loan"] = []
    # Works before and after main.py includes the router.
    if "/houses/{house_id}/loan" not in create_app().openapi()["paths"]:
        api.app.include_router(loan.router)
    return f"{base}/loan"


def test_save_read_change_and_delete(api, db, url):
    assert api.get(url).json() is None
    ok(api.put(url, json=LOAN))
    ok(api.put(url, json={**LOAN, "capital": "90000", "months": 300}))
    found = ok(api.get(url))
    assert (str(found["capital"]), found["months"], len(db.tables["house_loan"])) == (
        "90000", 300, 1)
    ok(api.delete(url), 204)
    ok(api.delete(url), 404)


@pytest.mark.parametrize("change", [
    {"capital": "-1"}, {"months": 601}, {"months": 0}, {"rate_type": "mixed"},
    {"spread": "-0.5"}, {"rate": "2.1234"}, {"rate_type": "fixed"}, {"iban": "x"},
])
def test_bad_figures_are_refused(api, url, change):
    ok(api.put(url, json={**LOAN, **change}), 422)


def test_paid_off_and_negative_euribor_are_accepted(api, url):
    ok(api.put(url, json={**LOAN, "rate": "-0.500"}))
    ok(api.put(url, json={**LOAN, "capital": "0", "months": 0}))


def test_viewers_read_but_do_not_write(api, db, house, url):
    ok(api.put(url, json=LOAN))
    db.set_role(house["id"], "viewer")
    ok(api.get(url))
    ok(api.put(url, json=LOAN), 403)
    ok(api.delete(url), 403)


def test_other_houses_are_not_found_and_a_token_is_needed(api, url):
    ok(api.get(f"/houses/{uuid4()}/loan"), 404)
    ok(api.put(f"/houses/{uuid4()}/loan", json=LOAN), 404)
    del api.headers["Authorization"]
    ok(api.get(url), 401)


def test_changes_of_conditions(api, db, url):
    db.tables["loan_changes"] = []
    change = {"on_date": "2026-03-01", "rate_type": "variable", "rate": "2.500", "spread": "0.900",
              "capital": "98000.00", "months": 336, "previous_rate": "3.050"}
    made = ok(api.post(f"{url}/changes", json=change), 201)
    assert len(ok(api.get(f"{url}/changes"))) == 1
    ok(api.delete(f"{url}/changes/{made['id']}"), 204)
