"""Investments, spending read from a pasted statement, and compound growth."""

from dataclasses import replace
from datetime import date
from decimal import Decimal as D

from data.budget import from_json, to_json
from logic import budget as b
from logic import wealth as w

CGD = """Data mov.;Data valor;Descrição;Débito;Crédito;Saldo
02-01-2027;02-01-2027;COMPRA CONTINENTE 123456789012;84,30;;1.200,00
03-01-2027;03-01-2027;ORDENADO;;1.450,00;2.650,00
"""


def test_statement_with_a_debit_column():
    found = w.read_statement(CGD)
    assert [(m.on, m.amount, m.category) for m in found] == [
        (date(2027, 1, 2), D("84.30"), "food")]
    assert "123456789012" not in found[0].description


def test_statement_with_signs_and_copied_text():
    found = w.read_statement("01/01/2027  Uber Eats  -12,50 €\n02/01/2027  Salario  900,00 €")
    assert [(m.amount, m.category) for m in found] == [(D("12.50"), "leisure")]
    assert w.read_statement("2027-01-01;GALP;40,00")[0].category == "transport"


def test_pasting_twice_adds_nothing():
    rows = w.read_statement("2027-01-01;Cafe;1,00\n2027-01-01;Cafe;1,00")
    first, count = w.add_movements(b.Budget(), rows)
    assert count == 2 and w.add_movements(first, rows)[1] == 0
    assert w.spending(first, "2027-01") == [("leisure", D("2.00"))]


def test_worth_history_and_round_trip():
    budget = b.Budget(
        accounts=(b.Account("main", D("100")),),
        investments=(b.Investment("ppr", "PPR", D("200"), D("220"), date(2027, 1, 1)),))
    assert w.worth(budget) == D("320") and w.gain(budget)[2] == D("10.0")
    kept = w.snapshot(w.snapshot(budget, date(2027, 1, 1)), date(2027, 1, 20))
    assert kept.history == (b.Snapshot("2027-01", D("320")),)
    assert from_json(to_json(kept)) == kept and b.check(kept)
    assert not b.check(replace(kept, movements=(
        b.Movement(date(2027, 1, 1), D("1"), "other", "1234 5678 9012"),)))


def test_growth():
    found = w.grow(D("1000"), D("0"), D("12"), 1)
    assert found.final == D("1126.83") and found.net == D("1091.32")
    assert w.grow(D("0"), D("100"), D("0"), 2).final == D("2400.00")


def test_subdivisions_limits_and_repeats():
    rows = w.read_statement("2027-01-02;Lidl;20,00\n2027-01-03;Talho do Ze;10,00\n"
                            "2027-01-04;Netflix;11,99\n2026-12-04;Netflix;11,99")
    budget = replace(w.add_movements(b.Budget(), rows)[0],
                     limits=(b.Limit("food", D("25")),))
    assert w.subdivisions(budget, "2027-01", "food") == [
        ("supermarket", D("20.00")), ("butcher_bakery", D("10.00"))]
    assert w.recurring(budget) == [("Netflix", D("11.99"))]
    assert w.limit_of(budget, "food") == D("25") and w.limit_of(budget, "house") is None
    assert from_json(to_json(budget)) == budget and b.check(budget)


def test_a_payment_typed_by_hand():
    from datetime import date

    budget = w.add_expense(b.Budget(), date(2027, 1, 2), D("12.50"), "Lidl")
    budget = w.add_expense(budget, date(2027, 1, 3), D("5"), "", "leisure")
    assert [(m.category, m.amount) for m in budget.movements] == [
        ("leisure", D("5")), ("food", D("12.50"))]
    assert b.check(budget)


def test_bills_are_found_by_name_and_counted():
    rows = w.read_statement("2027-01-02;Ginasio Solinca;34,90\n2027-01-03;EDP Comercial;47,15\n"
                            "2027-01-04;ChatGPT;20,00")
    budget = w.add_movements(b.Budget(), rows)[0]
    assert w.bill_spent(budget, "2027-01", "gym") == D("34.90")
    assert w.bill_spent(budget, "2027-01", "electricity") == D("47.15")
    assert w.bill_spent(budget, "2027-01", "ai") == D("20.00")
    assert w.category_of("Ginasio Solinca") == "health"
