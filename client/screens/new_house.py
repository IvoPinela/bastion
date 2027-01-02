"""The form for a new house: its name and, if wanted, where it is and its condominium."""

from decimal import Decimal
from uuid import uuid4

import flet as ft

from data.models import FixedCost, Profile
from data.repository import RepositoryError
from i18n import tr
from logic.formatting import parse_amount
from screens.common import DECIMAL_KEYBOARD, M, TOUCH, secondary_button


def open_new_house(app) -> None:
    name = ft.TextField(label=tr("Name"), autofocus=True)
    budget = ft.TextField(
        label=tr("Budget, VAT included (optional)"), prefix="€ ", keyboard_type=DECIMAL_KEYBOARD
    )
    postal = ft.TextField(label=tr("Postal code (1234-567)"), max_length=8)
    streets = ft.Dropdown(label=tr("Streets with this postal code"), visible=False)
    address = ft.TextField(label=tr("Street, number, floor"), max_length=300)
    city = ft.TextField(label=tr("Town or city"))
    municipality = ft.TextField(label=tr("Municipality"))
    district = ft.TextField(label=tr("District"))
    condominium = ft.TextField(
        label=tr("Condominium a month (optional)"), prefix="€ ",
        keyboard_type=DECIMAL_KEYBOARD,
    )

    def pick_street(e):
        address.value = streets.value
        app.page.update()

    streets.on_select = pick_street

    def search(e):
        try:
            found = app.repo.lookup_postal_code(postal.value.strip())
        except RepositoryError as error:
            postal.error = str(error)
        else:
            postal.error = None
            city.value = found["city"]
            municipality.value = found["municipality"]
            district.value = found["district"]
            streets.options = [ft.DropdownOption(key=s, text=s) for s in found["streets"]]
            streets.visible = bool(found["streets"])
        app.page.update()

    def submit(e):
        name.error = budget.error = postal.error = condominium.error = None
        amount = parse_amount(budget.value.strip() or "0")
        monthly = parse_amount(condominium.value.strip() or "0")
        code = postal.value.strip()
        if not name.value.strip():
            name.error = tr("Enter a name.")
        if amount is None:
            budget.error = tr("Enter an amount, for example 2500.")
        if monthly is None:
            condominium.error = tr("Enter an amount, for example 2500.")
        if code and not (len(code) == 8 and code[4] == "-"
                         and (code[:4] + code[5:]).isdigit()):
            postal.error = tr("Use the form 1234-567.")
        if name.error or budget.error or postal.error or condominium.error:
            app.page.update()
            return
        try:
            house = app.repo.add_house(name.value, amount)
        except RepositoryError as error:
            name.error = str(error)
            app.page.update()
            return
        app.house, app.tab, app.room_filter = house, 0, None
        message = tr("Saved.")
        # The house exists from here on: a failure below must not create it twice.
        try:
            place = Profile(
                address=address.value.strip(), postal_code=code, city=city.value.strip(),
                municipality=municipality.value.strip(), district=district.value.strip(),
            )
            if place != Profile():
                app.repo.save_profile(house.id, place)
            if monthly > Decimal(0):
                app.repo.add_cost(
                    house.id, FixedCost(uuid4(), "condominium", monthly, "monthly"))
        except RepositoryError as error:
            message = tr("Saved, but the address or condominium was not: {0}", str(error))
        app.close_dialog()
        app.render()
        app.notify(message)

    app.page.show_dialog(ft.AlertDialog(
        title=ft.Text(tr("New house")),
        scrollable=True,
        content=ft.Column(
            width=360, tight=True, spacing=M,
            horizontal_alignment=ft.CrossAxisAlignment.STRETCH,
            controls=[
                name, budget, postal,
                secondary_button(tr("Find by postal code"), search, ft.Icons.SEARCH),
                streets, address, city, municipality, district, condominium,
            ],
        ),
        actions=[
            ft.TextButton(tr("Cancel"), height=TOUCH, on_click=lambda e: app.close_dialog()),
            ft.FilledButton(tr("Save"), height=TOUCH, on_click=submit),
        ],
    ))
