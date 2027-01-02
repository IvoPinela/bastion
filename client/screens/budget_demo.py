"""Invented budget figures for the demo."""

from datetime import date, timedelta
from decimal import Decimal

from i18n import tr
from logic import budget as b
from logic import wealth as w


def seed_budget(repo) -> None:
    """Invented figures for the demo."""
    today = date.today()
    repo.save_budget(b.Budget(
        salary=Decimal("1450.00"), holiday=Decimal("1450.00"),
        christmas=Decimal("1450.00"), meal_day=Decimal("9.60"), flex=Decimal("80.00"),
        food=Decimal("260.00"), flex_spending=Decimal("60.00"), other=Decimal("190.00"),
        accounts=(b.Account("main", Decimal("900.00")),
                  b.Account("savings", Decimal("2500.00"))),
        certificates=(b.Certificate("aforro", "F", Decimal("3000.00"),
                                    today.replace(year=today.year - 1, day=1),
                                    Decimal("2.5")),),
        investments=(
            b.Investment("ppr", tr("Example PPR"), Decimal("1500.00"), Decimal("1610.00"), today),
            b.Investment("funds", tr("Example world fund"), Decimal("2000.00"),
                         Decimal("2240.00"), today)),
        movements=tuple(
            b.Movement(today.replace(day=1), Decimal(amount), w.category_of(name), name)
            for name, amount in (("Continente", "84.30"), ("Galp", "60.00"),
                                 ("EDP", "47.15"), ("Farmacia Central", "18.90"),
                                 ("Netflix", "11.99")))
        + tuple(b.Movement((today.replace(day=1) - timedelta(days=1)).replace(day=1),
                           Decimal(amount), w.category_of(name), name)
                for name, amount in (("EDP", "44.80"), ("Netflix", "11.99"))),
        limits=(b.Limit("food", Decimal("250.00")), b.Limit("transport", Decimal("50.00")),
                b.Limit("electricity", Decimal("60.00")), b.Limit("gym", Decimal("35.00")),
                b.Limit("netflix", Decimal("12.00"))),
        history=(b.Snapshot(f"{today.year - 1}-{today.month:02d}", Decimal("7400.00")),),
        payments=(b.Due("Internet", Decimal("35.00"), 8),
                  b.Due(tr("Car insurance"), Decimal("240.00"), 15, today.month % 12 + 1)),
    ))
