"""Factors of the property and condominium works, for both repositories."""

from dataclasses import asdict, dataclass, replace
from decimal import Decimal
from uuid import UUID, uuid4

ZERO = Decimal("0.00")


@dataclass(frozen=True)
class Factors:
    land_m2: Decimal = ZERO
    land_price_m2: Decimal = ZERO
    median_price_m2: Decimal = ZERO
    """Typed by the owner, normally the INE median of the municipality."""
    median_source: str = ""
    adjustment: Decimal = ZERO
    attic_m2: Decimal = ZERO
    attic_price_m2: Decimal = ZERO
    outdoor_m2: Decimal = ZERO
    outdoor_price_m2: Decimal = ZERO


@dataclass(frozen=True)
class CondoWork:
    id: UUID | None
    title: str
    year: int
    done: bool
    total_cost: Decimal
    share_rate: Decimal
    """The owner's permilage as a percentage."""
    month: int = 0
    """1 to 12, or 0 when unknown."""
    payers: int = 0
    """How many owners split the cost, or 0 when unknown."""


class OutlookMemory:
    def factors(self, house_id: UUID) -> Factors:
        self._house(house_id)
        return self.__dict__.setdefault("_factors", {}).get(house_id, Factors())

    def save_factors(self, house_id: UUID, factors: Factors) -> None:
        self.factors(house_id)
        self._factors[house_id] = factors

    def condo_works(self, house_id: UUID) -> list[CondoWork]:
        self._house(house_id)
        found = self.__dict__.setdefault("_condo", {}).get(house_id, ())
        return sorted(found, key=lambda w: (w.year, w.month, w.title))

    def add_condo_work(self, house_id: UUID, work: CondoWork) -> None:
        self._condo_set(house_id, [*self.condo_works(house_id), replace(work, id=uuid4())])

    def delete_condo_work(self, house_id: UUID, work_id: UUID) -> None:
        self._condo_set(house_id, [w for w in self.condo_works(house_id) if w.id != work_id])

    def _condo_set(self, house_id: UUID, works: list) -> None:
        self._condo[house_id] = tuple(works)


def _money(value) -> Decimal:
    return Decimal(str(value)).quantize(Decimal("0.01"))


class OutlookHttp:
    def factors(self, house_id: UUID) -> Factors:
        path = f"/houses/{house_id}/outlook/factors"
        if path not in self._cache:
            row = self._send("GET", path).json()
            self._cache[path] = Factors(
                _money(row["land_m2"]), _money(row["land_price_m2"]),
                _money(row["median_price_m2"]), row["median_source"],
                Decimal(str(row["adjustment"])),
                *(_money(row[name]) for name in (
                    "attic_m2", "attic_price_m2", "outdoor_m2", "outdoor_price_m2")),
            ) if row else Factors()
        return self._cache[path]

    def save_factors(self, house_id: UUID, factors: Factors) -> None:
        body = {k: str(v) for k, v in asdict(factors).items()}
        self._write("PUT", f"/houses/{house_id}/outlook/factors", json=body)

    def condo_works(self, house_id: UUID) -> list[CondoWork]:
        path = f"/houses/{house_id}/outlook/works"
        if path not in self._cache:
            self._cache[path] = [
                CondoWork(UUID(r["id"]), r["title"], r["year"], r["done"],
                          _money(r["total_cost"]), Decimal(str(r["share_rate"])),
                          r["month"], r["payers"])
                for r in self._send("GET", path).json()
            ]
        return self._cache[path]

    def add_condo_work(self, house_id: UUID, work: CondoWork) -> None:
        body = {"title": work.title, "year": work.year, "done": work.done,
                "total_cost": str(work.total_cost), "share_rate": str(work.share_rate),
                "month": work.month, "payers": work.payers}
        self._write("POST", f"/houses/{house_id}/outlook/works", json=body)

    def delete_condo_work(self, house_id: UUID, work_id: UUID) -> None:
        self._write("DELETE", f"/houses/{house_id}/outlook/works/{work_id}")
