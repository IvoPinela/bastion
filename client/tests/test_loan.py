"""Loan arithmetic against hand-checked values, the records and the screen."""

import json
import re
from datetime import date
from decimal import Decimal as D
from pathlib import Path
from types import SimpleNamespace
from uuid import uuid4

import flet as ft
import flet.canvas as cv
import httpx
import pytest

from data.demo import demo_repository
from data.http import HttpRepository
from data.loan import Loan, LoanHttp, LoanMemory
from data.memory import InMemoryRepository
from data.repository import RepositoryError
from logic.loan import compare, default_fee_rate, instalment, parse_rate, plan
from screens.charts import line_shapes, sample_months
from screens.loan import loan_view, seed_loan
from ui import BastionApp

CLIENT = Path(__file__).resolve().parents[1]


def with_mixin(mixin, cls):
    """``cls`` with the loan methods, before and after it inherits them itself."""
    return cls if issubclass(cls, mixin) else type(cls.__name__, (mixin, cls), {})


Memory = with_mixin(LoanMemory, InMemoryRepository)


def test_published_instalments():
    assert instalment(D("100000"), D("3"), 360) == D("421.60")
    assert instalment(D("200000"), D("6"), 360) == D("1199.10")


def test_two_month_schedule_by_hand():
    # 1% a month: 12.00 then 6.03 of interest (602.99 x 1%).
    found = plan(D("1200"), D("12"), 2)
    assert found.instalment == D("609.01")
    assert [(m.interest, m.principal, m.balance) for m in found.schedule] == [
        (D("12.00"), D("597.01"), D("602.99")), (D("6.03"), D("602.99"), D("0.00"))]
    assert found.interest == D("18.03")


def test_zero_rate_and_last_month_absorbs_rounding():
    found = plan(D("1000"), D("0"), 3)
    assert [m.payment for m in found.schedule] == [D("333.33"), D("333.33"), D("333.34")]
    assert found.interest == 0


def test_early_repayment_by_hand():
    found = compare(D("1200"), D("12"), 2, D("600"), D("0.5"), D("10"))
    assert found.fee == D("3.12")  # 3.00 plus 4% stamp duty
    shorter, lower = found.shorter_term, found.lower_instalment
    assert (shorter.plan.months, shorter.plan.schedule[0].payment) == (1, D("606.00"))
    assert (shorter.interest_saved, shorter.net_saving, shorter.insurance_saved) == (
        D("12.03"), D("8.91"), D("10"))
    assert (lower.plan.months, lower.plan.instalment) == (2, D("304.51"))
    assert (lower.interest_saved, lower.net_saving, lower.insurance_saved) == (
        D("9.02"), D("5.90"), D("0"))


def test_shorter_term_saves_more_and_capital_is_repaid_exactly():
    found = compare(D("98500"), D("3.05"), 336, D("10000"), D("0.5"))
    assert found.shorter_term.interest_saved > found.lower_instalment.interest_saved > 0
    assert found.shorter_term.plan.months < 336 == found.lower_instalment.plan.months
    for option in (found.shorter_term, found.lower_instalment):
        assert sum(m.principal for m in option.plan.schedule) == D("88500")


def test_full_repayment_and_bad_amounts():
    found = compare(D("1000"), D("3"), 12, D("1000"), D("2"))
    assert (found.fee, found.shorter_term.plan.months, found.lower_instalment.plan.months) == (
        D("20.80"), 0, 0)
    for amount in (D("0"), D("1000.01")):
        with pytest.raises(ValueError):
            compare(D("1000"), D("3"), 12, amount, D("0"))


def test_default_fee_follows_type_and_date():
    assert default_fee_rate("variable", date(2026, 12, 31)) == D("0.5")
    assert default_fee_rate("variable", date(2027, 1, 1)) == 0
    assert default_fee_rate("fixed", date(2027, 1, 1)) == 2


def test_parse_rate():
    assert parse_rate("-0,488%") == D("-0.488")
    assert parse_rate("1.2345") is None and parse_rate("") is None


def test_repository_keeps_one_checked_loan_per_house():
    repo = Memory()
    house = repo.add_house("Home", D("0"))
    assert repo.loan(house.id) is None
    repo.save_loan(house.id, Loan(D("10"), "fixed", D("3"), D("1"), 12))
    assert repo.loan(house.id).annual_rate == 3  # a fixed rate has no spread
    with pytest.raises(RepositoryError):
        repo.save_loan(house.id, Loan(D("10"), "fixed", D("3"), D("0"), 0))
    with pytest.raises(RepositoryError):
        repo.loan(uuid4())
    repo.delete_loan(house.id)
    assert repo.loan(house.id) is None


def test_http_repository_sends_text_and_reads_back():
    stored = {}

    def answer(request):
        if request.method == "PUT":
            stored.update(json.loads(request.content))
        return httpx.Response(200, content=json.dumps(stored or None))

    Http = with_mixin(LoanHttp, HttpRepository)
    session = SimpleNamespace(expiring=False, access_token="t")
    repo = Http("http://api.test", None, session, httpx.MockTransport(answer))
    house_id = uuid4()
    assert repo.loan(house_id) is None
    loan = Loan(D("10.00"), "variable", D("2.150"), D("0.900"), 12, D("0.00"))
    repo.save_loan(house_id, loan)
    assert stored["capital"] == "10.00" and stored["months"] == 12
    assert repo.loan(house_id) == loan


class Page(SimpleNamespace):
    def __init__(self):
        super().__init__(width=375, web=True, controls=[], dialogs=[])

    def update(self):
        pass

    def show_dialog(self, dialog):
        self.dialogs.append(dialog)

    def pop_dialog(self):
        self.dialogs.pop()


def walk(control):
    if isinstance(control, list):
        for child in control:
            yield from walk(child)
    elif isinstance(control, ft.Control):
        yield control
        for name in ("content", "controls", "actions", "title"):
            child = getattr(control, name, None)
            if isinstance(child, (list, ft.Control)):
                yield from walk(child)


def texts(controls) -> str:
    found = []
    for control in walk(controls):
        for name in ("value", "content", "label", "title"):
            value = getattr(control, name, None)
            if isinstance(value, str):
                found.append(value)
    return " | ".join(found)


def named(controls, kind, text):
    return next(c for c in walk(controls) if isinstance(c, kind)
                and text in (getattr(c, "content", None), getattr(c, "label", None)))


@pytest.fixture
def app():
    repo = demo_repository()
    repo.__class__ = with_mixin(LoanMemory, type(repo))
    found = BastionApp(Page(), repo)
    found.house = repo.list_houses()[0]
    found.render = lambda: None
    return found


def test_screen_without_a_loan_offers_to_add_one(app):
    app.repo.delete_loan(app.house.id)  # the demo may be seeded
    view = loan_view(app)
    assert "Add loan" in texts(view) and "Spending by kind" in texts(view)


def test_typing_a_loan_saves_it(app):
    app.repo.delete_loan(app.house.id)
    named(loan_view(app), ft.OutlinedButton, "Add loan").on_click(None)
    dialog = app.page.dialogs[0]
    values = {"Capital still owed": "150.000,00", "Euribor, or the fixed rate, % a year": "2,150",
              "Spread, % (variable rate only)": "0,9", "Months left": "360"}
    for label, value in values.items():
        named([dialog], ft.TextField, label).value = value
    named([dialog], ft.FilledButton, "Save").on_click(None)
    loan = app.repo.loan(app.house.id)
    assert (loan.capital, loan.annual_rate, loan.months) == (D("150000.00"), D("3.050"), 360)


def test_simulate_then_apply(app):
    seed_loan(app.repo, app.house.id)
    view = loan_view(app)
    named(view, ft.TextField, "Amount to repay early").value = "10000"
    named(view, ft.OutlinedButton, "Compare").on_click(None)
    assert "Interest saved" in texts(view) and "Lower instalment" in texts(view)
    assert any(isinstance(c, ft.Semantics) for c in walk(view))
    named(view, ft.OutlinedButton, "Apply shorter term").on_click(None)
    named([app.page.dialogs[-1]], ft.FilledButton, "Apply shorter term").on_click(None)
    loan = app.repo.loan(app.house.id)
    assert loan.capital == D("88500.00") and loan.months < 336


def test_amount_above_the_capital_is_refused(app):
    seed_loan(app.repo, app.house.id)
    view = loan_view(app)
    field = named(view, ft.TextField, "Amount to repay early")
    field.value = "1000000"
    named(view, ft.OutlinedButton, "Compare").on_click(None)
    assert field.error and "Interest saved" not in texts(view)


def test_chart_shapes_stay_inside_the_canvas():
    shapes = line_shapes([[D("100"), D("50"), D("0")], [D("100"), D("0")]], 300, 180)
    paths = [s for s in shapes if isinstance(s, cv.Path)]
    assert len(paths) == 2 and paths[1].paint.stroke_dash_pattern
    assert all(0 <= p.x <= 300 and 0 <= p.y <= 180 for s in paths for p in s.elements)
    assert line_shapes([[D("0")]], 300, 180) == []
    assert sample_months(336)[-1] == 336 and len(sample_months(600)) <= 7


def test_every_new_text_is_translated():
    catalog = (CLIENT / "i18n" / "catalog.txt").read_text(encoding="utf-8")
    shared = {line.split("|")[0] for line in catalog.splitlines()}
    own = {}
    for line in (CLIENT / "i18n" / "loan.txt").read_text(encoding="utf-8").splitlines():
        english, *others = line.split("|")
        assert len(others) == 4 and all(others), english
        for other in others:
            assert sorted(re.findall(r"\{\d\}", other)) == sorted(
                re.findall(r"\{\d\}", english)), line
        assert english not in own and english not in shared, english
        own[english] = others
    used = set()
    for name in ("screens/loan.py", "screens/charts.py", "data/loan.py"):
        source = (CLIENT / name).read_text(encoding="utf-8")
        for call in re.findall(r"""\btr\(\s*((?:(?:"[^"]*"|'[^']*')\s*)+)""", source):
            used.add("".join(a or b for a, b in re.findall(r""""([^"]*)"|'([^']*)'""", call)))
    assert not used - set(own) - shared
    assert not set(own) - used


def test_progress_and_new_conditions_by_hand():
    from data.loan import apply_change
    from logic.loan import add_months, progress

    found = plan(D("1200"), D("12"), 2)
    assert progress(found, 1) == (D("597.01"), D("12.00"), D("602.99"))
    assert add_months(date(2026, 12, 30), 2) == (2, 2027)
    loan = Loan(D("1000"), "variable", D("2"), D("1"), 12)
    after, change = apply_change(loan, date(2026, 1, 1), "fixed", D("4"), D("1"))
    assert (after.spread, change.previous_rate, change.annual_rate) == (0, D("3"), D("4"))
