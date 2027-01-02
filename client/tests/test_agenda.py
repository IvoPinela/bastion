from datetime import date
from decimal import Decimal
from types import SimpleNamespace as S

from logic.agenda import Reminder, add_months, alerts, done, tax_rows, totals

D = Decimal
TODAY = date(2026, 4, 20)


def tenant(**kwargs):
    values = {"id": 1, "name": "A", "start": date(2024, 6, 1), "end": None, "rent": D("800")}
    return S(**{**values, **kwargs})


def payment(month):
    return S(tenant_id=1, happened=date(2026, month, 2), kind="payment", amount=D("800"),
             item="", detail="", paid_by="owner")


def test_a_missing_rent_is_noticed_only_when_payments_are_written_down():
    assert [a.kind for a in alerts(TODAY, [tenant()], [payment(3)])
            if a.kind == "rent"] == ["rent"]
    assert not [a for a in alerts(TODAY, [tenant()], [payment(4)]) if a.kind == "rent"]
    assert not [a for a in alerts(TODAY, [tenant()], []) if a.kind == "rent"]


def test_contract_anniversary_certificate_and_tax():
    found = alerts(TODAY, [tenant(), tenant(id=2, name="B", end=date(2026, 6, 30))],
                   energy_year=2016, costs=[S(kind="property_tax", amount=D("600"),
                                              frequency="yearly")])
    assert {a.kind: a.due for a in found} == {
        "anniversary": date(2026, 6, 1), "contract_end": date(2026, 6, 30),
        "imi": date(2026, 5, 31)}
    later = alerts(date(2026, 8, 1), energy_year=2016)
    assert [(a.kind, a.due) for a in later] == [("certificate", date(2026, 12, 31))]


def test_reminders_repeat_from_the_same_day():
    once = Reminder(None, "x", TODAY)
    assert done(once) is None
    assert done(Reminder(None, "x", date(2026, 1, 31), 1)).due == date(2026, 2, 28)
    assert add_months(date(2026, 11, 30), 3) == date(2027, 2, 28)


def test_the_year_of_rents_and_expenses():
    costs = [S(kind="condominium", amount=D("30"), frequency="monthly"),
             S(kind="electricity", amount=D("50"), frequency="monthly")]
    events = [payment(1), payment(2),
              S(tenant_id=1, happened=date(2026, 3, 3), kind="repair", amount=D("120"),
                item="Tap", detail="", paid_by="owner")]
    rows = tax_rows(2026, date(2026, 12, 31), [tenant()], events, costs,
                    [(date(2026, 5, 1), "Store", D("99")), (date(2025, 5, 1), "Old", D("1"))])
    assert totals(rows) == {"income": D("1600"), "expense": D("480.00"), "check": D("99")}


def test_an_insurance_with_an_end_date_is_told_ahead():
    from types import SimpleNamespace

    def cost(ends_on, kind="home_insurance"):
        return SimpleNamespace(kind=kind, amount=Decimal(10), frequency="yearly",
                               note="Acme", ends_on=ends_on)

    today = date(2027, 1, 2)
    found = alerts(today, costs=[cost(date(2027, 2, 1)), cost(date(2027, 6, 1)),
                                 cost(date(2027, 1, 20), "internet"), cost(None)])
    assert [(a.kind, a.due, a.subject) for a in found] == [
        ("insurance", date(2027, 2, 1), "Acme")]
