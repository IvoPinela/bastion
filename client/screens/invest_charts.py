"""Flet canvas shapes and the small table and legend rows of the renting screen.

Colour is never the only signal: lines differ in dash pattern, donut slices are
numbered and every chart has its figures in text.
"""

import asyncio
import math
from decimal import Decimal

import flet as ft
import flet.canvas as cv

from screens.common import S, XS, swatch


CHART_HEIGHT = 180
DONUT = 180
_FIRST_WIDTH = 300
"""Used until the client reports the real width."""

_DONUT_COLORS = (
    ft.Colors.PRIMARY, ft.Colors.TERTIARY, ft.Colors.ERROR, ft.Colors.SECONDARY,
    ft.Colors.OUTLINE, ft.Colors.PRIMARY_CONTAINER, ft.Colors.TERTIARY_CONTAINER,
)
# (colour, dash pattern, legend mark): low, base, high
_LINES = (
    (ft.Colors.ERROR, [2, 4], "┈┈┈"),
    (ft.Colors.PRIMARY, None, "━━━"),
    (ft.Colors.TERTIARY, [10, 5], "╍╍╍"),
)


class _FadeIn(ft.Container):
    """Appears gently once it is on screen."""

    def did_mount(self):
        super().did_mount()
        self.page.run_task(self._show)

    async def _show(self):
        await asyncio.sleep(0.05)
        self.opacity = 1
        try:
            self.update()
        except RuntimeError:  # the screen was replaced meanwhile
            pass


def _fade(content: ft.Control) -> ft.Control:
    return _FadeIn(content=content, opacity=0, animate_opacity=400)


def _canvas(draw, label: str, height: int = CHART_HEIGHT) -> ft.Control:
    """``draw(width, height)`` returns the shapes; they follow the real width."""

    def resized(e):
        e.control.shapes = draw(e.width, e.height)
        e.control.update()

    return _fade(ft.Semantics(label=label, content=cv.Canvas(
        shapes=draw(_FIRST_WIDTH, height), height=height, on_resize=resized,
    )))


def _stroke(color, width=3, dash=None) -> ft.Paint:
    return ft.Paint(color=color, stroke_width=width, stroke_dash_pattern=dash,
                    style=ft.PaintingStyle.STROKE)


def _scale(values, height: float):
    """Value to y, on a scale that always includes zero."""
    top = float(max(max(values), 0))
    bottom = float(min(min(values), 0))
    span = (top - bottom) or 1.0
    return lambda v: 2 + (height - 4) * (top - float(v)) / span


def _path(points, paint, closed=False):
    elements = [cv.Path.MoveTo(*points[0]), *(cv.Path.LineTo(*p) for p in points[1:])]
    if closed:
        elements.append(cv.Path.Close())
    return cv.Path(elements, paint=paint)


def line_chart_shapes(lines, width: float, height: float, band=None) -> list:
    """``lines`` are ((x, value) points, colour, dash). ``band`` is (low, high) points."""
    every = [p for points, _, _ in lines for p in points]
    if width <= 0 or not every:
        return []
    first = float(min(x for x, _ in every))
    span = float(max(x for x, _ in every)) - first or 1.0
    y = _scale([v for _, v in every], height)

    def place(points):
        return [(width * (float(x) - first) / span, y(v)) for x, v in points]

    shapes: list = [cv.Line(0, y(0), width, y(0),
                            paint=ft.Paint(color=ft.Colors.OUTLINE_VARIANT, stroke_width=1))]
    if band:
        low, high = band
        shapes.append(_path(
            place(low) + place(high)[::-1],
            ft.Paint(color=ft.Colors.with_opacity(0.18, ft.Colors.PRIMARY),
                     style=ft.PaintingStyle.FILL),
            closed=True,
        ))
    shapes += [_path(place(points), _stroke(color, dash=dash))
               for points, color, dash in lines if len(points) > 1]
    return shapes


def bar_shapes(values: list[Decimal], width: float, height: float) -> list:
    if width <= 0 or not values:
        return []
    y = _scale(values, height)
    step = width / len(values)
    shapes: list = [
        cv.Rect(
            i * step + step * 0.15, min(y(v), y(0)), step * 0.7, abs(y(v) - y(0)),
            border_radius=3,
            paint=ft.Paint(color=ft.Colors.PRIMARY if v >= 0 else ft.Colors.ERROR),
        )
        for i, v in enumerate(values)
    ]
    shapes.append(cv.Line(0, y(0), width, y(0),
                          paint=ft.Paint(color=ft.Colors.OUTLINE, stroke_width=1)))
    return shapes


def donut_shapes(parts: list[Decimal], width: float, height: float) -> list:
    """One ring slice per part, clockwise from the top, numbered from 1."""
    total = sum(parts)
    size = min(width, height) - 32
    if not total or size <= 0:
        return []
    left, top = (width - size) / 2, (height - size) / 2
    angle = -math.pi / 2
    shapes: list = []
    for i, value in enumerate(parts):
        sweep = 2 * math.pi * float(value / total)
        gap = 0.02 if sweep > 0.08 else 0
        shapes.append(cv.Arc(left, top, size, size, angle + gap / 2, sweep - gap,
                             paint=_stroke(_DONUT_COLORS[i % len(_DONUT_COLORS)], 24)))
        if sweep > 0.25:  # room for the number
            middle = angle + sweep / 2
            radius = size / 2 + 20
            shapes.append(cv.Text(
                width / 2 + radius * math.cos(middle), height / 2 + radius * math.sin(middle),
                str(i + 1), alignment=ft.Alignment.CENTER,
                style=ft.TextStyle(size=12, color=ft.Colors.ON_SURFACE),
            ))
        angle += sweep
    return shapes


def _cells(*values: str, header: bool = False) -> ft.Row:
    return ft.Row(spacing=XS, controls=[
        ft.Text(value, expand=True, size=12, weight=ft.FontWeight.W_600 if header else None,
                text_align=ft.TextAlign.START if i == 0 else ft.TextAlign.END)
        for i, value in enumerate(values)
    ])


def _legend(mark: str, color: str, text: str) -> ft.Row:
    return ft.Row(spacing=S, controls=[
        *([ft.Text(mark.split()[0])] if mark[:1].isdigit() else []),
        swatch(color, mark),
        ft.Text(text, expand=True, size=13),
    ])


def _sample(count: int) -> list[int]:
    """At most about six year numbers out of ``count``, ending with the last."""
    step = max(1, math.ceil(count / 6))
    return sorted(range(count, 0, -step))
