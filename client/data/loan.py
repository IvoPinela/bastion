"""The home loan of a house, typed by the user from the bank statement.

``LoanMemory`` and ``LoanHttp`` are mixed into ``InMemoryRepository`` and
``HttpRepository``. Bastion never connects to the bank.
"""

from dataclasses import asdict, dataclass, replace
from datetime import date
from decimal import Decimal
from uuid import UUID, uuid4

from core.money import MAX_AMOUNT
from i18n import tr
from logic.loan import FIXED, MAX_MONTHS, VARIABLE


@dataclass(frozen=True)
class Loan:
    capital: Decimal
    """Still owed. Zero means paid off."""
    rate_type: str
    rate: Decimal
    """Annual percentage: the Euribor if variable, the whole rate if fixed."""
    spread: Decimal
    months: int
    insurance: Decimal = Decimal("0.00")
    """Monthly premiums linked to the loan. Zero means not set."""
    borrowed: Decimal = Decimal("0.00")
    """Amount first lent. Zero means not set."""

    @property
    def annual_rate(self) -> Decimal:
        # A very negative Euribor never turns into the bank paying interest.
        return max(self.rate + self.spread, Decimal("0"))


@dataclass(frozen=True)
class LoanChange:
    """New conditions agreed with the bank, with what they replaced."""

    id: UUID | None
    on_date: date
    rate_type: str
    rate: Decimal
    spread: Decimal
    capital: Decimal
    months: int
    previous_rate: Decimal
    """Whole annual rate before the change."""

    @property
    def annual_rate(self) -> Decimal:
        return max(self.rate + self.spread, Decimal("0"))


def apply_change(loan: Loan, on_date: date, rate_type: str, rate: Decimal,
                 spread: Decimal) -> tuple[Loan, LoanChange]:
    new = check_loan(replace(loan, rate_type=rate_type, rate=rate, spread=spread))
    return new, LoanChange(None, on_date, new.rate_type, new.rate, new.spread, new.capital,
                           new.months, loan.annual_rate)


def check_loan(loan: Loan) -> Loan:
    valid = (
        loan.rate_type in (VARIABLE, FIXED)
        and 0 <= loan.capital <= MAX_AMOUNT
        and 0 <= loan.insurance <= MAX_AMOUNT
        and 0 <= loan.borrowed <= MAX_AMOUNT
        and -10 <= loan.rate <= 100
        and 0 <= loan.spread <= 100
        and 0 <= loan.months <= MAX_MONTHS
        and (loan.months > 0) == (loan.capital > 0)
    )
    if not valid:
        # Imported here: data.repository imports this module for its Protocol.
        from data.repository import RepositoryError

        raise RepositoryError(tr("Check the loan figures."))
    return replace(loan, spread=Decimal("0")) if loan.rate_type == FIXED else loan


class LoanMemory:
    def _loan_store(self) -> dict[UUID, Loan]:
        # Created on first use, so the repository's __init__ needs no change.
        return self.__dict__.setdefault("_loans", {})

    def loan(self, house_id: UUID) -> Loan | None:
        self._house(house_id)
        return self._loan_store().get(house_id)

    def save_loan(self, house_id: UUID, loan: Loan) -> None:
        self._house(house_id)
        self._loan_store()[house_id] = check_loan(loan)

    def delete_loan(self, house_id: UUID) -> None:
        self._house(house_id)
        self._loan_store().pop(house_id, None)

    def loan_changes(self, house_id: UUID) -> list[LoanChange]:
        self._house(house_id)
        found = self.__dict__.setdefault("_loan_changes", {}).get(house_id, ())
        return sorted(found, key=lambda c: c.on_date, reverse=True)

    def add_loan_change(self, house_id: UUID, change: LoanChange) -> None:
        items = [*self.loan_changes(house_id), replace(change, id=uuid4())]
        self._loan_changes[house_id] = tuple(items)

    def delete_loan_change(self, house_id: UUID, change_id: UUID) -> None:
        items = [c for c in self.loan_changes(house_id) if c.id != change_id]
        self._loan_changes[house_id] = tuple(items)


def _loan(row: dict) -> Loan:
    return Loan(
        Decimal(str(row["capital"])).quantize(Decimal("0.01")),
        row["rate_type"],
        Decimal(str(row["rate"])),
        Decimal(str(row["spread"])),
        row["months"],
        Decimal(str(row["insurance"])).quantize(Decimal("0.01")),
        Decimal(str(row.get("borrowed", 0))).quantize(Decimal("0.01")),
    )


def _change(row: dict) -> LoanChange:
    return LoanChange(
        UUID(row["id"]), date.fromisoformat(row["on_date"]), row["rate_type"],
        Decimal(str(row["rate"])), Decimal(str(row["spread"])),
        Decimal(str(row["capital"])).quantize(Decimal("0.01")), row["months"],
        Decimal(str(row["previous_rate"])),
    )


class LoanHttp:
    def loan(self, house_id: UUID) -> Loan | None:
        path = f"/houses/{house_id}/loan"
        if path not in self._cache:
            row = self._send("GET", path).json()
            self._cache[path] = _loan(row) if row else None
        return self._cache[path]

    def save_loan(self, house_id: UUID, loan: Loan) -> None:
        body = {
            key: value if key in ("rate_type", "months") else str(value)
            for key, value in asdict(check_loan(loan)).items()
        }
        self._write("PUT", f"/houses/{house_id}/loan", json=body)

    def delete_loan(self, house_id: UUID) -> None:
        self._write("DELETE", f"/houses/{house_id}/loan")

    def loan_changes(self, house_id: UUID) -> list[LoanChange]:
        path = f"/houses/{house_id}/loan/changes"
        if path not in self._cache:
            self._cache[path] = [_change(r) for r in self._send("GET", path).json()]
        return self._cache[path]

    def add_loan_change(self, house_id: UUID, change: LoanChange) -> None:
        body = {
            key: value if key in ("rate_type", "months") else str(value)
            for key, value in asdict(change).items() if key != "id"
        }
        self._write("POST", f"/houses/{house_id}/loan/changes", json=body)

    def delete_loan_change(self, house_id: UUID, change_id: UUID) -> None:
        self._write("DELETE", f"/houses/{house_id}/loan/changes/{change_id}")
