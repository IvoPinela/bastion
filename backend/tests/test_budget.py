"""The personal budget route."""

from tests.test_api import api, base, db, house, ok  # noqa: F401


def test_budget_is_saved_and_refuses_numbers(api, db):
    db.tables["user_budgets"] = []
    assert api.get("/budget").json() is None
    ok(api.put("/budget", json={"salary": "1200.00"}))
    ok(api.put("/budget", json={"salary": "1300.00"}))
    assert len(db.tables["user_budgets"]) == 1
    assert ok(api.get("/budget"))["salary"] == "1300.00"
    ok(api.put("/budget", json={"payments": [
        {"name": "PT50 0000 1111 2222", "amount": "1", "day": 1}]}), 422)
    ok(api.put("/budget", json={"iban": "x"}), 422)
