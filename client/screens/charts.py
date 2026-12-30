"""Charts made of Flet controls and a canvas.

Colour is never the only signal: lines differ in dash pattern, every bar has its
figures written beside it, and the line chart has a table of the same values.
Colours are theme roles, so they follow light and dark.
"""

from decimal import Decimal

import flet as ft
import flet.canvas as cv

from i18n import tr
from logic.formatting import money
from screens.common import S, XS, card, heading, muted, status_line

CHART_HEIGHT = 180
_FIRST_WIDTH = 300
"""Used until the client reports the real width."""

# (colour, dash pattern, width, key shown in the legend)
STYLES = (
    (ft.Colors.ON_SURFACE_VARIANT, None, 3, "━━━"),
    (ft.Colors.PRIMARY, [10, 5], 3, "╍╍╍"),
    (ft.Colors.ERROR, [2, 4], 3, "┈┈┈"),
)


def line_shapes(series: list[list[Decimal]], width: float, height: float) -> list:
    """Grid lines and one path per series, on a common scale that starts at zero."""
    top = max((max(values) for values in series), default=0)
    steps = max((len(values) - 1 for values in series), default=0)
    if not top or not steps or width <= 0:
        return []
    grid = ft.Paint(color=ft.Colors.OUTLINE_VARIANT, stroke_width=1)
    shapes: list = [
        cv.Line(0, y, width, y, paint=grid) for y in (1, height / 2, height - 1)
    ]
    for values, (color, dash, stroke, _) in zip(series, STYLES):
        points = [
            (width * i / steps, 1 + (height - 2) * (1 - float(value / top)))
            for i, value in enumerate(values)
        ]
        shapes.append(cv.Path(
            [cv.Path.MoveTo(*points[0]), *(cv.Path.LineTo(*p) for p in points[1:])],
            paint=ft.Paint(
                color=color, stroke_width=stroke, stroke_dash_pattern=dash,
                style=ft.PaintingStyle.STROKE,
            ),
        ))
    return shapes


def _cells(*values: str, header: bool = False) -> ft.Row:
    return ft.Row(
        spacing=XS,
        controls=[
            ft.Text(
                value, expand=True, size=12,
                weight=ft.FontWeight.W_600 if header else None,
                text_align=ft.TextAlign.START if i == 0 else ft.TextAlign.END,
            )
            for i, value in enumerate(values)
        ],
    )


def sample_months(last: int) -> list[int]:
    """Today, every few whole years, and the end: at most seven rows."""
    step = 12
    while last / step > 6:
        step += 12
    return [*range(0, last, step), last]


def _when(month: int) -> str:
    if not month:
        return tr("Now")
    if month % 12:
        return tr("Month {0}", month)
    return tr("Year {0}", month // 12)


def capital_chart(series: list[tuple[str, list[Decimal]]]) -> list[ft.Control]:
    """Capital owed over time. ``series`` holds up to three (name, monthly values)."""
    values = [v for _, v in series]
    last = max(len(v) for v in values) - 1
    if last <= 0:
        return [muted(tr("Nothing left to pay."))]

    def resized(e):
        e.control.shapes = line_shapes(values, e.width, e.height)
        e.control.update()

    canvas = cv.Canvas(
        shapes=line_shapes(values, _FIRST_WIDTH, CHART_HEIGHT),
        height=CHART_HEIGHT, on_resize=resized,
    )
    legend = [
        ft.Row(spacing=S, controls=[
            ft.Text(mark, color=color, weight=ft.FontWeight.W_700),
            ft.Text(name, expand=True, size=13),
        ])
        for (name, _), (color, _, _, mark) in zip(series, STYLES)
    ]
    table = [_cells("", *(name for name, _ in series), header=True)]
    table += [
        _cells(_when(m), *(money(v[m] if m < len(v) else Decimal("0")) for v in values))
        for m in sample_months(last)
    ]
    return [
        *legend,
        muted(money(max(max(v) for v in values))),
        ft.Semantics(
            label=tr("Line chart of the capital owed. The table below has the values."),
            content=canvas,
        ),
        ft.Row(
            alignment=ft.MainAxisAlignment.SPACE_BETWEEN,
            controls=[muted(f"{money(Decimal(0))} · {tr('Now')}"), muted(_when(last))],
        ),
        *table,
    ]


def _bar(value: Decimal, top: Decimal, color: str, label: str) -> ft.ProgressBar:
    return ft.ProgressBar(
        value=float(min(value / top, 1)) if top else 0, bar_height=10, border_radius=4,
        color=color, bgcolor=ft.Colors.SURFACE_CONTAINER_HIGHEST, semantics_label=label,
    )


def kind_chart(by_kind: dict) -> ft.Control:
    """Spending by kind, largest first. ``by_kind`` is ``Summary.by_kind``."""
    items = sorted(by_kind.items(), key=lambda item: -item[1].total)
    total = sum((t.total for _, t in items), Decimal("0.00"))
    rows: list[ft.Control] = [heading(tr("Spending by kind"))]
    if not total:
        rows.append(muted(tr("No expenses yet.")))
    else:
        top = items[0][1].total
        for kind, amounts in items:
            name = tr(kind.capitalize())
            text = f"{money(amounts.total)} ({amounts.total / total:.0%})"
            rows.append(ft.Column(tight=True, spacing=XS, controls=[
                ft.Row(alignment=ft.MainAxisAlignment.SPACE_BETWEEN,
                       controls=[muted(name), ft.Text(text)]),
                _bar(amounts.total, top, ft.Colors.PRIMARY, f"{name}: {text}"),
            ]))
    return card(*rows)


def room_chart(rooms: list) -> ft.Control:
    """Spent against budget for each room, all on one scale. Takes ``Summary.rooms``."""
    rows: list[ft.Control] = [heading(tr("Rooms: spent and budget"))]
    top = max((max(r.budget, r.spent.total) for r in rooms), default=Decimal("0"))
    if not top:
        rows.append(muted(tr("Add rooms with a budget or expenses to compare them.")))
        return card(*rows)
    rows.append(muted(tr("Upper bar: spent. Lower bar: budget.")))
    for room in sorted(rooms, key=lambda r: -r.spent.total):
        over = bool(room.budget) and room.spent.total > room.budget
        spent = tr("{0} spent", money(room.spent.total))
        budget = tr("Budget {0}", money(room.budget)) if room.budget else tr("No budget")
        controls: list[ft.Control] = [
            ft.Text(room.name, weight=ft.FontWeight.W_500),
            muted(f"{spent} · {budget}"),
            _bar(room.spent.total, top, ft.Colors.ERROR if over else ft.Colors.PRIMARY,
                 f"{room.name}: {spent}"),
            _bar(room.budget, top, ft.Colors.OUTLINE, f"{room.name}: {budget}"),
        ]
        if over:
            controls.append(status_line(
                ft.Icons.WARNING_AMBER,
                tr("Over by {0}", money(room.spent.total - room.budget)),
                ft.Colors.ERROR,
            ))
        rows.append(ft.Column(tight=True, spacing=XS, controls=controls))
    return card(*rows)
