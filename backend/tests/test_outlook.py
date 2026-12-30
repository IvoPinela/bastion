"""Factors and condominium works."""

from uuid import uuid4

from tests.test_api import api, base, db, house, ok  # noqa: F401


def test_factors_and_works(api, db, house, base):
    db.tables.update(house_factors=[], condo_works=[])
    url = f"{base}/outlook"
    assert api.get(f"{url}/factors").json() is None
    ok(api.put(f"{url}/factors", json={"land_m2": "200", "median_price_m2": "2000"}))
    ok(api.put(f"{url}/factors", json={"adjustment": "5"}))
    assert len(db.tables["house_factors"]) == 1
    work = ok(api.post(f"{url}/works", json={
        "title": "Roof", "year": 2027, "total_cost": "12000", "share_rate": "8.5",
        "month": 5, "payers": 12}), 201)
    assert (work["month"], work["payers"]) == (5, 12)
    ok(api.post(f"{url}/works", json={"title": "x", "year": 2027, "total_cost": "1",
                                      "share_rate": "1", "month": 13}), 422)
    assert len(ok(api.get(f"{url}/works"))) == 1
    ok(api.delete(f"{url}/works/{work['id']}"), 204)
    ok(api.post(f"{url}/works", json={"title": "", "year": 2027, "total_cost": "1",
                                      "share_rate": "200"}), 422)
    db.set_role(house["id"], "viewer")
    ok(api.put(f"{url}/factors", json={}), 403)
    ok(api.get(f"/houses/{uuid4()}/outlook/factors"), 404)
