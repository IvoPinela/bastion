"""The shared chart: the answer in words follows the year picked."""

from datetime import date
from decimal import Decimal as D
from types import SimpleNamespace

import flet as ft
import flet.canvas as cv

from screens import chart_kit as kit


def _find(controls, kind):
    for control in controls:
        if isinstance(control, kind):
            yield control
        for name in ("content", "controls"):
            child = getattr(control, name, None)
            yield from _find(child if isinstance(child, list) else [child] if child else [], kind)


def test_money_and_values_between_points():
    assert [kit.short(v) for v in (0, 950, 12000, -1500, 2_000_000)] == [
        "€0", "€950", "€12k", "-€1.5k", "€2M"]
    points = [(D(0), D(100)), (D(2), D(300))]
    assert kit.value_at(points, 1) == D("200.00")
    assert kit.value_at(points, 5) is None


def test_picking_a_year_changes_the_sentence():
    picked = []
    found = kit.line_chart(
        [("A", [(D(0), D(10)), (D(10), D(20))], "red", None, "━")], "label",
        selected=2, on_pick=picked.append, sentence=lambda year, values: f"{year}:{values[0]}",
    )
    assert found[0].value == "2:12.00"
    next(_find(found, ft.Slider)).on_change(SimpleNamespace(control=SimpleNamespace(value=10.0)))
    assert found[0].value == "10:20.00" and picked == [10]
    texts = [s.value for c in _find(found, cv.Canvas) for s in c.shapes if isinstance(s, cv.Text)]
    assert "€20" in texts and str(date.today().year + 10) in texts


def test_year_bars_show_figures_and_years():
    shapes = kit.year_bar_shapes([D(100), D(-50)], 300, 200)
    texts = [s.value for s in shapes if isinstance(s, cv.Text)]
    assert "€100" in texts and "-€50" in texts and str(date.today().year + 1) in texts
    assert all(0 <= s.y and s.y + s.height <= 200 for s in shapes if isinstance(s, cv.Rect))
