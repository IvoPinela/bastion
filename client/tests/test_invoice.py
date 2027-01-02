"""A read invoice fills the expense form without replacing what was typed."""

from datetime import date
from types import SimpleNamespace
from uuid import uuid4

import flet as ft

from data.demo import demo_repository
from data.repository import RepositoryError
from logic import vision
from logic.forms import ExpenseForm, LineForm, fill_from_invoice, validate
from screens.add_expense import AddExpenseScreen

FOUND = {
    "supplier": "Ribeiro", "date": "2026-12-14", "total": "123.00", "checked": True,
    "lines": [{"description": "Glue", "amount": "100.00", "rate": "23", "vat": ""}],
}


def test_an_empty_form_is_filled_and_keeps_the_room():
    room = uuid4()
    form = ExpenseForm(uuid4(), date(2027, 1, 2), lines=[LineForm(room_id=room)])
    assert fill_from_invoice(form, FOUND)
    assert (form.supplier, form.spent_on) == ("Ribeiro", date(2026, 12, 14))
    assert [(x.amount, x.room_id) for x in form.lines] == [("100.00", room)]
    assert validate(form)[0] is not None


def test_typed_fields_are_never_replaced():
    for typed in (LineForm(amount="5"), LineForm(description="mine"),
                  LineForm(rate="6", rate_chosen=True)):
        form = ExpenseForm(
            uuid4(), date(2027, 1, 2), supplier="Mine", date_chosen=True, lines=[typed])
        assert not fill_from_invoice(form, FOUND)
        assert (form.supplier, form.spent_on, form.lines) == ("Mine", date(2027, 1, 2), [typed])


def _screen(repo, run):
    house = repo.list_houses()[0]
    page = SimpleNamespace(update=lambda: None, run_thread=run, platform=None, web=True)
    app = SimpleNamespace(
        repo=repo, page=page, picker=ft.FilePicker(), invoice_picker=ft.FilePicker())
    app.form_screen = screen = AddExpenseScreen(app, ExpenseForm(house.id, date(2027, 1, 2)))
    return screen


def _picked(name="a.jpg", data=b"\xff\xd8\xff"):
    return [SimpleNamespace(name=name, size=len(data), bytes=data)]


def test_the_picture_stays_attached_and_a_cancelled_answer_is_dropped(monkeypatch):
    monkeypatch.setattr(vision, "invoice_in", lambda data: FOUND)
    later = []
    screen = _screen(demo_repository(), later.append)
    screen.read_invoice(_picked())
    screen.cancel_reading()
    later[0]()
    assert (screen.form.supplier, len(screen.form.attachments)) == ("", 1)
    screen.read_invoice(_picked())
    later[1]()
    assert screen.form.supplier == "Ribeiro" and screen.reading is None


def test_a_failure_leaves_the_form_to_be_typed(monkeypatch):
    def down(data):
        raise vision.VisionError("The local AI did not answer. Check that Ollama is running.")

    monkeypatch.setattr(vision, "invoice_in", down)
    screen = _screen(demo_repository(), lambda work: work())
    screen.read_invoice(_picked())
    assert screen.reading is None and "Ollama" in screen.read_note
    try:
        screen.app.repo.read_invoice(screen.form.house_id, b"GIF89a")
    except RepositoryError:
        pass
    else:
        raise AssertionError("only pictures and PDFs are read")
