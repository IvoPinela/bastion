"""What makes a chart readable: a question as its title, the answer in a sentence,
figures on the axes and a year that can be picked to read every value."""

import math
from collections.abc import Callable
from datetime import date
from decimal import Decimal

import flet as ft
import flet.canvas as cv

from i18n import tr
from logic.formatting import euros, money, number
from screens.common import M, S, TOUCH, XS, card, heading, muted, swatch

WIDTH = 300
"""Used until the client reports the real width."""
GUTTER = 52
"""Room left of the plot for the money written on the axis."""
_FOOT = 20


def question(asks: str, name: str) -> list[ft.Control]:
    """The question the card answers, with the usual name of the figures under it."""
    return [heading(asks), muted(name)]


def answer(text: str) -> ft.Text:
    return ft.Text(text, size=16, weight=ft.FontWeight.W_600)


def short(value) -> str:
    """Money in a few characters, for axes and bars."""
    value = float(value)
    sign, value = ("-" if value < 0 else ""), abs(value)
    for limit, letter in ((1_000_000, "M"), (1_000, "k")):
        if value >= limit:
            found = number(value / limit, 1).removesuffix(".0").removesuffix(",0")
            return sign + euros(f"{found}{letter}")
    return sign + euros(number(value, 0))


def years_from_now(number: int) -> str:
    year = date.today().year + number
    if not number:
        return f"{tr('Today')} · {year}"
    words = (tr("In 1 year") if number == 1 else tr("In {0} years", number)) if number > 0 else (
        tr("1 year ago") if number == -1 else tr("{0} years ago", -number))
    return f"{words} · {year}"


def value_at(points, x) -> Decimal | None:
    """The line's value at ``x``, between its points; ``None`` outside it."""
    x = Decimal(x)
    if not points or x < points[0][0] - Decimal("0.5") or x > points[-1][0] + Decimal("0.5"):
        return None
    for (left, low), (right, high) in zip(points, points[1:]):
        if left <= x <= right and right != left:
            return (low + (high - low) * (x - left) / (right - left)).quantize(Decimal("0.01"))
    return min(points, key=lambda p: abs(p[0] - x))[1]


def _update(control: ft.Control) -> None:
    try:
        control.update()
    except RuntimeError:  # not on a page
        pass


def _text(x: float, y: float, words: str, align=ft.Alignment.CENTER_LEFT) -> cv.Text:
    return cv.Text(x, y, words, alignment=align,
                   style=ft.TextStyle(size=11, color=ft.Colors.ON_SURFACE_VARIANT))


def _shapes(series, band, width, height, first, last, chosen) -> list:
    every = [float(v) for _, points, *_ in series for _, v in points]
    if width <= GUTTER or not every:
        return []
    top, bottom = max(*every, 0.0), min(*every, 0.0)
    span = (top - bottom) or 1.0
    plot = height - _FOOT
    wide = float(last - first) or 1.0

    def y(value):
        return 8 + (plot - 10) * (top - float(value)) / span

    def x(position):
        return GUTTER + (width - GUTTER - 6) * (float(position) - first) / wide

    grid = ft.Paint(color=ft.Colors.OUTLINE_VARIANT, stroke_width=1)
    shapes: list = []
    levels = [top, (top + bottom) / 2, bottom]
    if bottom < 0 < top:
        levels = [top, 0.0, bottom]
    for level in levels:
        shapes += [cv.Line(GUTTER, y(level), width, y(level), paint=grid),
                   _text(0, y(level), short(level))]

    def path(points, paint, closed=False):
        found = [cv.Path.MoveTo(x(points[0][0]), y(points[0][1])),
                 *(cv.Path.LineTo(x(a), y(v)) for a, v in points[1:])]
        if closed:
            found.append(cv.Path.Close())
        return cv.Path(found, paint=paint)

    def fill(colour):
        return ft.Paint(color=ft.Colors.with_opacity(0.14, colour),
                        style=ft.PaintingStyle.FILL)

    if band:
        low, high = band
        shapes.append(path(list(low) + list(high)[::-1], fill(ft.Colors.PRIMARY), True))
    for _, points, colour, dash, _mark in series:
        if len(points) > 1:
            shapes.append(path(points, ft.Paint(
                color=colour, stroke_width=3, stroke_dash_pattern=dash,
                style=ft.PaintingStyle.STROKE)))
    # The years, at both ends and in between.
    ticks = sorted({round(first + wide * i / 4) for i in range(5)})
    for tick in ticks:
        align = (ft.Alignment.CENTER_LEFT if tick == ticks[0]
                 else ft.Alignment.CENTER_RIGHT if tick == ticks[-1] else ft.Alignment.CENTER)
        shapes.append(_text(x(tick), height - 7, str(date.today().year + tick), align))
    if chosen is not None:
        shapes.append(cv.Line(x(chosen), 4, x(chosen), plot,
                              paint=ft.Paint(color=ft.Colors.OUTLINE, stroke_width=1)))
        for _, points, colour, *_ in series:
            found = value_at(points, chosen)
            if found is not None:
                shapes.append(cv.Circle(x(chosen), y(found), 4,
                                        paint=ft.Paint(color=colour)))
    return shapes


def line_chart(
    series: list, label: str, *, band=None, height: int = 220, selected: int | None = None,
    on_pick: Callable[[int], None] | None = None,
    sentence: Callable[[int, list], str] | None = None,
) -> list[ft.Control]:
    """``series`` holds (name, (years from today, value) points, colour, dash, mark).

    Tap, hover, drag or the slider picks a year; ``sentence(year, values)`` then
    says what it means, in the order of the series.
    """
    every = [float(x) for _, points, *_ in series for x, _ in points]
    first, last = math.floor(min(every) + 0.5), math.floor(max(every) + 0.5)
    last = max(last, first + 1)
    start = last if selected is None else min(max(selected, first), last)
    chosen = [start]
    width = [WIDTH]
    # Pinned to the sides of the stack: a canvas on its own there has no width.
    canvas = cv.Canvas(height=height, left=0, right=0, top=0, bottom=0)
    slider = ft.Slider(min=first, max=last, divisions=last - first, value=start)
    said = answer("")
    figures = ft.Column(tight=True, spacing=XS,
                        horizontal_alignment=ft.CrossAxisAlignment.STRETCH)

    def draw() -> None:
        year = chosen[0]
        canvas.shapes = _shapes(series, band, width[0], height, first, last, year)
        values = [value_at(points, year) for _, points, *_ in series]
        said.value = sentence(year, values) if sentence else years_from_now(year)
        figures.controls = [muted(years_from_now(year)), *[
            ft.Row(spacing=S, controls=[
                swatch(colour, mark), ft.Text(name, size=13, expand=True),
                ft.Text(money(value), size=13, weight=ft.FontWeight.W_600),
            ])
            for (name, _, colour, _, mark), value in zip(series, values) if value is not None
        ]]

    def choose(year: int) -> None:
        year = min(max(year, first), last)
        if year == chosen[0]:
            return
        chosen[0] = slider.value = year
        draw()
        if on_pick:
            on_pick(year)
        for control in (canvas, said, figures, slider):
            _update(control)

    def pointed(e):
        if e.local_position is not None and width[0] > GUTTER:
            share = (e.local_position.x - GUTTER) / (width[0] - GUTTER - 6)
            choose(round(first + share * (last - first)))

    def resized(e):
        width[0] = e.width
        draw()
        _update(canvas)

    slider.on_change = lambda e: choose(round(e.control.value))
    canvas.on_resize = resized
    draw()
    return [
        said,
        ft.Semantics(label=label, content=ft.Stack(height=height, controls=[
            canvas,
            ft.GestureDetector(
                left=0, right=0, top=0, bottom=0,
                on_tap_down=pointed, on_hover=pointed, on_horizontal_drag_update=pointed,
                content=ft.Container(bgcolor=ft.Colors.TRANSPARENT),
            ),
        ])),
        muted(tr("Touch the chart or move the slider to see a year.")),
        slider,
        figures,
    ]


def year_bar_shapes(values: list[Decimal], width: float, height: float) -> list:
    """One bar a year ahead, its figure written at the end and its year underneath."""
    if width <= 0 or not values:
        return []
    top, bottom = float(max(*values, 0)), float(min(*values, 0))
    span = (top - bottom) or 1.0
    head, plot = 16, height - _FOOT - 16

    def y(value):
        return head + (plot - head) * (top - float(value)) / span

    step = width / len(values)
    every = max(1, math.ceil(42 / step))  # figures and years must not overlap
    shapes: list = []
    for i, value in enumerate(values):
        middle = i * step + step / 2
        shapes.append(cv.Rect(
            i * step + step * 0.15, min(y(value), y(0)), step * 0.7, abs(y(value) - y(0)),
            border_radius=3,
            paint=ft.Paint(color=ft.Colors.PRIMARY if value >= 0 else ft.Colors.ERROR),
        ))
        if i % every == 0:
            shapes.append(_text(middle, y(value) - 8 if value >= 0 else y(value) + 8,
                                short(value), ft.Alignment.CENTER))
            shapes.append(_text(middle, height - 7, str(date.today().year + i + 1),
                                ft.Alignment.CENTER))
    shapes.append(cv.Line(0, y(0), width, y(0),
                          paint=ft.Paint(color=ft.Colors.OUTLINE, stroke_width=1)))
    return shapes


# The answers of the charts on the Loan screen.


def capital_parts(series: list[tuple[str, list[Decimal]]], styles) -> list:
    """Monthly balances as lines in years, for ``line_chart``."""
    return [
        (name, [(Decimal(m) / 12, v) for m, v in enumerate(values)], colour, dash, mark)
        for (name, values), (colour, dash, _, mark) in zip(series, styles)
    ]


def capital_answer(series: list) -> Callable[[int, list], str]:
    names = [name for name, *_ in series]

    def say(year: int, values: list) -> str:
        left = next((v for v in values if v is not None), Decimal("0.00"))
        when = date.today().year + year
        if len(names) == 1:
            return tr("In {0} you will still owe the bank {1}.", when, money(left))
        owed = "; ".join(f"{n}: {money(v if v is not None else Decimal('0.00'))}"
                         for n, v in zip(names, values))
        return tr("Still owed in {0} — {1}.", when, owed)

    return say


def kind_answer(name: str, amount: Decimal, total: Decimal) -> ft.Text:
    return answer(tr("Most of your money went on {0}: {1} of {2}.",
                     name.lower(), money(amount), money(total)))


def room_answer(rooms: list) -> ft.Text:
    spent = sum((r.spent.total for r in rooms), Decimal("0.00"))
    over = [r for r in rooms if r.budget and r.spent.total > r.budget]
    if not over:
        return answer(tr("No room is over budget. Spent in rooms: {0}.", money(spent)))
    extra = sum((r.spent.total - r.budget for r in over), Decimal("0.00"))
    return answer(tr("Rooms over budget: {0}, by {1} in total.", len(over), money(extra)))


def fold(app, key: str, title: str, controls: list, about: str = "",
         opened: bool = False) -> ft.Control:
    """A group that shows its details only when asked. It stays as the owner left it."""
    state = app.__dict__.setdefault("folds", {})

    def toggled(e):
        state[key] = str(e.data).lower() == "true"

    return ft.Card(variant=ft.CardVariant.OUTLINED, margin=0, content=ft.ExpansionTile(
        title=heading(title), subtitle=muted(about) if about else None,
        expanded=state.get(key, opened), maintain_state=True, on_change=toggled,
        controls=[ft.Container(padding=S, content=ft.Column(
            tight=True, spacing=M, controls=controls,
            horizontal_alignment=ft.CrossAxisAlignment.STRETCH))],
    ))


def summary(asks: str, figure: str, says: str, facts: list = (),
            action: tuple | None = None) -> ft.Control:
    """The key answer of a section, with the one thing to do next.
    ``action`` is (label, on_click)."""
    rows = [muted(asks), ft.Text(figure, size=30, weight=ft.FontWeight.W_700), answer(says),
            *facts]
    if action:
        rows.append(ft.FilledButton(action[0], height=TOUCH, on_click=action[1]))
    return card(*rows)


def words(app, key: str, terms: list) -> ft.Control:
    """(term, meaning) pairs in plain language, folded."""
    return fold(app, key, tr("What the words mean"), [
        ft.Column(tight=True, spacing=0, controls=[
            ft.Text(term, weight=ft.FontWeight.W_600), muted(meaning)])
        for term, meaning in terms
    ])
