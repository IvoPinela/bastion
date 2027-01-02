"""Expenses and files sent again by a phone that lost the answer are saved once."""

from uuid import uuid4

import httpx

from tests.test_api import PDF, api, base, db, house, line, new_expense, ok  # noqa: F401


def send(api, base, expense_id, *lines):
    return new_expense(api, base, *lines, id=expense_id)


def upload(api, base, expense_id, upload_id):
    return api.post(
        f"{base}/expenses/{expense_id}/attachments",
        params={"filename": "Invoice.pdf", "upload_id": upload_id}, content=PDF,
    )


def test_the_same_expense_sent_twice_is_saved_once(api, db, base):
    expense_id = str(uuid4())
    first = ok(send(api, base, expense_id, line(), line()), 201)
    assert first["id"] == expense_id
    assert ok(send(api, base, expense_id, line(), line()), 201) == first
    assert len(db.tables["expenses"]) == 1
    assert len(db.tables["expense_lines"]) == 2


def test_an_attempt_that_stopped_after_the_header_is_completed(api, db, base):
    expense_id = str(uuid4())
    db.failures[("insert", "expense_lines")] = httpx.ReadTimeout("x")
    ok(send(api, base, expense_id), 503)
    assert len(ok(send(api, base, expense_id), 201)["lines"]) == 1
    assert len(db.tables["expenses"]) == 1
    assert len(db.tables["expense_lines"]) == 1


def test_a_refused_expense_leaves_nothing(api, db, base):
    ok(send(api, base, str(uuid4()), line(room_id=str(uuid4()))), 422)
    assert db.tables["expenses"] == [] and db.tables["expense_lines"] == []


def test_an_id_from_another_house_is_refused(api, db, base):
    expense_id = str(uuid4())
    ok(send(api, base, expense_id), 201)
    other = ok(api.post("/houses", json={"name": "Flat", "budget": "0"}), 201)
    ok(send(api, f"/houses/{other['id']}", expense_id), 409)
    assert len(db.tables["expenses"]) == 1


def test_the_same_file_sent_twice_is_kept_once(api, db, base):
    expense = ok(send(api, base, str(uuid4())), 201)
    upload_id = str(uuid4())
    first = ok(upload(api, base, expense["id"], upload_id), 201)
    assert first["id"] == upload_id
    assert ok(upload(api, base, expense["id"], upload_id), 201) == first
    assert len(db.tables["attachments"]) == 1 and len(db.files) == 1


def test_applied_expenses_are_kept_when_a_sender_omits_them(api, db):
    db.tables["user_budgets"] = []
    mine = str(uuid4())
    ok(api.put("/budget", json={"salary": "1000", "applied": [mine]}))
    saved = ok(api.put("/budget", json={"salary": "1100", "version": 1}))  # the desktop
    assert saved["applied"] == [mine]
    assert ok(api.get("/budget"))["applied"] == [mine]
