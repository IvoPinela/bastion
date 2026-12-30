from decimal import Decimal as D
from uuid import uuid4

import pytest

from app.services.summary import LineAmount, RoomBudget, summarise

KITCHEN, BATH, EMPTY = uuid4(), uuid4(), uuid4()
TILE, PAINT = uuid4(), uuid4()
ROOMS = [
    RoomBudget(KITCHEN, "Kitchen", D("1000")),
    RoomBudget(BATH, "Bathroom", D("100")),
    RoomBudget(EMPTY, "Hall", D("50")),
]


def line(net, vat, room=None, kind="material", material=None):
    return LineAmount(D(net), D(vat), kind, room, material)


LINES = [
    line("100.00", "23.00", KITCHEN, material=TILE),
    line("200.00", "46.00", KITCHEN, kind="labour"),
    line("150.00", "9.00", BATH, material=PAINT),
    line("50.00", "11.50", kind="licence"),
    line("0.10", "0.02", material=TILE),
]


@pytest.fixture
def summary():
    return summarise(D("2000"), ROOMS, LINES)


def test_house_totals_include_lines_without_a_room(summary):
    house = summary.house
    assert (house.spent.net, house.spent.vat, house.spent.total) == (
        D("500.10"), D("89.52"), D("589.62"))
    assert house.budget == D("2000")
    assert house.variance == D("1410.38")


def test_house_equals_rooms_plus_unassigned(summary):
    for part in ("net", "vat", "total"):
        rooms = sum(getattr(r.spent, part) for r in summary.rooms)
        assert rooms + getattr(summary.unassigned, part) == getattr(summary.house.spent, part)
    assert summary.unassigned.total == D("61.62")


def test_room_budget_spent_and_variance(summary):
    by_id = {r.room_id: r for r in summary.rooms}
    assert [r.room_id for r in summary.rooms] == [KITCHEN, BATH, EMPTY]
    assert by_id[KITCHEN].spent.total == D("369.00")
    assert by_id[KITCHEN].variance == D("631.00")
    assert by_id[BATH].variance == D("-59.00")  # over budget
    assert by_id[EMPTY].spent.total == D("0.00")
    assert by_id[EMPTY].variance == D("50")


def test_totals_by_kind_and_material(summary):
    assert {k: t.total for k, t in summary.by_kind.items()} == {
        "material": D("282.12"), "labour": D("246.00"), "licence": D("61.50")}
    assert {m: t.total for m, t in summary.by_material.items()} == {
        TILE: D("123.12"), PAINT: D("159.00"), None: D("307.50")}
    assert summary.by_material[TILE].vat == D("23.02")


def test_empty_house():
    result = summarise(D("0"), [], [])
    assert result.house.spent.total == result.house.variance == D("0")
    assert result.by_kind == {} and result.by_material == {}


def test_line_pointing_at_an_unknown_room_is_an_error():
    with pytest.raises(ValueError):
        summarise(D("0"), ROOMS, [line("1", "0", uuid4())])
