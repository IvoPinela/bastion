"""The home loan of a house, typed by the user from the bank statement.

``LoanMemory`` and ``LoanHttp`` are mixed into ``InMemoryRepository`` and
``HttpRepository``. Bastion never connects to the bank.
"""

from dataclasses import asdict, dataclass, replace
from decimal import Decimal
from uuid import UUID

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

    @property
    def annual_rate(self) -> Decimal:
        # A very negative Euribor never turns into the bank paying interest.
        return max(self.rate + self.spread, Decimal("0"))


def check_loan(loan: Loan) -> Loan:
    valid = (
        loan.rate_type in (VARIABLE, FIXED)
        and 0 <= loan.capital <= MAX_AMOUNT
        and 0 <= loan.insurance <= MAX_AMOUNT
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


def _loan(row: dict) -> Loan:
    return Loan(
        Decimal(str(row["capital"])).quantize(Decimal("0.01")),
        row["rate_type"],
        Decimal(str(row["rate"])),
        Decimal(str(row["spread"])),
        row["months"],
        Decimal(str(row["insurance"])).quantize(Decimal("0.01")),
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
