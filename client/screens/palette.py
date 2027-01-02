"""One colour for each kind of investment and of spending, and a ring chart.

The colour follows the thing, never its rank, and is always beside its name.
"""

import math

import flet as ft
import flet.canvas as cv

BLUE, ORANGE, AQUA, YELLOW = "#338ced", "#e76624", "#00a888", "#d28e05"
MAGENTA, GREEN, VIOLET, RED = "#e24d8b", "#0aac23", "#9887ef", "#eb6263"
GREY = "#8a8a8a"

KIND_COLORS = {"accounts": BLUE, "certificates": AQUA, "deposit": YELLOW, "ppr": VIOLET,
               "funds": GREEN, "shares": ORANGE, "crypto": MAGENTA, "other": GREY}
CATEGORY_COLORS = {"food": ORANGE, "house": BLUE, "bills": YELLOW, "transport": AQUA,
                   "health": RED, "leisure": MAGENTA, "shopping": VIOLET, "other": GREY}
KIND_ICONS = {"accounts": ft.Icons.ACCOUNT_BALANCE_WALLET, "certificates": ft.Icons.WORKSPACE_PREMIUM,
              "deposit": ft.Icons.SAVINGS, "ppr": ft.Icons.ELDERLY, "funds": ft.Icons.PIE_CHART,
              "shares": ft.Icons.SHOW_CHART, "crypto": ft.Icons.CURRENCY_BITCOIN,
              "other": ft.Icons.MORE_HORIZ}
CATEGORY_ICONS = {"food": ft.Icons.RESTAURANT, "house": ft.Icons.HOME, "bills": ft.Icons.RECEIPT_LONG,
                  "transport": ft.Icons.DIRECTIONS_CAR, "health": ft.Icons.FAVORITE,
                  "leisure": ft.Icons.SPORTS_ESPORTS, "shopping": ft.Icons.SHOPPING_BAG,
                  "other": ft.Icons.MORE_HORIZ}
GOOD, ATTENTION, DANGER = GREEN, YELLOW, RED

SIZE, STROKE, GAP = 180, 26, 0.025


def dot(color: str) -> ft.Control:
    return ft.Container(width=12, height=12, bgcolor=color, border_radius=6)


def badge(icon: str, color: str) -> ft.Control:
    """The thing's icon in its colour, on a soft circle of the same colour."""
    return ft.Container(width=32, height=32, border_radius=16, alignment=ft.Alignment.CENTER,
                        bgcolor=ft.Colors.with_opacity(0.18, color),
                        content=ft.Icon(icon, size=18, color=color))


def ring(parts: list[tuple[str, float]], centre: str) -> ft.Control:
    """``parts`` are (colour, amount), drawn clockwise from the top."""
    total = sum(v for _, v in parts)
    shapes, start = [], -math.pi / 2
    gap = GAP if len(parts) > 1 else 0
    for color, value in parts:
        sweep = value / total * math.tau if total else 0
        shapes.append(cv.Arc(
            x=STROKE / 2, y=STROKE / 2, width=SIZE - STROKE, height=SIZE - STROKE,
            start_angle=start, sweep_angle=max(sweep - gap, 0.005),
            paint=ft.Paint(color=color, style=ft.PaintingStyle.STROKE, stroke_width=STROKE)))
        start += sweep
    return ft.Row(alignment=ft.MainAxisAlignment.CENTER, controls=[ft.Stack(
        width=SIZE, height=SIZE, controls=[
            cv.Canvas(width=SIZE, height=SIZE, shapes=shapes),
            ft.Container(width=SIZE, height=SIZE, alignment=ft.Alignment.CENTER,
                         content=ft.Text(centre, size=18, weight=ft.FontWeight.W_700)),
        ])])
