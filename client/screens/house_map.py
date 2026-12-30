"""A map inside the app: this house and the comparable ones that have a postal code."""

import re

import flet as ft

from i18n import tr
from logic.geo import project, tiles, view
from screens.common import S, TOUCH, card, heading, muted

HEIGHT = 360
_CODE = re.compile(r"\b\d{4}-\d{3}\b")
_BUBBLE, _DROP, _ARROW = 180, 58, 28


def places(app, found) -> list[tuple[str, tuple[float, float], bool]]:
    """(name, position, is own house) for everything that can be located."""
    located = []
    own = found.profile.postal_code
    wanted = [(app.house.name, own, True)] if own else []
    for c in found.comparables:
        code = _CODE.search(c.location)
        if code:
            wanted.append((c.description, code.group(), False))
    for name, code, mine in wanted:
        position = app.repo.locate(code)
        if position:
            located.append((name, position, mine))
    return located


def marker(x: float, y: float, name: str, mine: bool) -> ft.Control:
    """A name bubble with an arrow pointing down at the exact spot."""
    colour = ft.Colors.RED_700 if mine else ft.Colors.BLUE_800
    return ft.Container(
        left=x - _BUBBLE / 2, top=y - _DROP, width=_BUBBLE, height=_DROP, tooltip=name,
        content=ft.Column(
            spacing=0, tight=True, alignment=ft.MainAxisAlignment.END,
            horizontal_alignment=ft.CrossAxisAlignment.CENTER,
            controls=[
                ft.Container(
                    bgcolor=colour, border_radius=14,
                    padding=ft.Padding.symmetric(horizontal=10, vertical=4),
                    shadow=ft.BoxShadow(blur_radius=8, color=ft.Colors.BLACK_45),
                    content=ft.Row(tight=True, spacing=4, controls=[
                        ft.Icon(ft.Icons.HOME_FILLED if mine else ft.Icons.SELL,
                                size=16 if mine else 13, color=ft.Colors.WHITE),
                        ft.Text(name[:20], size=12 if mine else 11, color=ft.Colors.WHITE,
                                weight=ft.FontWeight.BOLD if mine else ft.FontWeight.W_500),
                    ]),
                ),
                # The triangle fills only the middle of its icon box, so the box is cut.
                ft.Container(width=_ARROW, height=6, content=ft.Stack(
                    clip_behavior=ft.ClipBehavior.NONE,
                    controls=[ft.Container(top=-11.5, content=ft.Icon(
                        ft.Icons.ARROW_DROP_DOWN, size=_ARROW, color=colour))],
                )),
            ],
        ),
    )


def map_card(app, found) -> ft.Control:
    rows: list[ft.Control] = [heading(tr("Map"))]
    shown = places(app, found)
    if not shown:
        rows.append(muted(tr("Add a postal code to the house or to a comparable house.")))
        return card(*rows)

    page_width = app.page.width or 360
    width = int(max(240, min(720, page_width - (169 if page_width >= 700 else 72))))
    zoom, left, top = view([p for _, p, _ in shown], width, HEIGHT, app.map_step)
    layers: list[ft.Control] = [
        ft.Image(src=url, left=x, top=y, width=256, height=256)
        for url, x, y in tiles(zoom, left, top, width, HEIGHT)
    ]
    # The owner's house is drawn last, on top of the others.
    for name, position, mine in sorted(shown, key=lambda s: s[2]):
        x, y = project(*position, zoom)
        layers.append(marker(x - left, y - top, name, mine))

    def change(step: int) -> None:
        app.map_step = max(-6, min(3, app.map_step + step))
        app.render()

    rows += [
        ft.Row(
            alignment=ft.MainAxisAlignment.CENTER,
            controls=[ft.Container(
                width=width, height=HEIGHT, border_radius=8,
                clip_behavior=ft.ClipBehavior.HARD_EDGE,
                content=ft.Stack(width=width, height=HEIGHT, controls=layers),
            )],
        ),
        ft.Row(
            spacing=S,
            controls=[
                ft.Container(expand=True, content=muted("© OpenStreetMap contributors")),
                ft.IconButton(ft.Icons.REMOVE, tooltip=tr("Zoom out"), width=TOUCH, height=TOUCH,
                              on_click=lambda e: change(-1)),
                ft.IconButton(ft.Icons.ADD, tooltip=tr("Zoom in"), width=TOUCH, height=TOUCH,
                              on_click=lambda e: change(1)),
            ],
        ),
        muted(tr("Positions come from the postal code, so they are approximate.")),
    ]
    return card(*rows)
