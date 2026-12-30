"""Euribor scenarios, the 30 year timeline and the interactive cards."""

from dataclasses import replace
from decimal import Decimal as D
from types import SimpleNamespace

import flet as ft

from data.demo import demo_repository
from logic.loan import FIXED, instalment
from logic.stress import stress, timeline
from screens.outlook_charts import bank_card, euribor_card, growth_card


def _app():
    repo = demo_repository()
    return SimpleNamespace(repo=repo, house=repo.list_houses()[0])


def _walk(control):
    yield control
    for name in ("content", "controls"):
        child = getattr(control, name, None)
        for item in child if isinstance(child, list) else [child]:
            if isinstance(item, ft.Control):
                yield from _walk(item)


def test_stress_by_hand():
    found = stress(D("120000"), D("2"), D("1"), 120, D("1"))
    assert found.annual_rate == D("4")
    assert found.month_difference == (
        instalment(D("120000"), D("4"), 120) - instalment(D("120000"), D("3"), 120))
    assert found.year_difference == found.month_difference * 12
    assert stress(D("1000"), D("0"), D("1"), 10, D("-2")).annual_rate == 0
    assert stress(D("1000"), D("2"), D("1"), 10, D("0")).month_difference == 0


def test_timeline_has_every_year():
    years = timeline(D("100000"), D("10"), [D("60000")] * 13)
    assert len(years) == 31 and years[1].yours == D("50000.00") and years[2].debt == 0


def test_cards_follow_the_slider_and_the_scenario():
    app = _app()
    card = growth_card(app, app.repo.property(app.house.id))
    slider = next(c for c in _walk(card) if isinstance(c, ft.Slider))
    slider.on_change(SimpleNamespace(control=SimpleNamespace(value=25.0)))
    assert app.outlook_year == 25
    switch = next(c for c in _walk(card) if isinstance(c, ft.SegmentedButton))
    switch.on_change(SimpleNamespace(control=SimpleNamespace(selected={"high"})))
    assert app.outlook_scenario == "high"
    move = next(c for c in _walk(euribor_card(app)) if isinstance(c, ft.Slider))
    move.on_change(SimpleNamespace(control=SimpleNamespace(value=-0.5)))
    assert app.outlook_delta == D("-0.5")
    assert bank_card(app)


def test_fixed_rate_and_no_loan():
    app = _app()
    loan = app.repo.loan(app.house.id)
    app.repo.loan = lambda house_id: replace(loan, rate_type=FIXED, spread=D("0"))
    assert not any(isinstance(c, ft.Slider) for c in _walk(euribor_card(app)))
    app.repo.loan = lambda house_id: None
    assert bank_card(app) and euribor_card(app)
