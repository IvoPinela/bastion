"""Budget: the month, accounts and certificates, the salary split, simulations and
payment dates. Everything is typed by the owner; nothing connects to a bank.

This module switches between the sections; each one is in a ``budget_*`` module.
"""

import flet as ft

from i18n import tr
from screens.budget_accounts import _accounts
from screens.budget_common import CATEGORIES, _attempt, _dialog, _field, _number, housing
from screens.budget_dates import _dates
from screens.budget_demo import seed_budget
from screens.budget_invest import _invest
from screens.budget_month import _month, _split
from screens.budget_sims import _sims
from screens.budget_spending import _spending
from screens.common import S, grid, title

__all__ = [
    "CATEGORIES", "SECTIONS", "_attempt", "_dialog", "_field", "_number", "budget_view",
    "housing", "seed_budget",
]


SECTIONS = {"month": "My month", "accounts": "Accounts", "invest": "Investments",
            "spending": "Spending", "split": "Salary", "sims": "Simulate", "dates": "Dates"}
SECTION_ICONS = {"month": ft.Icons.CALENDAR_MONTH, "accounts": ft.Icons.ACCOUNT_BALANCE,
                 "invest": ft.Icons.TRENDING_UP, "spending": ft.Icons.SHOPPING_CART,
                 "split": ft.Icons.PAYMENTS, "sims": ft.Icons.CALCULATE,
                 "dates": ft.Icons.EVENT}


_BODIES = {"month": _month, "accounts": _accounts, "invest": _invest, "spending": _spending,
           "split": _split, "sims": _sims, "dates": _dates}


def budget_view(app) -> list[ft.Control]:
    section = getattr(app, "budget_section", "month")

    def choose(name: str):
        def go(e):
            app.budget_section = name
            app.render()
        return go

    # Chips wrap, so five sections still fit a narrow phone.
    tabs = ft.Row(wrap=True, spacing=S, run_spacing=S, controls=[
        ft.Chip(label=ft.Text(tr(label)), leading=ft.Icon(SECTION_ICONS[key], size=18),
                selected=key == section, on_select=choose(key), show_checkmark=False)
        for key, label in SECTIONS.items()
    ])
    return [title(tr("Budget")), tabs, grid(_BODIES[section](app, app.repo.budget()))]
