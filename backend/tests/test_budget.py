"""The personal budget route."""

from tests.test_api import api, base, db, house, ok  # noqa: F401


def test_budget_is_saved_and_refuses_numbers(api, db):
    db.tables["user_budgets"] = []
    assert api.get("/budget").json() is None
    ok(api.put("/budget", json={"salary": "1200.00"}))
    ok(api.put("/budget", json={"salary": "1300.00", "version": 1}))
    assert len(db.tables["user_budgets"]) == 1
    assert ok(api.get("/budget"))["salary"] == "1300.00"
    ok(api.put("/budget", json={"payments": [
        {"name": "PT50 0000 1111 2222", "amount": "1", "day": 1}]}), 422)
    ok(api.put("/budget", json={"iban": "x"}), 422)


def test_a_save_from_old_data_is_refused(api, db):
    db.tables["user_budgets"] = []
    assert ok(api.put("/budget", json={"salary": "1000"}))["version"] == 1
    # A second device saves over the same version the first one read.
    assert ok(api.put("/budget", json={"salary": "1100", "version": 1}))["version"] == 2
    refused = ok(api.put("/budget", json={"salary": "900", "version": 1}), 409)
    assert "another device" in refused["detail"]
    ok(api.put("/budget", json={"salary": "900"}), 409)  # an app that sends no version
    ok(api.put("/budget", json={"salary": "900", "version": 7}), 409)
    assert ok(api.get("/budget")) == {**ok(api.get("/budget")), "salary": "1100", "version": 2}
    assert "version" not in db.tables["user_budgets"][0]["data"]


def test_the_version_is_checked_by_the_write_itself(api, db):
    db.tables["user_budgets"] = []
    ok(api.put("/budget", json={"salary": "1000"}))
    db.calls.clear()
    ok(api.put("/budget", json={"salary": "1100", "version": 1, "applied": []}))
    assert db.calls == [("update", "user_budgets")]  # nothing read first


def test_before_the_migration_reading_works_and_saving_is_refused(api, db):
    db.budget_versions = False
    db.tables["user_budgets"] = [{"user_id": db.user_id, "data": {"salary": "1000"}}]
    assert ok(api.get("/budget"))["version"] == 1
    refused = ok(api.put("/budget", json={"salary": "1", "version": 1}), 503)
    assert "database is updated" in refused["detail"]
    assert db.tables["user_budgets"][0]["data"] == {"salary": "1000"}
