"""Pictures for the Security screen: check gauge, donut, bars and network map.

Plain Flet controls and a canvas. Colour is never the only signal: every picture
has its figures in words beside it, and map nodes differ by icon as well.
Device names come from the network and are only ever shown as plain text.
"""

import asyncio
import math
from collections.abc import Callable
from dataclasses import dataclass

import flet as ft
import flet.canvas as cv

from i18n import tr
from screens.common import swatch, M, S, TOUCH, XS, muted

FRAMES = 12
FRAME_SECONDS = 0.03

_GAUGE_START = math.radians(150)
_GAUGE_SWEEP = math.radians(240)
_GAUGE_GAP = math.radians(5)


def _stroke(color: str, width: float, dash: list | None = None) -> ft.Paint:
    return ft.Paint(
        color=color, stroke_width=width, stroke_dash_pattern=dash,
        style=ft.PaintingStyle.STROKE,
    )


def _sweep(page, canvas: cv.Canvas, draw: Callable[[float], list]) -> None:
    """Draw the canvas from empty to full. Without a client it stays full."""
    run = getattr(page, "run_task", None)
    if not run:
        return
    canvas.shapes = draw(0.0)

    async def play():
        for frame in range(1, FRAMES + 1):
            await asyncio.sleep(FRAME_SECONDS)
            canvas.shapes = draw(frame / FRAMES)
            try:
                canvas.update()
            except RuntimeError:  # not on the page yet, or already replaced
                pass

    run(play)


# --- Gauge -----------------------------------------------------------------------


def gauge_shapes(passed: int, total: int, color: str, progress: float = 1.0) -> list:
    """One segment per check; the first ``passed`` are filled."""
    part = _GAUGE_SWEEP / total

    def arc(start: float, sweep: float, paint: ft.Paint) -> cv.Arc:
        return cv.Arc(10, 10, 180, 180, start, sweep, paint=paint)

    shapes = []
    for index in range(total):
        start = _GAUGE_START + part * index + _GAUGE_GAP / 2
        shapes.append(arc(start, part - _GAUGE_GAP, _stroke(ft.Colors.OUTLINE_VARIANT, 4)))
        filled = min(max(progress * passed - index, 0), 1)
        if filled:
            shapes.append(arc(start, (part - _GAUGE_GAP) * filled, _stroke(color, 16)))
    return shapes


def gauge(page, passed: int, total: int, color: str, animate: bool) -> ft.Control:
    canvas = cv.Canvas(shapes=gauge_shapes(passed, total, color), width=200, height=160)
    if animate:
        _sweep(page, canvas, lambda p: gauge_shapes(passed, total, color, p))
    words = tr("Checks passed: {0} of {1}", passed, total)
    said = (tr("All the checks passed.") if passed == total
            else tr("{0} of {1} checks still need your attention. They are listed below.",
                    total - passed, total))
    picture = ft.Semantics(label=words, content=ft.Stack(
        width=200, height=160,
        controls=[
            canvas,
            ft.Container(
                width=200, height=160, padding=ft.Padding.only(top=64),
                alignment=ft.Alignment.TOP_CENTER,
                content=ft.Text(f"{passed}/{total}", size=34, weight=ft.FontWeight.W_700),
            ),
        ],
    ))
    return ft.Column(
        width=260, tight=True, spacing=S,
        horizontal_alignment=ft.CrossAxisAlignment.CENTER,
        controls=[
            ft.Text(tr("Is my network in order?"), weight=ft.FontWeight.W_600),
            picture,
            ft.Text(said, text_align=ft.TextAlign.CENTER),
        ],
    )


# --- Donut -----------------------------------------------------------------------


def donut_shapes(known: int, unknown: int, progress: float = 1.0) -> list:
    """Known devices as a solid ring, the rest as a dashed one."""
    total = known + unknown

    def arc(start: float, sweep: float, paint: ft.Paint) -> cv.Arc:
        return cv.Arc(14, 14, 112, 112, start, sweep, paint=paint)

    if not total:
        return [arc(0, math.tau, _stroke(ft.Colors.OUTLINE_VARIANT, 20))]
    top = -math.pi / 2
    first = math.tau * known / total
    shapes = []
    if known:
        shapes.append(arc(top, first * progress, _stroke(ft.Colors.PRIMARY, 20)))
    if unknown:
        shapes.append(arc(
            top + first * progress, (math.tau - first) * progress,
            _stroke(ft.Colors.TERTIARY, 20, [6, 3]),
        ))
    return shapes


def _legend(mark: str, color: str, text: str) -> ft.Row:
    return ft.Row(tight=True, spacing=S, controls=[
        *([ft.Text(mark.split()[0])] if mark[:1].isdigit() else []),
        swatch(color, mark),
        ft.Text(text),
    ])


def donut(page, known: int, unknown: int, animate: bool) -> ft.Control:
    canvas = cv.Canvas(shapes=donut_shapes(known, unknown), width=140, height=140)
    if animate:
        _sweep(page, canvas, lambda p: donut_shapes(known, unknown, p))
    said = (tr("Do you know all of them? {0} of {1} devices are not marked as yours yet.",
               unknown, known + unknown) if unknown
            else tr("You have marked all your devices as known."))
    ring = ft.Row(
        wrap=True, spacing=M, run_spacing=S, alignment=ft.MainAxisAlignment.CENTER,
        vertical_alignment=ft.CrossAxisAlignment.CENTER,
        controls=[
            ft.Stack(width=140, height=140, controls=[
                canvas,
                ft.Container(
                    width=140, height=140, alignment=ft.Alignment.CENTER,
                    content=ft.Text(str(known + unknown), size=28, weight=ft.FontWeight.W_700),
                ),
            ]),
            ft.Column(tight=True, spacing=XS, controls=[
                _legend("━━", ft.Colors.PRIMARY, tr("Marked as known: {0}", known)),
                _legend("╍╍", ft.Colors.TERTIARY, tr("Not yet known: {0}", unknown)),
            ]),
        ],
    )
    return ft.Column(
        tight=True, spacing=S, horizontal_alignment=ft.CrossAxisAlignment.STRETCH,
        controls=[ft.Text(said, weight=ft.FontWeight.W_600), ring],
    )


# --- Bars ------------------------------------------------------------------------


@dataclass(frozen=True)
class Bar:
    icon: ft.IconData
    label: str
    value: int
    color: str


def bars(items: list[Bar]) -> ft.Control:
    """All on one scale that starts at zero; the figure is written beside each."""
    top = max((item.value for item in items), default=0)
    most = [item for item in items if item.value == top]
    said = (tr("Most common: {0} ({1}).", most[0].label, top) if top
            else tr("Nothing to report."))
    return ft.Column(
        tight=True, spacing=S, horizontal_alignment=ft.CrossAxisAlignment.STRETCH,
        controls=[
            ft.Text(said, weight=ft.FontWeight.W_600),
            *[ft.Column(
                tight=True, spacing=XS, horizontal_alignment=ft.CrossAxisAlignment.STRETCH,
                controls=[
                    ft.Row(spacing=S, controls=[
                        ft.Icon(item.icon, size=18, color=item.color),
                        ft.Text(item.label, expand=True, size=13),
                        ft.Text(str(item.value), weight=ft.FontWeight.W_600),
                    ]),
                    ft.ProgressBar(
                        value=item.value / top if top else 0, bar_height=10, border_radius=4,
                        color=item.color, bgcolor=ft.Colors.SURFACE_CONTAINER_HIGHEST,
                        semantics_label=f"{item.label}: {item.value}",
                    ),
                ],
            )
            for item in items],
        ],
    )


# --- Network map -----------------------------------------------------------------

# level: (fill, icon colour, icon, legend)
LEVELS = {
    "critical": (ft.Colors.ERROR, ft.Colors.ON_ERROR, ft.Icons.DANGEROUS_OUTLINED,
                 "Critical port open"),
    "warning": (ft.Colors.TERTIARY, ft.Colors.ON_TERTIARY, ft.Icons.WARNING_AMBER,
                "Risky port open"),
    "new": (ft.Colors.SECONDARY_CONTAINER, ft.Colors.ON_SECONDARY_CONTAINER,
            ft.Icons.HELP_OUTLINE, "Not yet marked as known"),
    "ok": (ft.Colors.PRIMARY_CONTAINER, ft.Colors.ON_PRIMARY_CONTAINER, ft.Icons.CHECK,
           "Known, no risky port found"),
}


@dataclass(frozen=True)
class Node:
    key: str
    label: str
    level: str


def map_side(page_width: float | None) -> int:
    """A square that fits a card on a 360 px phone."""
    return int(max(240, min((page_width or 360) - 72, 440)))


def ring_capacity(side: int) -> int:
    """How many 48 px targets fit around the router without touching."""
    return int(math.tau * (side / 2 - TOUCH / 2 - XS) / (TOUCH + S))


def positions(count: int, side: int) -> list[tuple[float, float]]:
    """Centres around the middle, starting at the top."""
    radius = side / 2 - TOUCH / 2 - XS
    angles = (math.tau * i / count - math.pi / 2 for i in range(count))
    return [(side / 2 + radius * math.cos(a), side / 2 + radius * math.sin(a)) for a in angles]


def network_map(
    page, router: Node | None, others: list[Node], selected: str,
    detail: Callable[[str], ft.Control], select: Callable[[str], None],
) -> list[ft.Control]:
    """The router in the middle and ``others`` around it, most urgent first.

    ``select`` remembers the tapped node; ``detail`` describes it.
    """
    side = map_side(page.width)
    shown = others[:ring_capacity(side)]
    points = positions(len(shown), side)
    middle = side / 2
    paint = _stroke(ft.Colors.OUTLINE_VARIANT, 2)
    buttons: dict[str, ft.Container] = {}
    panel = ft.AnimatedSwitcher(
        content=detail(selected), duration=200, reverse_duration=100,
    )

    def outline(chosen: bool) -> ft.Border:
        color = ft.Colors.ON_SURFACE if chosen else ft.Colors.TRANSPARENT
        return ft.Border.all(3, color)

    def tapped(key: str) -> None:
        select(key)
        for other, button in buttons.items():
            button.border = outline(other == key)
            button.scale = 1.15 if other == key else 1
        panel.content = detail(key)
        page.update()

    def node(item: Node, x: float, y: float, size: int, icon=None) -> ft.Container:
        fill, on_fill, level_icon, words = LEVELS[item.level]
        chosen = item.key == selected
        buttons[item.key] = ft.Container(
            left=x - size / 2, top=y - size / 2, width=size, height=size,
            shape=ft.BoxShape.CIRCLE, bgcolor=fill, alignment=ft.Alignment.CENTER,
            border=outline(chosen), scale=1.15 if chosen else 1, animate_scale=200,
            ink=True, on_click=lambda e: tapped(item.key),
            tooltip=f"{item.label}: {tr(words)}",
            content=ft.Icon(icon or level_icon, color=on_fill, size=22),
        )
        return buttons[item.key]

    if router:
        # A router with a problem shows the problem's icon instead of its own.
        icon = None if router.level in ("critical", "warning") else ft.Icons.ROUTER
        centre = node(router, middle, middle, 56, icon)
    else:
        centre = ft.Container(
            left=middle - 28, top=middle - 28, width=56, height=56, shape=ft.BoxShape.CIRCLE,
            bgcolor=ft.Colors.SURFACE_CONTAINER_HIGHEST, alignment=ft.Alignment.CENTER,
            tooltip=tr("Router not identified in the scan"),
            content=ft.Icon(ft.Icons.ROUTER, size=24),
        )
    canvas = cv.Canvas(
        width=side, height=side,
        shapes=[cv.Line(middle, middle, x, y, paint=paint) for x, y in points],
    )
    picture = ft.Stack(width=side, height=side, controls=[
        canvas, centre,
        *(node(item, x, y, TOUCH) for item, (x, y) in zip(shown, points)),
    ])
    legend = ft.Row(wrap=True, spacing=M, run_spacing=XS, controls=[
        ft.Row(tight=True, spacing=XS, controls=[
            ft.Container(
                width=24, height=24, shape=ft.BoxShape.CIRCLE, bgcolor=fill,
                alignment=ft.Alignment.CENTER, content=ft.Icon(icon, size=14, color=on_fill),
            ),
            ft.Text(tr(words), size=12),
        ])
        for fill, on_fill, icon, words in LEVELS.values()
    ])
    worry = sum(1 for item in others if item.level in ("critical", "warning"))
    rows: list[ft.Control] = [
        ft.Text(tr("Which devices should I look at? {0} have a risky port open.", worry)
                if worry else tr("No device around the router has a risky port open."),
                weight=ft.FontWeight.W_600),
        muted(tr("A port is a door a device keeps open to the network. Some are risky.")),
        ft.Row(alignment=ft.MainAxisAlignment.CENTER, controls=[picture]),
        legend,
        muted(tr("Tap a device to see its details.")),
        panel,
    ]
    if len(others) > len(shown):
        rows.append(muted(tr(
            "{0} more devices do not fit on the map. They are in the list below.",
            len(others) - len(shown),
        )))
    return rows
