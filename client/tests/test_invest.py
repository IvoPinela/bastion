"""Value, renting and selling against hand-checked values, the records and the screen."""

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
from data.invest import InvestHttp, InvestMemory
from data.loan import Loan
from data.memory import InMemoryRepository
from data.repository import RepositoryError
from logic.invest import (
    INE_AVERAGE, Rental, choose, flows, history, index_factor, loan_years, payback, projection,
    rental_years, sale_costs, yields,
)
from screens.invest import (
    bar_shapes, donut_shapes, invest_view, line_chart_shapes, seed_invest,
)
from ui import BastionApp

CLIENT = Path(__file__).resolve().parents[1]

# 600 x 11 months = 6600; costs 480 + 200 + 120 + 300 + 660 = 1760; tax 25% of 4840 = 1210.
RENTAL = Rental(
    purchase_date=date(2020, 1, 1), rent=D("600"), empty_months=D("1"), condominium=D("40"),
    imi=D("200"), insurance=D("120"), maintenance=D("300"), management_rate=D("10"),
)


def with_mixin(mixin, cls):
    """``cls`` with the renting methods, before and after it inherits them itself."""
    return cls if issubclass(cls, mixin) else type(cls.__name__, (mixin, cls), {})


def test_one_year_of_renting_by_hand():
    found = flows(RENTAL, loan=D("3000"))
    assert (found.rent, found.condominium, found.management) == (D("6600"), D("480"), D("660"))
    assert (found.costs, found.tax) == (D("1760"), D("1210"))
    assert (found.operating, found.cash) == (D("3630"), D("630"))


def test_loss_pays_no_tax_and_rent_grows():
    assert flows(Rental(rent=D("10"), maintenance=D("500"))).tax == 0
    assert flows(Rental(rent=D("100"), rent_growth=D("10")), year=3).rent == D("1452.00")


def test_yields_and_payback_by_hand():
    # 7200 / 120000 = 6%; 3630 / 120000 = 3.025%; 120000 / 3630 = 33.06 years.
    assert yields(RENTAL, D("120000")) == (D("6.00"), D("3.03"))
    assert yields(RENTAL, D("0")) is None
    assert payback(D("120000"), D("3630")) == D("33.1")
    assert payback(D("120000"), D("-1")) is None


def test_ine_average_and_index():
    # (7.1+9.2+10.3+9.6+8.8+9.4+12.6+8.2+9.1+17.6) / 10 = 10.19
    assert INE_AVERAGE == D("10.2")
    assert index_factor(date(2024, 1, 1), date(2026, 1, 1)) == D("1.091") * D("1.176")


def test_history_and_projection():
    past = history(D("100000"), date(2024, 1, 1), date(2026, 1, 1))
    assert (past[0][1], past[-1][1], past[-1][0]) == (D("100000.00"), D("128301.60"), 0)
    typed = history(D("100000"), date(2024, 1, 1), date(2026, 1, 1), D("150000"))
    assert typed[-1][1] == D("150000.00") and 100000 < typed[1][1] < 150000
    assert projection(D("100000"), D("10"), 2) == [D("100000"), D("110000"), D("121000")]
    assert projection(D("100"), D("-10"), 1)[1] == D("90")


def test_gain_tax_by_hand():
    # 200000 - 10000 fee - 150000 - 5000 - 15000 = 20000; half at 35% = 3500.
    assert sale_costs(D("200000"), D("5"), D("150000"), D("5000"), D("15000"), D("35")) == (
        D("10000"), D("3500"))
    assert sale_costs(D("100"), D("0"), D("150"), D("0"), D("0"), D("35"))[1] == 0


def test_loan_payments_follow_the_schedule():
    # Two months at 1% a month: 609.01 + 609.02, plus 10 of insurance each.
    loan = SimpleNamespace(capital=D("1200"), annual_rate=D("12"), months=2, insurance=D("10"))
    found = loan_years(loan, 2)
    assert found == [(D("1238.03"), D("0.00")), (D("0.00"), D("0.00"))]
    assert loan_years(None, 1) == [(0, 0)]


def test_rent_or_sell_by_hand():
    rental = Rental(rent=D("100"), tax_rate=D("0"), sale_tax_rate=D("0"), other_return=D("10"),
                    years=2)
    years = rental_years(rental)
    assert [y.cumulative for y in years] == [D("1200"), D("2400")]
    values = [D("1000"), D("1000"), D("1000")]
    found = choose(rental, years, values, D("400"), D("0"), D("1000"), D("0"), D("0"))
    # Sell now: 600 left, at 10%: 660 then 726. Renting: 1200 + 1000, then 2400 + 1000.
    assert [(c.sell_now, c.rent_then_sell) for c in found] == [
        (D("660"), D("2200")), (D("726"), D("3400"))]


def test_repository_checks_and_keeps_one_record():
    repo = with_mixin(InvestMemory, InMemoryRepository)()
    house = repo.add_house("Home", D("0"))
    assert repo.invest(house.id) is None
    repo.save_invest(house.id, RENTAL)
    assert repo.invest(house.id) == RENTAL
    with pytest.raises(RepositoryError):
        repo.save_invest(house.id, Rental(empty_months=D("13")))
    with pytest.raises(RepositoryError):
        repo.invest(uuid4())
    repo.delete_invest(house.id)
    assert repo.invest(house.id) is None


def test_http_repository_sends_text_and_reads_back():
    stored = {}

    def answer(request):
        if request.method == "PUT":
            stored.update(json.loads(request.content))
        return httpx.Response(200, content=json.dumps(stored or None))

    Http = with_mixin(InvestHttp, HttpRepository)
    session = SimpleNamespace(expiring=False, access_token="t")
    repo = Http("http://api.test", None, session, httpx.MockTransport(answer))
    house_id = uuid4()
    assert repo.invest(house_id) is None
    repo.save_invest(house_id, RENTAL)
    assert (stored["rent"], stored["purchase_date"], stored["years"]) == ("600", "2020-01-01", 10)
    assert repo.invest(house_id) == RENTAL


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
    repo.__class__ = with_mixin(InvestMemory, type(repo))
    found = BastionApp(Page(), repo)
    found.house = repo.list_houses()[0]
    found.render = lambda: None
    return found


def test_screen_shows_every_part_with_a_loan(app):
    seed_invest(app.repo, app.house.id)
    app.repo.save_loan(app.house.id, Loan(D("98500"), "variable", D("2.15"), D("0.9"), 336))
    view = invest_view(app)
    shown = texts(view)
    for text in ("For homes in Portugal only", "Estimated value over time", "If you rent it out",
                 "Where the money goes", "Cash flow each year", "Profit added up",
                 "Rent or sell", "Tax rules used"):
        assert text in shown
    canvases = [c for c in walk(view) if isinstance(c, cv.Canvas)]
    assert len(canvases) == 5 and all(c.shapes for c in canvases)


def test_screen_without_figures_asks_for_them(app):
    cottage = app.repo.list_houses()[1]
    app.house = cottage
    assert "Start here" in texts(invest_view(app))


def test_typing_the_figures_saves_them(app):
    app.house = app.repo.list_houses()[1]
    named(invest_view(app), ft.OutlinedButton, "Add the figures").on_click(None)
    dialog = [app.page.dialogs[0]]
    named(dialog, ft.TextField, "Price paid for the house").value = "90.000,00"
    named(dialog, ft.TextField, "Bought on (year-month-day)").value = "2022-03-01"
    named(dialog, ft.TextField, "Monthly rent").value = "500"
    contract = named(dialog, ft.Dropdown, "Type of lease")
    contract.value = "years5"
    contract.on_select(None)
    named(dialog, ft.FilledButton, "Save").on_click(None)
    saved = app.repo.invest(app.house.id)
    assert (saved.rent, saved.tax_rate, saved.purchase_date) == (
        D("500"), D("15"), date(2022, 3, 1))
    assert app.repo.property(app.house.id).finance.purchase_price == D("90000")
    assert "Rent or sell" in texts(invest_view(app))


def test_bad_figures_stay_in_the_dialog(app):
    app.house = app.repo.list_houses()[1]
    named(invest_view(app), ft.OutlinedButton, "Add the figures").on_click(None)
    dialog = [app.page.dialogs[0]]
    named(dialog, ft.TextField, "Months empty a year").value = "20"
    named(dialog, ft.TextField, "Bought on (year-month-day)").value = "2999-01-01"
    named(dialog, ft.FilledButton, "Save").on_click(None)
    assert app.repo.invest(app.house.id) is None and len(app.page.dialogs) == 1


def test_chart_shapes_stay_inside_the_canvas():
    low = [(D(0), D("-50")), (D(1), D("0"))]
    high = [(D(0), D("100")), (D(1), D("200"))]
    shapes = line_chart_shapes([(low, "red", [2, 4]), (high, "blue", None)], 300, 180,
                               (low, high))
    paths = [s for s in shapes if isinstance(s, cv.Path)]
    points = [p for s in paths for p in s.elements if not isinstance(p, cv.Path.Close)]
    assert len(paths) == 3 and all(0 <= p.x <= 300 and 0 <= p.y <= 180 for p in points)
    bars = bar_shapes([D("10"), D("-10")], 300, 180)
    assert all(0 <= s.y and s.y + s.height <= 180 for s in bars if isinstance(s, cv.Rect))
    arcs = [s for s in donut_shapes([D("3"), D("1")], 300, 180) if isinstance(s, cv.Arc)]
    assert len(arcs) == 2 and arcs[0].sweep_angle > arcs[1].sweep_angle
    assert donut_shapes([], 300, 180) == [] == bar_shapes([], 300, 180)
    assert line_chart_shapes([], 300, 180) == []


def test_every_new_text_is_translated():
    shared = {
        line.split("|")[0]
        for path in (CLIENT / "i18n").glob("*.txt") if path.name != "invest.txt"
        for line in path.read_text(encoding="utf-8").splitlines()
    }
    own = set()
    for line in (CLIENT / "i18n" / "invest.txt").read_text(encoding="utf-8").splitlines():
        english, *others = line.split("|")
        assert len(others) == 4 and all(others), english
        for other in others:
            assert sorted(re.findall(r"\{\d\}", other)) == sorted(
                re.findall(r"\{\d\}", english)), line
        assert english not in own and english not in shared, english
        own.add(english)
    used = set()
    for path in (CLIENT / "data" / "invest.py", *(CLIENT / "screens").glob("invest*.py")):
        source = path.read_text(encoding="utf-8")
        for call in re.findall(r"""\btr\(\s*((?:(?:"[^"]*"|'[^']*')\s*)+)""", source):
            used.add("".join(a or b for a, b in re.findall(r""""([^"]*)"|'([^']*)'""", call)))
    assert not used - own - shared
    assert not own - used
