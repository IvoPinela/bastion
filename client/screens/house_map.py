"""A map inside the app: this house and the comparable ones that have a postal code."""

import re

import flet as ft

from i18n import tr
from logic.geo import project, tiles, view
from screens.common import S, TOUCH, card, heading, muted

HEIGHT = 280
_CODE = re.compile(r"\b\d{4}-\d{3}\b")
_PIN = 32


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


def map_card(app, found) -> ft.Control:
    rows: list[ft.Control] = [heading(tr("Map"))]
    shown = places(app, found)
    if not shown:
        rows.append(muted(tr("Add a postal code to the house or to a comparable house.")))
        return card(*rows)

    page_width = app.page.width or 360
    width = int(max(240, min(420, page_width - 72)))
    zoom, left, top = view([p for _, p, _ in shown], width, HEIGHT, app.map_step)
    layers: list[ft.Control] = [
        ft.Image(src=url, left=x, top=y, width=256, height=256)
        for url, x, y in tiles(zoom, left, top, width, HEIGHT)
    ]
    # The owner's house is drawn last, on top of the others.
    for name, position, mine in sorted(shown, key=lambda s: s[2]):
        x, y = project(*position, zoom)
        layers.append(ft.Container(
            left=x - left - _PIN / 2, top=y - top - _PIN, tooltip=name,
            content=ft.Icon(
                ft.Icons.HOME_FILLED if mine else ft.Icons.LOCATION_ON,
                size=_PIN, color=ft.Colors.RED_700 if mine else ft.Colors.BLUE_800,
            ),
        ))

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
