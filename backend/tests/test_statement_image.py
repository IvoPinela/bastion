"""A screenshot of a statement becomes lines of text; nothing is saved."""

import pytest
from fastapi import HTTPException

from app.routes.budget import read_statement_image
from app.services import vision


def test_lines_come_from_the_local_model(monkeypatch):
    monkeypatch.setattr(vision, "_ask", lambda *a, **k: {"items": [
        {"date": "2027-01-02", "description": "Lidl; Lisboa", "amount": -20.5},
        {"date": "yesterday", "description": "x", "amount": 1},
    ]})
    assert read_statement_image(None, b"\x89PNG...") == {"text": "2027-01-02;Lidl Lisboa;20,50"}


def test_only_pictures_are_accepted():
    with pytest.raises(HTTPException) as error:
        read_statement_image(None, b"%PDF-1.7")
    assert error.value.status_code == 422
