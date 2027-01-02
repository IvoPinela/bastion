"""Pockets, split, certificates, simulations, dates and the budget screen."""

from dataclasses import replace
from datetime import date
from decimal import Decimal as D
from types import SimpleNamespace

import pytest
from test_http import Server, connect

from data.budget import from_json, to_json
from data.demo import demo_repository
from data.repository import ConflictError, RepositoryError
from logic import budget as b
from logic import wealth as w
from screens import budget as budget_screen
from screens import home
from screens.budget import SECTIONS, budget_view

HOUSING = b.Housing(loan=D("500"), condominium=D("40"))
BASE = b.Budget(salary=D("1500"), meal_day=D("10"), meal_days=20, flex=D("100"),
                food=D("250"), flex_spending=D("60"), other=D("100"),
                holiday=D("1200"), christmas=D("1200"))


def test_card_pays_only_food_and_flex_only_its_things():
    plan = b.month_plan(BASE, HOUSING, 1)
    assert (plan.money_in, plan.money_out, plan.left) == (D("1500"), D("690"), D("810"))
    assert (plan.card_left, plan.flex_left) == (D("0.00"), D("40"))
    cash = b.month_plan(replace(BASE, meal_mode="cash"), HOUSING, 6)
    assert (cash.money_in, cash.food_from_money) == (D("2900.00"), D("250"))
    assert b.average_left(BASE, HOUSING) == D("1010.00")


def test_a_salary_is_confirmed_once():
    plan = b.month_plan(BASE, HOUSING, 1)
    split = b.propose_split(plan, 25)
    assert (split.savings, split.free) == (D("202.50"), D("607.50"))
    done = b.confirm(BASE, plan, split, date(2027, 1, 25))
    assert b.balance_of(done, "main") == D("1297.50")
    assert b.balance_of(done, "meal") == D("200.00")
    assert b.confirm(done, plan, split, date(2027, 1, 31)) == done


def test_certificates_emergency_and_simulations():
    new = b.Certificate("aforro", "F", D("1000"), date(2027, 1, 1), D("2.5"))
    assert b.net_interest(new) == D("18.00")
    money = replace(BASE, certificates=(new,),
                    accounts=(b.Account("savings", D("500")), b.Account("meal", D("90"))))
    assert b.emergency_money(money, date(2027, 1, 2)) == D("500")
    assert b.emergency_money(money, date(2027, 6, 1)) == D("1500")
    assert b.months_covered(D("1780"), b.monthly_needs(BASE, HOUSING)) == D("2.0")
    assert b.months_to_goal(D("1000"), D("100"), D("400")) == 3
    assert b.months_to_goal(D("1000"), D("100"), D("0")) is None
    assert b.euribor_up(D("100000"), D("3"), 360, D("1")) > 0
    assert b.room_rent(D("400"), D("25"), D("20")) == D("280.00")
    found = b.amortise_or_save(D("100000"), D("4"), 240, "fixed", D("5000"), D("2"),
                               date(2027, 1, 1))
    assert found.amortise > found.save > 0


def test_payments_follow_the_months():
    due = (b.Due("Rent", D("1"), 31), b.Due("Insurance", D("2"), 5, 2))
    found = b.upcoming(due, date(2027, 1, 30), 40)
    assert [(u.on, u.name, u.soon) for u in found] == [
        (date(2027, 1, 31), "Rent", True), (date(2027, 2, 5), "Insurance", True),
        (date(2027, 2, 28), "Rent", False)]


def test_saved_form_and_no_account_numbers():
    repo = demo_repository()
    stored = repo.budget()
    assert from_json(to_json(stored)) == stored
    assert b.check(stored)
    assert not b.check(replace(stored, payments=(b.Due("1234 5678 9012", D("1"), 1),)))


def test_every_section_draws():
    repo = demo_repository()
    app = SimpleNamespace(repo=repo, house=repo.list_houses()[0], wide=True,
                          page=SimpleNamespace(width=360))
    for section in SECTIONS:
        app.budget_section = section
        assert len(budget_view(app)) >= 3
    empty = demo_repository()
    empty.save_budget(b.Budget(version=empty.budget().version))
    app.repo, app.house = empty, empty.list_houses()[0]
    for section in SECTIONS:
        app.budget_section = section
        assert budget_view(app)


def test_a_save_from_old_data_is_refused():
    repo = demo_repository()
    seen = repo.budget()
    repo.save_budget(replace(seen, save_rate=30))
    with pytest.raises(ConflictError, match="another device"):
        repo.save_budget(replace(seen, save_rate=40))
    assert repo.budget().save_rate == 30 and repo.budget().version == seen.version + 1


def test_two_devices_never_erase_each_other():
    server = Server()
    pc, phone = connect(server), connect(server)
    pc.save_budget(b.Budget(salary=D("1000")))
    old = pc.budget()
    phone.save_budget(w.add_expense(phone.budget(), date(2027, 1, 2), D("5"), "Bread"))
    with pytest.raises(ConflictError, match="another device"):
        pc.save_budget(replace(old, salary=D("1200")))
    newest = pc.budget()  # the refusal dropped the old copy
    assert (newest.salary, [m.description for m in newest.movements]) == (D("1000"), ["Bread"])
    pc.save_budget(replace(newest, salary=D("1200")))
    assert len(phone_sees(phone).movements) == 1 and phone_sees(phone).salary == D("1200")


def phone_sees(repo):
    repo.refresh()
    return repo.budget()


def test_one_expense_is_added_again_over_the_newer_budget(monkeypatch):
    server = Server()
    pc, phone = connect(server), connect(server)
    pc.save_budget(b.Budget(salary=D("1000")))
    pc.budget()  # loaded, then the phone writes
    phone.save_budget(w.add_expense(phone.budget(), date.today(), D("5"), "Bread"))
    submit = _opened(monkeypatch, pc, home.quick_expense, home, {0: "7", 1: "Milk"})
    assert submit() is True
    assert sorted(m.description for m in pc.budget().movements) == ["Bread", "Milk"]


def _opened(monkeypatch, repo, dialog, module, typed):
    """Opens a dialog, fills in its fields and returns what Save would run."""
    seen = {}

    def keep(app, title, fields, submit):
        for at, value in typed.items():
            fields[at].value = value
        seen["submit"] = submit

    monkeypatch.setattr(module, "_dialog", keep)
    dialog(SimpleNamespace(repo=repo))
    return seen["submit"]


def test_a_refused_save_shows_the_newer_budget():
    repo, shown, said = demo_repository(), [], []

    def attempt(action):
        try:
            action()
        except RepositoryError as error:
            said.append(str(error))

    app = SimpleNamespace(repo=repo, attempt=attempt, render=lambda: shown.append(repo.budget()))
    old = repo.budget()
    repo.save_budget(replace(old, save_rate=55))
    budget_screen._attempt(app, lambda: repo.save_budget(replace(old, save_rate=5)))
    assert shown[-1].save_rate == 55 and "another device" in said[0]
