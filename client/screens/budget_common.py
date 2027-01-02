"""Names, fields, dialogs and rows shared by the sections of the budget screen."""

from dataclasses import replace
from decimal import Decimal

import flet as ft

from data.repository import ConflictError, RepositoryError
from i18n import tr
from logic import budget as b
from logic.formatting import money, parse_amount
from logic.loan import plan
from screens import palette
from screens.common import DECIMAL_KEYBOARD, M, S, TOUCH, pair


ZERO = Decimal("0.00")


KINDS = {"accounts": "Accounts", "certificates": "Certificates", "deposit": "Term deposit",
         "ppr": "Retirement plan (PPR)", "funds": "Funds and ETFs", "shares": "Shares",
         "crypto": "Crypto", "other": "Other"}
CATEGORIES = {"food": "Food", "house": "House", "bills": "Bills", "transport": "Transport",
              "health": "Health", "leisure": "Leisure", "shopping": "Shopping",
              "other": "Other"}
ACCOUNTS = {"main": "Main account", "savings": "Savings account",
            "meal": "Meal card", "flex": "Flex benefits"}
CERTIFICATES = {"aforro": "Savings certificates (Aforro)",
                "tesouro": "Treasury certificates"}


def housing(app) -> b.Housing:
    """The home's monthly cost, from what is recorded for the house."""
    found = app.repo.property(app.house.id)
    loan = app.repo.loan(app.house.id)
    by_kind: dict[str, Decimal] = {}
    for cost in found.costs:
        by_kind[cost.kind] = by_kind.get(cost.kind, ZERO) + cost.yearly

    def month(*kinds: str) -> Decimal:
        return b.cents(sum((by_kind.pop(k, ZERO) for k in kinds), ZERO) / 12)

    paid = ZERO
    premiums = month("home_insurance", "life_insurance")
    typed_mortgage = month("mortgage")
    if loan and loan.capital:
        paid = plan(loan.capital, loan.annual_rate, loan.months).instalment
        premiums = premiums or loan.insurance
    condominium, imi = month("condominium"), month("property_tax")
    other = month(*list(by_kind))
    return b.Housing(paid or typed_mortgage, condominium, premiums, imi, other)


def _dialog(app, title_text: str, fields: list, submit) -> None:
    def save(e):
        try:
            if not submit():
                app.page.update()
                return
        except RepositoryError as error:
            app.close_dialog()
            if isinstance(error, ConflictError):
                app.render()  # show what the other device saved
            app.notify(str(error))
            return
        app.close_dialog()
        app.render()
        app.notify(tr("Saved."))

    app.page.show_dialog(ft.AlertDialog(
        title=ft.Text(title_text), scrollable=True,
        content=ft.Column(width=360, tight=True, spacing=M, controls=fields,
                          horizontal_alignment=ft.CrossAxisAlignment.STRETCH),
        actions=[
            ft.TextButton(tr("Cancel"), height=TOUCH, on_click=lambda e: app.close_dialog()),
            ft.FilledButton(tr("Save"), height=TOUCH, on_click=save),
        ],
    ))


def _attempt(app, action) -> None:
    """``app.attempt``, showing the newer figures when a save is refused."""
    def reloading():
        try:
            action()
        except ConflictError:
            app.render()
            raise

    app.attempt(reloading)


def _field(label: str, value=None, help_text: str | None = None) -> ft.TextField:
    return ft.TextField(label=label, value=str(value) if value else "", helper=help_text,
                        keyboard_type=DECIMAL_KEYBOARD)


def _number(field, parse=parse_amount) -> Decimal | None:
    value = parse((field.value or "").strip() or "0")
    field.error = None if value is not None and value >= 0 else tr("Enter a number.")
    return value


def _whole(field, low: int, high: int) -> int | None:
    text = (field.value or "").strip()
    valid = text.isdecimal() and low <= int(text) <= high
    field.error = None if valid else tr("Enter a number from {0} to {1}.", low, high)
    return int(text) if valid else None


def _choice(label: str, value: str, choices: dict) -> ft.Dropdown:
    return ft.Dropdown(label=label, value=value, options=[
        ft.DropdownOption(key=k, text=tr(v)) for k, v in choices.items()])


def _delete_button(app, budget: b.Budget, name: str, item) -> ft.Control:
    def delete(e):
        def action():
            left = list(getattr(budget, name))
            left.remove(item)
            app.repo.save_budget(replace(budget, **{name: tuple(left)}))
            app.render()

        _attempt(app, action)

    return ft.IconButton(ft.Icons.DELETE_OUTLINE, tooltip=tr("Delete"), width=TOUCH,
                         height=TOUCH, on_click=delete)


def _bar(label: str, amount: Decimal, largest: Decimal, total: Decimal | None = None,
         color: str | None = None, icon: str | None = None):
    share = f" · {round(amount / total * 100)}%" if total else ""
    line = pair(label, money(amount) + share)
    if color:
        line = ft.Row(spacing=S, controls=[palette.badge(icon, color) if icon else palette.dot(color),
                                           ft.Container(content=line, expand=True)])
    return ft.Column(tight=True, spacing=2,
                     horizontal_alignment=ft.CrossAxisAlignment.STRETCH, controls=[
                         line,
                         ft.ProgressBar(value=float(min(amount / largest, 1)) if largest else 0,
                                        color=color, bar_height=8, border_radius=4),
                     ])


def _month_name(stamp: str) -> str:
    return f"{stamp[5:]}/{stamp[:4]}"
