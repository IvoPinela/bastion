"""Theme, spacing and the small building blocks used by every screen."""

from collections.abc import Callable

import flet as ft

from core.summary import HouseSummary
from logic.formatting import money
from logic.insights import budget_status
from i18n import tr

XS, S, M, L = 4, 8, 16, 24
TOUCH = 48
WIDE_BREAKPOINT = 720
MAX_CONTENT_WIDTH = 960
# Android's numeric keyboard (NUMBER) has no decimal key; the phone keypad has one.
DECIMAL_KEYBOARD = ft.KeyboardType.PHONE


def theme() -> ft.Theme:
    return ft.Theme(
        color_scheme_seed=ft.Colors.TEAL,
        material_tap_target_size=ft.MaterialTapTargetSize.PADDED,
    )


def title(text: str) -> ft.Text:
    return ft.Text(text, size=22, weight=ft.FontWeight.W_600)


def heading(text: str) -> ft.Text:
    return ft.Text(text, size=16, weight=ft.FontWeight.W_600)


def muted(text: str) -> ft.Text:
    return ft.Text(text, size=13, color=ft.Colors.ON_SURFACE_VARIANT)


def card(*controls: ft.Control, on_click: Callable | None = None,
         spacing: int = S) -> ft.Container:
    """A card that seems to float, with the page showing through a little."""
    return ft.Container(
        padding=M,
        border_radius=20,
        bgcolor=ft.Colors.with_opacity(0.7, ft.Colors.SURFACE_CONTAINER_HIGHEST),
        border=ft.Border.all(1, ft.Colors.with_opacity(0.55, ft.Colors.OUTLINE_VARIANT)),
        # Only outside, so that it does not darken the see-through inside.
        shadow=ft.BoxShadow(blur_radius=18, offset=ft.Offset(0, 6),
                            color=ft.Colors.with_opacity(0.18, ft.Colors.SHADOW),
                            blur_style=ft.BlurStyle.OUTER),
        ink=on_click is not None,
        on_click=on_click,
        content=ft.Column(
            spacing=spacing,
            tight=True,
            horizontal_alignment=ft.CrossAxisAlignment.STRETCH,
            controls=list(controls),
        ),
    )


def pair(label: str, value: str) -> ft.Row:
    """A label next to its value."""
    return ft.Row(
        alignment=ft.MainAxisAlignment.SPACE_BETWEEN,
        controls=[muted(label), ft.Text(value, weight=ft.FontWeight.W_500)],
    )


def status_line(icon: ft.IconData, text: str, color: str | None = None) -> ft.Row:
    return ft.Row(
        spacing=S,
        controls=[
            ft.Icon(icon, size=18, color=color or ft.Colors.ON_SURFACE_VARIANT),
            ft.Text(text, color=color, expand=True),
        ],
    )


def budget_bar(summary: HouseSummary) -> list[ft.Control]:
    """Progress bar and status. Over budget uses icon, words and colour."""
    status = budget_status(summary)
    color = ft.Colors.ERROR if status.over else None
    if status.over:
        icon = ft.Icons.WARNING_AMBER
    elif summary.budget:
        icon = ft.Icons.CHECK_CIRCLE_OUTLINE
    else:
        icon = ft.Icons.HELP_OUTLINE
    controls: list[ft.Control] = []
    if summary.budget:
        controls.append(
            ft.ProgressBar(
                value=status.fraction, bar_height=8, border_radius=4, color=color,
                semantics_label=status.text,
            )
        )
        controls.append(muted(tr('{0} of {1}', money(summary.spent.total), money(summary.budget))))
    else:
        controls.append(muted(tr('{0} spent', money(summary.spent.total))))
    controls.append(status_line(icon, status.text, color))
    return controls


def primary_button(text: str, on_click: Callable, icon=None) -> ft.FilledButton:
    """The one main action of a screen."""
    return ft.FilledButton(text, icon=icon, on_click=on_click, height=TOUCH)


def secondary_button(
    text: str, on_click: Callable | None, icon: ft.IconData | None = None, url: str | None = None
) -> ft.Control:
    return ft.OutlinedButton(text, icon=icon, height=TOUCH, on_click=on_click, url=url)


def empty_state(icon: ft.IconData, text: str, button: ft.Control | None = None) -> ft.Control:
    controls: list[ft.Control] = [
        ft.Icon(icon, size=48, color=ft.Colors.ON_SURFACE_VARIANT),
        ft.Text(text, text_align=ft.TextAlign.CENTER),
    ]
    if button:
        controls.append(button)
    return ft.Container(
        padding=L,
        alignment=ft.Alignment.CENTER,
        content=ft.Column(
            tight=True, spacing=M,
            horizontal_alignment=ft.CrossAxisAlignment.CENTER,
            controls=controls,
        ),
    )


def grid(cards: list[ft.Control]) -> ft.ResponsiveRow:
    """One column on phones, two on wider screens."""
    for item in cards:
        item.col = {"xs": 12, "md": 6}
    return ft.ResponsiveRow(spacing=M, run_spacing=M, controls=cards)


# Pieces of each sample: (how many, width of each).
_PIECES = {"╍": (3, 6), "┈": (5, 2)}


def swatch(color: str, mark: str = "━") -> ft.Row:
    """A short line sample for a legend, solid, dashed or dotted."""
    count, width = _PIECES.get(mark[:1], (1, 24))
    return ft.Row(width=24, spacing=3, tight=True, controls=[
        ft.Container(width=width, height=4, bgcolor=color, border_radius=2)
        for _ in range(count)
    ])
