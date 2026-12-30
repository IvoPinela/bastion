from datetime import date
from decimal import Decimal as D
from uuid import uuid4

import pytest
from pydantic import ValidationError

from app.schemas import (
    ExpenseCreate, ExpenseLineCreate, HouseCreate, HouseRead, RoomCreate, SummaryRead)
from app.services.summary import LineAmount, RoomBudget, summarise

LINE = {"kind": "material", "net_amount": "100.00", "vat_rate": "23"}


def test_line_computes_vat_when_not_given():
    assert ExpenseLineCreate(**LINE).vat_amount == D("23.00")


def test_line_keeps_an_overridden_vat_and_accepts_no_room():
    line = ExpenseLineCreate(**LINE, vat_amount="22.99")
    assert line.vat_amount == D("22.99") and line.room_id is None


def test_json_numbers_stay_exact():
    line = ExpenseLineCreate.model_validate_json(
        '{"kind": "labour", "net_amount": 0.1, "vat_rate": 23}')
    assert line.net_amount == D("0.1") and line.vat_amount == D("0.02")


@pytest.mark.parametrize("change", [
    {"net_amount": None}, {"net_amount": "0"}, {"net_amount": "-5"},
    {"net_amount": "1.001"}, {"vat_rate": "-1"}, {"vat_amount": "-1"},
    {"kind": "food"}, {"house_id": str(uuid4())},
])
def test_invalid_lines_are_refused(change):
    with pytest.raises(ValidationError):
        ExpenseLineCreate(**{**LINE, **change})


def test_line_without_an_amount_is_refused():
    with pytest.raises(ValidationError):
        ExpenseLineCreate(kind="other", vat_rate="0")


def test_expense_needs_at_least_one_line():
    with pytest.raises(ValidationError):
        ExpenseCreate(spent_on=date(2026, 1, 1), supplier="Shop", lines=[])


@pytest.mark.parametrize(("model", "data"), [
    (HouseCreate, {"name": "  ", "budget": "1"}),
    (HouseCreate, {"name": "Home", "budget": "-1"}),
    (RoomCreate, {"name": "Hall", "budget": "10000000000"}),
])
def test_invalid_names_and_budgets_are_refused(model, data):
    with pytest.raises(ValidationError):
        model(**data)


def test_money_is_serialised_as_a_string():
    house = HouseRead(
        id=uuid4(), name="Home", budget="10.50", created_by=uuid4(),
        created_at="2026-01-01T00:00:00Z")
    assert house.model_dump(mode="json")["budget"] == "10.50"


def test_summary_schema_reads_the_domain_result():
    room = uuid4()
    result = summarise(
        D("10"), [RoomBudget(room, "Hall", D("5"))],
        [LineAmount(D("1"), D("0.23"), "other", room, None)])
    body = SummaryRead.model_validate(result).model_dump(mode="json")
    assert body["house"]["spent"] == {"net": "1.00", "vat": "0.23", "total": "1.23"}
    assert body["rooms"][0]["variance"] == "3.77"
    assert body["by_kind"][0]["kind"] == "other"
    assert body["by_material"][0]["material_id"] is None


def test_house_whose_creator_was_removed_can_still_be_read():
    house = HouseRead(
        id=uuid4(), name="Home", budget=0, created_by=None,
        created_at="2026-01-01T00:00:00Z")
    assert house.created_by is None
