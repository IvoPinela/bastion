from datetime import date
from decimal import Decimal as D
from pathlib import Path
from uuid import uuid4

import pytest

from data.demo import demo_repository
from data.memory import InMemoryRepository
from data.models import NewExpense, NewLine
from data.repository import RepositoryError
from logic.formatting import day, money, parse_amount, rate
from logic.forms import ExpenseForm, LineForm, totals, validate
from logic.insights import (
    budget_status, default_line, recent_suppliers, saved_message, setup_steps,
)

TODAY = date(2026, 12, 30)
CLIENT = Path(__file__).resolve().parents[1]
BACKEND = CLIENT.parent / "backend" / "app" / "services"


@pytest.mark.parametrize("name", ["money.py", "summary.py", "finance.py"])
def test_core_is_identical_to_the_backend(name):
    assert (CLIENT / "core" / name).read_text("utf-8") == (BACKEND / name).read_text("utf-8")


@pytest.mark.parametrize(
    ("text", "expected"),
    [
        ("12", "12.00"), ("12.5", "12.50"), ("12,50", "12.50"), ("1,234", "1234.00"),
        ("1,234.56", "1234.56"), ("1.234,56", "1234.56"), ("€ 7", "7.00"), ("0", "0.00"),
    ],
)
def test_parse_amount(text, expected):
    assert parse_amount(text) == D(expected)


@pytest.mark.parametrize("text", ["", "abc", "-1", "1.234", "12.345", "1,23,4", "NaN", "1e3"])
def test_parse_amount_refuses_unclear_input(text):
    assert parse_amount(text) is None


def test_formatting():
    assert money(D("1234.5")) == "€1,234.50"
    assert money(D("-3")) == "-€3.00"
    assert rate(D("23.00")) == "23%" and rate(D("0.00")) == "0%" and rate(D("6.5")) == "6.5%"
    assert day(TODAY, TODAY) == "Today"
    assert day(date(2026, 12, 29), TODAY) == "Yesterday"
    assert day(date(2026, 1, 5), TODAY) == "05/01/2026"


def filled(house_id, **line):
    values = {"amount": "100", "rate": "23"} | line
    return ExpenseForm(house_id, TODAY, supplier="Shop", lines=[LineForm(**values)])


def test_validate_computes_vat_and_totals():
    form = filled(uuid4())
    form.lines.append(LineForm(amount="0,50"))  # 0.115 rounds up
    new, errors = validate(form)
    assert errors == {}
    assert [line.vat_amount for line in new.lines] == [D("23.00"), D("0.12")]
    assert totals(form) == (D("100.50"), D("23.12"))


def test_invoice_vat_overrides_the_computed_one():
    new, _ = validate(filled(uuid4(), vat="22.99"))
    assert new.lines[0].vat_amount == D("22.99")


@pytest.mark.parametrize(
    ("line", "key"),
    [
        ({"amount": ""}, "0.amount"), ({"amount": "0"}, "0.amount"),
        ({"amount": "-5"}, "0.amount"), ({"rate": ""}, "0.rate"),
        ({"rate": "1000"}, "0.rate"), ({"vat": "x"}, "0.vat"),
        ({"new_material": " "}, "0.material"),
    ],
)
def test_validate_reports_the_field(line, key):
    new, errors = validate(filled(uuid4(), **line))
    assert new is None and key in errors


def test_supplier_is_required():
    form = filled(uuid4())
    form.supplier = "  "
    assert "supplier" in validate(form)[1]


def test_draft_is_kept_only_with_typed_content():
    assert not ExpenseForm(uuid4(), TODAY).has_content()
    assert ExpenseForm(uuid4(), TODAY, supplier="x").has_content()


@pytest.fixture
def repo():
    return demo_repository(TODAY)


def test_demo_summary_adds_up(repo):
    assert repo.is_demo
    for house in repo.list_houses():
        summary = repo.summary(house.id)
        rooms = sum(r.spent.total for r in summary.rooms)
        assert rooms + summary.unassigned.total == summary.house.spent.total
        assert summary.house.spent.total == sum(e.total for e in repo.list_expenses(house.id))


def test_houses_are_isolated(repo):
    home, cottage = repo.list_houses()
    porch = repo.list_rooms(cottage.id)[0]
    assert porch.id not in {r.id for r in repo.list_rooms(home.id)}
    line = NewLine(D("1.00"), D("23"), D("0.23"), room_id=porch.id)
    with pytest.raises(RepositoryError):
        repo.add_expense(home.id, NewExpense(TODAY, "Shop", (line,)))
    with pytest.raises(RepositoryError):
        repo.delete_expense(cottage.id, repo.list_expenses(home.id)[0].id)


def test_room_with_expenses_cannot_be_deleted(repo):
    home = repo.list_houses()[0]
    kitchen, *_, bedroom = repo.list_rooms(home.id)
    with pytest.raises(RepositoryError, match="cannot be deleted"):
        repo.delete_room(home.id, kitchen.id)
    repo.delete_room(home.id, bedroom.id)
    assert bedroom not in repo.list_rooms(home.id)


def test_duplicate_room_name_is_refused(repo):
    with pytest.raises(RepositoryError, match="already"):
        repo.add_room(repo.list_houses()[0].id, " kitchen ", D("1"))


def test_new_material_is_created_once(repo):
    home = repo.list_houses()[0]
    before = len(repo.list_materials(home.id))
    for name in ("Glass", "glass"):
        new, _ = validate(filled(home.id, new_material=name))
        repo.add_expense(home.id, new)
    assert len(repo.list_materials(home.id)) == before + 1


def test_refused_expense_creates_nothing(repo):
    home = repo.list_houses()[0]
    before = repo.list_materials(home.id), repo.list_expenses(home.id)
    good = NewLine(D("1.00"), D("23"), D("0.23"), new_material="Glass")
    bad = NewLine(D("0.00"), D("23"), D("0.00"))
    with pytest.raises(RepositoryError):
        repo.add_expense(home.id, NewExpense(TODAY, "Shop", (good, bad)))
    assert (repo.list_materials(home.id), repo.list_expenses(home.id)) == before


def test_delete_and_restore(repo):
    home = repo.list_houses()[0]
    total = repo.summary(home.id).house.spent.total
    removed = repo.delete_expense(home.id, repo.list_expenses(home.id)[0].id)
    assert repo.summary(home.id).house.spent.total == total - removed.total
    repo.restore_expense(removed)
    assert repo.summary(home.id).house.spent.total == total


def test_drafts_are_copies(repo):
    home = repo.list_houses()[0]
    draft = repo.list_drafts(home.id)[0]
    draft.supplier = "Changed"
    assert repo.list_drafts(home.id)[0].supplier == "Tile Depot"
    repo.delete_draft(home.id, draft.id)
    assert repo.list_drafts(home.id) == []


def test_budget_status(repo):
    by_name = {r.name: budget_status(r) for r in repo.summary(repo.list_houses()[0].id).rooms}
    assert by_name["Bathroom"].over and by_name["Bathroom"].fraction == 1.0
    assert by_name["Bathroom"].text.startswith("Over budget by")
    assert not by_name["Kitchen"].over and 0 < by_name["Kitchen"].fraction < 1
    assert by_name["Bedroom"].text == "No budget set" and not by_name["Bedroom"].over


def test_defaults_come_from_the_last_expense(repo):
    home = repo.list_houses()[0]
    expenses, rooms = repo.list_expenses(home.id), repo.list_rooms(home.id)
    line = default_line(expenses, rooms)
    assert (line.room_id, line.rate, line.kind.value) == (rooms[0].id, "23", "labour")
    assert default_line([], rooms) == LineForm()
    assert recent_suppliers(expenses, 3) == ["Rui Plumbing", "Color Center", "Kitchen Studio"]


def test_saved_message_shows_the_new_room_total(repo):
    home = repo.list_houses()[0]
    bathroom = repo.list_rooms(home.id)[1]
    new, _ = validate(filled(home.id, room_id=bathroom.id))
    expense = repo.add_expense(home.id, new)
    message = saved_message(repo.summary(home.id), expense)
    assert message.startswith("Saved €123.00. Bathroom: €")
    assert "of €2,200.00 (over budget)" in message


def test_setup_progress_of_a_new_house():
    repo = InMemoryRepository()
    house = repo.add_house("New", D("0"))
    steps = setup_steps(house, [], [])
    assert sum(done for _, done in steps) == 1 and len(steps) == 5
    assert repo.summary(house.id).house.spent.total == D("0")
