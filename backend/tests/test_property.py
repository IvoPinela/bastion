"""Purchase, value and documents of a house."""

from decimal import Decimal as D

import httpx
import pytest

from app.routes import postal
from app.services import finance as f
from tests.test_api import PDF, api, base, db, house, ok  # noqa: F401


def test_value_prefers_your_figure_then_sold_then_reference_then_asking():
    comps = [(D(200000), D(100), True), (D(300000), D(100), False)]
    data = f.Finance(purchase_price=D(150000), purchase_costs=D(10000), area_m2=D(90),
                     reference_price_m2=D(2500), sale_fee_rate=D(5))
    result = f.valuate(data, [D(100000), D(20000)], comps, works=D(8000))
    assert (result.paid, result.remaining, result.invested) == (120000, 30000, 168000)
    assert (result.value, result.source) == (D(180000), f.SOLD)
    assert (result.appreciation, result.sale_fee, result.profit) == (30000, 9000, 3000)
    assert f.valuate(data, [], comps[1:]).source == f.REFERENCE
    only_asking = f.Finance(area_m2=D(10))
    assert f.valuate(only_asking, [], comps[1:]).value == D(30000)
    mine = f.valuate(f.Finance(estimated_value=D(5)), [], comps)
    assert (mine.value, mine.source, mine.profit) == (5, f.YOUR_ESTIMATE, None)


def test_nothing_known_gives_no_value_and_no_negative_debt():
    result = f.valuate(f.Finance(), [D(10)], [])
    assert (result.value, result.profit, result.remaining) == (None, None, 0)


@pytest.fixture
def prop(base):
    return f"{base}/property"


def test_figures_payments_and_comparables(api, prop):
    assert ok(api.get(prop))["finance"]["purchase_price"] == "0.00"
    ok(api.put(f"{prop}/finance", json={"purchase_price": "100000"}))
    ok(api.put(f"{prop}/finance", json={"purchase_price": "120000", "area_m2": "80"}))
    paid = ok(api.post(f"{prop}/payments", json={"paid_on": "2026-12-01", "amount": "500"}), 201)
    comp = ok(api.post(f"{prop}/comparables", json={
        "description": "T2", "price": "99000", "area_m2": "70", "sold": True,
        "seen_on": "2026-12-01"}), 201)
    read = ok(api.get(prop))
    assert str(read["finance"]["purchase_price"]).startswith("120000")
    assert len(read["payments"]) == len(read["comparables"]) == 1
    ok(api.delete(f"{prop}/payments/{paid['id']}"), 204)
    ok(api.delete(f"{prop}/comparables/{comp['id']}"), 204)
    ok(api.delete(f"{prop}/payments/{paid['id']}"), 404)


def test_viewers_read_but_do_not_write(api, db, house, prop):
    db.set_role(house["id"], "viewer")
    ok(api.get(prop))
    ok(api.put(f"{prop}/finance", json={}), 403)
    ok(api.post(f"{prop}/payments", json={"paid_on": "2026-12-01", "amount": "1"}), 403)


def test_documents(api, db, base, prop):
    send = dict(params={"filename": "CPCV.pdf", "kind": "contract"}, content=PDF)
    stored = ok(api.post(f"{prop}/documents", **send), 201)
    assert "/documents/" in stored["storage_path"]
    assert ok(api.get(f"{prop}/documents/{stored['id']}/url"))["url"]
    ok(api.delete(f"{prop}/documents/{stored['id']}"), 204)
    assert not db.files
    ok(api.post(f"{prop}/documents", **send), 201)
    ok(api.delete(base), 204)
    assert not db.files and not db.tables["house_documents"]


def test_profile_and_fixed_costs(api, prop):
    body = {"property_type": "apartment", "energy_class": "B-", "postal_code": "1000-001"}
    ok(api.put(f"{prop}/profile", json=body))
    ok(api.put(f"{prop}/profile", json={**body, "city": "Lisboa"}))
    cost = ok(api.post(f"{prop}/costs", json={
        "kind": "condominium", "amount": "40", "frequency": "monthly"}), 201)
    read = ok(api.get(prop))
    assert read["profile"]["city"] == "Lisboa" and len(read["costs"]) == 1
    ok(api.put(f"{prop}/profile", json={"postal_code": "12"}), 422)
    ok(api.put(f"{prop}/profile", json={"build_year": 3}), 422)
    ok(api.delete(f"{prop}/costs/{cost['id']}"), 204)


def test_postal_code_lookup(api, monkeypatch):
    asked = []

    def fake(code):
        asked.append(code)
        return httpx.Response(
            200, request=httpx.Request("GET", "https://x"),
            json={"Localidade": "Lisboa", "Concelho": "Lisboa", "Distrito": "Lisboa",
                  "partes": [{"Artéria": "Rua A"}, {"Artéria": "Rua A"}, {"Artéria": ""}],
                  "pontos": [{"coordenadas": [38.0, -9.0]}, {"coordenadas": [40.0, -9.0]}]})

    monkeypatch.setattr(postal, "fetch", fake)
    found = ok(api.get("/postal-codes/1000-001"))
    assert (found["city"], found["streets"], asked) == ("Lisboa", ["Rua A"], ["1000-001"])
    assert (found["latitude"], found["longitude"]) == (39.0, -9.0)
    ok(api.get("/postal-codes/abc"), 422)
    del api.headers["Authorization"]
    ok(api.get("/postal-codes/1000-001"), 401)


def test_pdf_floor_plan_is_also_stored_as_a_picture(api, db, base, prop, monkeypatch):
    from app.routes import property as route

    monkeypatch.setattr(route, "first_page_png", lambda data: b"\x89PNG\r\n\x1a\nrest")
    send = {"content": PDF, "params": {"filename": "flat.pdf", "kind": "floor_plan"}}
    stored = ok(api.post(f"{prop}/documents", **send), 201)
    assert stored["mime_type"] == "application/pdf"
    rows = ok(api.get(prop))["documents"]
    assert [r["mime_type"] for r in rows] == ["application/pdf", "image/png"]
    assert rows[1]["storage_path"].endswith("-flat.png")
