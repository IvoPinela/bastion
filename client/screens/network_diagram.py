"""The home network as a tree: internet, router, then every device with its addresses.

It is a logical picture. The scan cannot see cables or which access point a device
uses, so the screen says so instead of pretending.
"""

from collections.abc import Callable

import flet as ft

from i18n import tr
from screens.common import M, S, XS, muted
from screens.security_charts import LEVELS

FILTERS = {"all": "All", "risk": "At risk", "new": "Not yet known"}
_LINE = ft.Colors.OUTLINE_VARIANT


def ip_order(device) -> tuple:
    parts = (device.ip or "").split(".")
    if len(parts) == 4 and all(p.isdigit() for p in parts):
        return (0, *map(int, parts))
    return (1, device.ip or "", device.mac)


def matches(device, label: str, level: str, query: str, chosen: str) -> bool:
    if chosen == "risk" and level not in ("critical", "warning"):
        return False
    if chosen == "new" and device.known:
        return False
    words = " ".join(filter(None, [label, device.ip, device.mac])).lower()
    return query.strip().lower() in words


def diagram(
    app, devices: list, router, label: Callable, level: Callable,
    detail: Callable[[object], ft.Control],
) -> list[ft.Control]:
    tree = ft.Column(tight=True, spacing=0,
                     horizontal_alignment=ft.CrossAxisAlignment.STRETCH)
    state = {"query": getattr(app, "network_query", ""),
             "filter": getattr(app, "network_filter", "all")}

    def box(device) -> ft.Control:
        fill, on_fill, icon, words = LEVELS[level(device)]
        key = str(device.id)
        open_ports = sum(p.open for p in device.ports)
        chosen = getattr(app, "security_selected", "") == key

        def tapped(e):
            app.security_selected = "" if chosen else key
            draw()
            app.page.update()

        head = ft.Container(
            padding=S, border_radius=8, ink=True, on_click=tapped, data=key,
            tooltip=f"{label(device)}: {tr(words)}",
            border=ft.Border.all(2 if chosen else 1, ft.Colors.PRIMARY if chosen else _LINE),
            content=ft.Row(spacing=S, controls=[
                ft.Container(width=36, height=36, border_radius=18, bgcolor=fill,
                             alignment=ft.Alignment.CENTER,
                             content=ft.Icon(ft.Icons.ROUTER if device is router else icon,
                                             size=20, color=on_fill)),
                ft.Column(tight=True, spacing=0, expand=True, controls=[
                    ft.Text(label(device), weight=ft.FontWeight.W_600),
                    ft.Text(f"IP {device.ip or '-'}", size=12, selectable=True),
                    ft.Text(f"MAC {device.mac}", size=12, selectable=True),
                    ft.Text(tr("{0} · open ports: {1}", tr(words), open_ports), size=12),
                ]),
                ft.Icon(ft.Icons.EXPAND_LESS if chosen else ft.Icons.EXPAND_MORE),
            ]),
        )
        if not chosen:
            return head
        return ft.Column(tight=True, spacing=XS,
                         horizontal_alignment=ft.CrossAxisAlignment.STRETCH,
                         controls=[head, detail(device)])

    def stem() -> ft.Control:
        return ft.Row(controls=[ft.Container(width=2, height=16, bgcolor=_LINE,
                                             margin=ft.Margin.only(left=26))])

    def draw() -> None:
        internet = ft.Row(spacing=S, controls=[
            ft.Container(width=54, alignment=ft.Alignment.CENTER,
                         content=ft.Icon(ft.Icons.PUBLIC, size=32)),
            ft.Text(tr("Internet"), weight=ft.FontWeight.W_600),
        ])
        middle = box(router) if router else ft.Row(spacing=S, controls=[
            ft.Container(width=54, alignment=ft.Alignment.CENTER,
                         content=ft.Icon(ft.Icons.ROUTER, size=32)),
            ft.Text(tr("Router not identified in the scan")),
        ])
        shown = [d for d in sorted(devices, key=ip_order) if d is not router
                 and matches(d, label(d), level(d), state["query"], state["filter"])]
        branches = [ft.Row(
            spacing=0, vertical_alignment=ft.CrossAxisAlignment.START, controls=[
                ft.Container(width=20, height=2, bgcolor=_LINE,
                             margin=ft.Margin.only(top=34)),
                ft.Container(expand=True, content=box(device)),
            ]) for device in shown]
        tree.controls = [internet, stem(), middle, stem(), ft.Container(
            margin=ft.Margin.only(left=26),
            border=ft.Border(left=ft.BorderSide(2, _LINE)),
            content=ft.Column(tight=True, spacing=S,
                              horizontal_alignment=ft.CrossAxisAlignment.STRETCH,
                              controls=branches or [muted(tr("No device matches."))]),
        )]

    def search(e):
        state["query"] = app.network_query = e.control.value or ""
        draw()
        app.page.update()

    def choose(key):
        def selected(e):
            state["filter"] = app.network_filter = key
            for chip in chips.controls:
                chip.selected = chip.data == key
            draw()
            app.page.update()

        return selected

    chips = ft.Row(wrap=True, spacing=S, controls=[
        ft.Chip(label=ft.Text(tr(name)), data=key, selected=key == state["filter"],
                on_select=choose(key))
        for key, name in FILTERS.items()
    ])
    def field() -> ft.Control:
        return ft.TextField(
            key="field", label=tr("Search by name, IP or MAC"), value=state["query"],
            prefix_icon=ft.Icons.SEARCH, on_change=search,
            suffix=ft.IconButton(ft.Icons.CLOSE, tooltip=tr("Close search"), on_click=close))

    def lens() -> ft.Control:
        return ft.Row(key="lens", controls=[ft.IconButton(
            ft.Icons.SEARCH, tooltip=tr("Search by name, IP or MAC"), on_click=expand)])

    def expand(e):
        finder.content = field()
        app.page.update()

    def close(e):
        state["query"] = app.network_query = ""
        finder.content = lens()
        draw()
        app.page.update()

    # A magnifier that opens into the search field.
    finder = ft.AnimatedSwitcher(
        content=field() if state["query"] else lens(), duration=250, reverse_duration=150,
        transition=ft.AnimatedSwitcherTransition.SCALE)
    draw()
    risky = sum(level(d) in ("critical", "warning") for d in devices)
    unknown = sum(not d.known for d in devices)
    ports = sum(p.open for d in devices for p in d.ports)
    return [
        ft.Text(tr("Devices: {0} · at risk: {1} · not yet known: {2} · open ports: {3}",
                   len(devices), risky, unknown, ports), weight=ft.FontWeight.W_600),
        finder,
        chips,
        ft.Container(padding=ft.Padding.only(top=M), content=tree),
        muted(tr("Tap a device to see its details.")),
    ]
