"""The dialog with the figures for renting and selling."""

from dataclasses import replace
from datetime import date

import flet as ft

from data.repository import RepositoryError
from i18n import tr
from logic.formatting import date_text, parse_amount, parse_day
from logic.invest import CONTRACT_RATES, Rental
from logic.loan import parse_rate
from screens.common import DECIMAL_KEYBOARD, M, S, TOUCH, muted


_MONEY = {"prefix": "€ ", "keyboard_type": DECIMAL_KEYBOARD}


def edit_rental(app, rental: Rental) -> None:
    house_id = app.house.id
    finance = app.repo.property(house_id).finance

    def cash(label, value):
        return ft.TextField(label=label, value=f"{value:.2f}" if value else "", **_MONEY)

    def number(label, value):
        return ft.TextField(label=label, value=f"{value.normalize():f}",
                            keyboard_type=DECIMAL_KEYBOARD)

    price = cash(tr("Price paid for the house"), finance.purchase_price)
    bought = ft.TextField(
        label=tr("Bought on (day/month/year)"),
        value=date_text(rental.purchase_date) if rental.purchase_date else "",
    )
    money_fields = {
        "rent": cash(tr("Monthly rent"), rental.rent),
        "condominium": cash(tr("Condominium a month"), rental.condominium),
        "imi": cash(tr("IMI a year"), rental.imi),
        "insurance": cash(tr("House insurance a year"), rental.insurance),
        "maintenance": cash(tr("Maintenance and repairs a year"), rental.maintenance),
    }
    numbers = {
        "empty_months": (number(tr("Months empty a year"), rental.empty_months), 0, 12),
        "management_rate": (number(tr("Management fee, % of rent"), rental.management_rate),
                            0, 100),
        "tax_rate": (number(tr("IRS rate on the rent, %"), rental.tax_rate), 0, 100),
        "rent_growth": (number(tr("Rent increase a year, %"), rental.rent_growth), -50, 50),
        "appreciation_low": (number(tr("Value change a year, low, %"),
                                    rental.appreciation_low), -50, 50),
        "appreciation_base": (number(tr("Value change a year, base, %"),
                                     rental.appreciation_base), -50, 50),
        "appreciation_high": (number(tr("Value change a year, high, %"),
                                     rental.appreciation_high), -50, 50),
        "sale_tax_rate": (number(tr("Your IRS rate for the sale gain, %"), rental.sale_tax_rate),
                          0, 100),
        "other_return": (number(tr("Return on sale money elsewhere, % a year"),
                                rental.other_return), -50, 50),
    }
    years = ft.TextField(label=tr("Years to look ahead"), value=str(rental.years),
                         keyboard_type=ft.KeyboardType.NUMBER)
    names = {
        "standard": tr("Under 5 years (25%)"),
        "years5": tr("Home lease of 5 to 10 years (15%)"),
        "years10": tr("Home lease of 10 to 20 years (10%)"),
        "years20": tr("Home lease of 20 years or more (5%)"),
        "moderate": tr("Moderate rent up to €2,300, 2026 rule (10%)"),
    }
    contract = ft.Dropdown(
        label=tr("Type of lease"), value=rental.contract,
        options=[ft.DropdownOption(key=k, text=v) for k, v in names.items()],
    )

    def step(heading_text: str, fields: list, opened: bool = False) -> ft.ExpansionTile:
        return ft.ExpansionTile(
            title=ft.Text(heading_text, weight=ft.FontWeight.W_600), expanded=opened,
            maintain_state=True, controls=[ft.Container(padding=S, content=ft.Column(
                tight=True, spacing=M, controls=fields,
                horizontal_alignment=ft.CrossAxisAlignment.STRETCH))],
        )

    empty = numbers["empty_months"][0]
    steps = [
        step(tr("1. The purchase and the rent"),
             [price, bought, money_fields["rent"], empty], True),
        step(tr("2. What the house costs you"),
             [*(money_fields[k] for k in ("condominium", "imi", "insurance", "maintenance")),
              numbers["management_rate"][0]]),
        step(tr("3. Taxes"),
             [contract, numbers["tax_rate"][0], numbers["sale_tax_rate"][0]]),
        step(tr("4. Looking ahead (already filled in)"),
             [*(numbers[k][0] for k in ("rent_growth", "appreciation_low", "appreciation_base",
                                        "appreciation_high", "other_return")), years]),
    ]
    empty.helper = tr("Months a year with no tenant.")
    numbers["management_rate"][0].helper = tr("What an agency charges. 0 if you do it yourself.")
    numbers["sale_tax_rate"][0].helper = tr("The IRS rate on your top income.")
    numbers["other_return"][0].helper = tr("What the sale money could earn, for example a deposit.")

    def picked(e):
        numbers["tax_rate"][0].value = str(CONTRACT_RATES[contract.value])
        app.page.update()

    contract.on_select = picked

    def save(e):
        values = {}
        for name, field in money_fields.items():
            values[name] = parse_amount((field.value or "").strip() or "0")
            field.error = None if values[name] is not None else tr("Enter a number.")
        for name, (field, low, high) in numbers.items():
            found = parse_rate((field.value or "").strip() or "0")
            good = found is not None and low <= found <= high
            values[name] = found if good else None
            field.error = None if good else tr("Use {0} to {1}.", low, high)
        cost = parse_amount((price.value or "").strip() or "0")
        price.error = None if cost is not None else tr("Enter a number.")
        ahead = (years.value or "").strip()
        good = ahead.isdecimal() and 1 <= int(ahead) <= 40
        years.error = None if good else tr("Use {0} to {1}.", 1, 40)
        text = (bought.value or "").strip()
        try:
            when = parse_day(text) if text else None
            bought.error = (tr("The date cannot be in the future.")
                            if when and when > date.today() else None)
        except ValueError:
            when = None
            bought.error = tr("Use day/month/year, for example 31/12/2026.")
        fields = [price, bought, years, *money_fields.values(),
                  *(f for f, _, _ in numbers.values())]
        if any(f.error for f in fields):
            for tile in steps:  # open the steps that hold a mistake
                if any(getattr(f, "error", None) for f in tile.controls[0].content.controls):
                    tile.expanded = True
            app.page.update()
            return
        try:
            app.repo.save_invest(house_id, Rental(
                purchase_date=when, contract=contract.value, years=int(ahead), **values
            ))
            if cost != finance.purchase_price:
                app.repo.save_finance(house_id, replace(finance, purchase_price=cost))
        except RepositoryError as error:
            app.close_dialog()
            app.notify(str(error))
            return
        app.close_dialog()
        app.render()
        app.notify(tr("Saved."))

    n = {name: field for name, (field, _, _) in numbers.items()}
    app.page.show_dialog(ft.AlertDialog(
        title=ft.Text(tr("Renting figures")), scrollable=True,
        content=ft.Column(
            width=360, tight=True, spacing=M,
            horizontal_alignment=ft.CrossAxisAlignment.STRETCH,
            controls=[muted(tr("You type these. Bastion never connects to your bank.")), *steps],
        ),
        actions=[
            ft.TextButton(tr("Cancel"), height=TOUCH, on_click=lambda e: app.close_dialog()),
            ft.FilledButton(tr("Save"), height=TOUCH, on_click=save),
        ],
    ))
