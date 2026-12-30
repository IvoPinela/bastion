"""The renting scenario of a house: at most one record per house.

``InvestMemory`` and ``InvestHttp`` are mixed into ``InMemoryRepository`` and
``HttpRepository``.
"""

from dataclasses import asdict
from datetime import date
from decimal import Decimal
from uuid import UUID

from core.money import MAX_AMOUNT
from i18n import tr
from logic.invest import CONTRACT_RATES, Rental

_MONEY = ("rent", "condominium", "imi", "insurance", "maintenance")
_PERCENT = ("management_rate", "tax_rate", "sale_tax_rate")
_CHANGE = ("rent_growth", "appreciation_low", "appreciation_base", "appreciation_high",
           "other_return")


def check_rental(rental: Rental) -> Rental:
    valid = (
        rental.contract in CONTRACT_RATES
        and all(0 <= getattr(rental, name) <= MAX_AMOUNT for name in _MONEY)
        and all(0 <= getattr(rental, name) <= 100 for name in _PERCENT)
        and all(-50 <= getattr(rental, name) <= 50 for name in _CHANGE)
        and 0 <= rental.empty_months <= 12
        and 1 <= rental.years <= 40
    )
    if not valid:
        # Imported here: data.repository may import this module for its Protocol.
        from data.repository import RepositoryError

        raise RepositoryError(tr("Check the renting figures."))
    return rental


class InvestMemory:
    def _invest_store(self) -> dict[UUID, Rental]:
        # Created on first use, so the repository's __init__ needs no change.
        return self.__dict__.setdefault("_rentals", {})

    def invest(self, house_id: UUID) -> Rental | None:
        self._house(house_id)
        return self._invest_store().get(house_id)

    def save_invest(self, house_id: UUID, rental: Rental) -> None:
        self._house(house_id)
        self._invest_store()[house_id] = check_rental(rental)

    def delete_invest(self, house_id: UUID) -> None:
        self._house(house_id)
        self._invest_store().pop(house_id, None)


def _rental(row: dict) -> Rental:
    values = {
        name: Decimal(str(row[name]))
        for name in (*_MONEY, *_PERCENT, *_CHANGE, "empty_months")
    }
    when = row.get("purchase_date")
    return Rental(
        purchase_date=date.fromisoformat(when) if when else None,
        contract=row["contract"], years=row["years"], **values,
    )


class InvestHttp:
    def invest(self, house_id: UUID) -> Rental | None:
        path = f"/houses/{house_id}/invest"
        if path not in self._cache:
            row = self._send("GET", path).json()
            self._cache[path] = _rental(row) if row else None
        return self._cache[path]

    def save_invest(self, house_id: UUID, rental: Rental) -> None:
        body = asdict(check_rental(rental))
        for name, value in body.items():
            if isinstance(value, Decimal):
                body[name] = str(value)
            elif isinstance(value, date):
                body[name] = value.isoformat()
        self._write("PUT", f"/houses/{house_id}/invest", json=body)

    def delete_invest(self, house_id: UUID) -> None:
        self._write("DELETE", f"/houses/{house_id}/invest")
