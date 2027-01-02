"""An invoice becomes a checked suggestion; nothing is saved."""

from datetime import date
from uuid import uuid4

import pytest
from fastapi import HTTPException

from app.routes import vision as route
from app.services import vision

TODAY = date(2027, 1, 2)
ANSWER = {
    "supplier": "Materiais  Ribeiro\n", "date": "2026-12-14", "total": 309.22,
    "taxes": [{"rate": 23, "net": 251.4, "vat": 57.82}],
    "items": [{"description": "Glue", "net": 91.2, "rate": 23},
              {"description": "Tiles", "net": 136.5, "rate": 23},
              {"description": "Grout", "net": 23.7, "rate": 23}],
}


def test_lines_follow_the_invoice_to_the_cent():
    found = vision.check_invoice(ANSWER, TODAY)
    assert (found["supplier"], found["date"], found["total"], found["checked"]) == (
        "Materiais Ribeiro", "2026-12-14", "309.22", True)
    assert [(x["amount"], x["rate"], x["vat"]) for x in found["lines"]] == [
        ("91.20", "23", ""), ("136.50", "23", ""), ("23.70", "23", "5.44")]


def test_items_that_disagree_are_summed_up_per_rate():
    gross = [{"description": "Glue", "net": 112.18, "rate": 23}]
    found = vision.check_invoice({**ANSWER, "items": gross}, TODAY)
    assert found["lines"] == [
        {"description": "Glue", "amount": "251.40", "rate": "23", "vat": ""}]
    assert found["checked"]


def test_nothing_in_the_answer_is_trusted():
    found = vision.check_invoice({
        "supplier": ["x"], "date": "2026-02-31", "total": "1 euro",
        "taxes": [{"rate": 500, "net": 1, "vat": 1}, "no", {"rate": 23, "net": -4}],
        "items": [{"description": "x", "net": float("nan"), "rate": 23},
                  {"description": "y", "net": 1e30, "rate": True}],
    }, TODAY)
    assert found == {"supplier": "", "date": "", "total": "", "lines": [], "checked": False}
    assert vision.check_invoice({"date": "2031-01-01"}, TODAY)["date"] == ""
    wrong = vision.check_invoice({**ANSWER, "total": 1}, TODAY)
    assert wrong["lines"] and not wrong["checked"]


def test_only_pictures_and_pdf_reach_the_model(monkeypatch):
    monkeypatch.setattr(route, "require_role", lambda *a: None)
    seen = []
    monkeypatch.setattr(vision, "invoice_in", lambda data: seen.append(data) or {})
    picture = b"\xff\xd8\xff-jpeg"
    assert route.read_invoice(uuid4(), None, None, picture) == {}
    for data in (b"", b"hello", b"%PDF-1.4 broken"):
        with pytest.raises(HTTPException) as error:
            route.read_invoice(uuid4(), None, None, data)
        assert error.value.status_code == 422
    assert seen == [picture]


def test_a_model_that_does_not_answer_is_a_503(monkeypatch):
    def down(data):
        raise vision.VisionError("The local AI did not answer.")

    monkeypatch.setattr(route, "require_role", lambda *a: None)
    monkeypatch.setattr(vision, "invoice_in", down)
    with pytest.raises(HTTPException) as error:
        route.read_invoice(uuid4(), None, None, b"\xff\xd8\xff")
    assert error.value.status_code == 503
