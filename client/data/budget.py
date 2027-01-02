"""The budget of the signed-in person, not of a house, for both repositories."""

from dataclasses import asdict, replace
from datetime import date
from decimal import Decimal

from i18n import tr
from logic.budget import (
    Account, Budget, Certificate, Due, Investment, Limit, Movement, Snapshot, check,
)
from logic.wealth import snapshot

_MONEY = ("salary", "holiday", "christmas", "meal_day", "flex", "food",
          "flex_spending", "other")
_PLAIN = ("holiday_month", "christmas_month", "meal_days", "meal_mode", "save_rate",
          "confirmed", "version")
CHANGED = ("The budget was changed on another device. "
           "The latest one was loaded; check it and try again.")


def to_json(budget: Budget) -> dict:
    def plain(value):
        if isinstance(value, Decimal):
            return str(value)
        if isinstance(value, date):
            return value.isoformat()
        if isinstance(value, dict):
            return {k: plain(v) for k, v in value.items()}
        if isinstance(value, list | tuple):
            return [plain(v) for v in value]
        return value

    return plain(asdict(budget))


def from_json(data: dict) -> Budget:
    return Budget(
        **{n: Decimal(str(data[n])) for n in _MONEY if n in data},
        **{n: data[n] for n in _PLAIN if n in data},
        accounts=tuple(Account(a["kind"], Decimal(str(a["balance"])))
                       for a in data.get("accounts", ())),
        certificates=tuple(
            Certificate(c["kind"], c["series"], Decimal(str(c["amount"])),
                        date.fromisoformat(c["bought"]), Decimal(str(c["rate"])))
            for c in data.get("certificates", ())),
        payments=tuple(Due(p["name"], Decimal(str(p["amount"])), p["day"], p["month"])
                       for p in data.get("payments", ())),
        investments=tuple(
            Investment(i["kind"], i["name"], Decimal(str(i["invested"])),
                       Decimal(str(i["value"])), date.fromisoformat(i["updated"]))
            for i in data.get("investments", ())),
        movements=tuple(
            Movement(date.fromisoformat(m["on"]), Decimal(str(m["amount"])), m["category"],
                     m.get("description", ""))
            for m in data.get("movements", ())),
        history=tuple(Snapshot(s["month"], Decimal(str(s["total"])))
                      for s in data.get("history", ())),
        limits=tuple(Limit(x["category"], Decimal(str(x["amount"])))
                     for x in data.get("limits", ())),
    )


def _checked(budget: Budget) -> Budget:
    if not check(budget):
        # Imported here: data.repository imports the modules of its Protocol.
        from data.repository import RepositoryError

        raise RepositoryError(tr("Check the figures. Never type account or card numbers."))
    return budget


class BudgetMemory:
    def budget(self) -> Budget:
        return self.__dict__.get("_budget", Budget())

    def save_budget(self, budget: Budget) -> None:
        budget = _checked(snapshot(budget, date.today()))
        if budget.version != self.budget().version:
            from data.repository import ConflictError

            raise ConflictError(tr(CHANGED))
        self._budget = replace(budget, version=budget.version + 1)


class BudgetHttp:
    def budget(self) -> Budget:
        if "/budget" not in self._cache:
            row = self._send("GET", "/budget").json()
            self._cache["/budget"] = from_json(row) if row else Budget()
        return self._cache["/budget"]

    def save_budget(self, budget: Budget) -> None:
        self._write("PUT", "/budget",
                    json=to_json(_checked(snapshot(budget, date.today()))))
