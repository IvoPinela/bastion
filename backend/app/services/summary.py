"""Budget, spent and variance of one house.

Budgets include VAT, so variance is ``budget - (net + VAT)``: positive means
money left, negative means over budget.
"""

from collections.abc import Iterable
from dataclasses import dataclass
from decimal import Decimal
from uuid import UUID

ZERO = Decimal("0.00")


@dataclass(frozen=True)
class RoomBudget:
    room_id: UUID
    name: str
    budget: Decimal


@dataclass(frozen=True)
class LineAmount:
    net_amount: Decimal
    vat_amount: Decimal
    kind: str
    room_id: UUID | None = None
    material_id: UUID | None = None


@dataclass(frozen=True)
class Totals:
    net: Decimal = ZERO
    vat: Decimal = ZERO

    @property
    def total(self) -> Decimal:
        return self.net + self.vat

    def add(self, line: LineAmount) -> "Totals":
        return Totals(self.net + line.net_amount, self.vat + line.vat_amount)


@dataclass(frozen=True)
class HouseSummary:
    budget: Decimal
    spent: Totals

    @property
    def variance(self) -> Decimal:
        return self.budget - self.spent.total


@dataclass(frozen=True)
class RoomSummary(HouseSummary):
    room_id: UUID
    name: str


@dataclass(frozen=True)
class Summary:
    house: HouseSummary
    rooms: list[RoomSummary]
    unassigned: Totals
    """Lines without a room. Included in the house totals."""
    by_kind: dict[str, Totals]
    by_material: dict[UUID | None, Totals]
    """The ``None`` key holds lines without a material."""


def summarise(
    house_budget: Decimal,
    rooms: Iterable[RoomBudget],
    lines: Iterable[LineAmount],
) -> Summary:
    """Summarise the lines of a single house. Rooms keep the order given."""
    rooms = list(rooms)
    spent_by_room = {room.room_id: Totals() for room in rooms}
    house = unassigned = Totals()
    by_kind: dict[str, Totals] = {}
    by_material: dict[UUID | None, Totals] = {}

    for line in lines:
        house = house.add(line)
        if line.room_id is None:
            unassigned = unassigned.add(line)
        elif line.room_id in spent_by_room:
            spent_by_room[line.room_id] = spent_by_room[line.room_id].add(line)
        else:
            raise ValueError(f"line refers to unknown room {line.room_id}")
        by_kind[line.kind] = by_kind.get(line.kind, Totals()).add(line)
        by_material[line.material_id] = by_material.get(line.material_id, Totals()).add(line)

    return Summary(
        house=HouseSummary(house_budget, house),
        rooms=[
            RoomSummary(room.budget, spent_by_room[room.room_id], room.room_id, room.name)
            for room in rooms
        ],
        unassigned=unassigned,
        by_kind=by_kind,
        by_material=by_material,
    )
