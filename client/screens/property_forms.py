"""Dialogs to edit the purchase figures and house details, and to add records."""

from dataclasses import replace
from datetime import date
from decimal import Decimal

import flet as ft

from data.models import (
    CONDITIONS, COST_KINDS, ENERGY_CLASSES, FREQUENCIES, PROPERTY_TYPES, Comparable,
    FixedCost, Payment,
)
from data.repository import RepositoryError
from i18n import tr
from logic.formatting import date_text, parse_amount, parse_day
from screens.common import DECIMAL_KEYBOARD, M, TOUCH, secondary_button


_MONEY = {"prefix": "€ ", "keyboard_type": DECIMAL_KEYBOARD}


def _form(app, heading_text: str, fields: list[ft.Control], submit) -> None:
    """``submit`` returns False after marking the fields that are wrong."""

    def save(e):
        try:
            if submit() is False:
                app.page.update()
                return
        except RepositoryError as error:
            app.close_dialog()
            app.notify(str(error))
            return
        app.close_dialog()
        app.render()
        app.notify(tr("Saved."))

    app.page.show_dialog(
        ft.AlertDialog(
            title=ft.Text(heading_text),
            scrollable=True,
            content=ft.Column(
                width=360, tight=True, spacing=M, controls=fields,
                horizontal_alignment=ft.CrossAxisAlignment.STRETCH,
            ),
            actions=[
                ft.TextButton(tr("Cancel"), height=TOUCH, on_click=lambda e: app.close_dialog()),
                ft.FilledButton(tr("Save"), height=TOUCH, on_click=save),
            ],
        )
    )


def _number(field: ft.TextField, required: bool = False) -> Decimal | None:
    text = (field.value or "").strip()
    amount = parse_amount(text or "0")
    bad = amount is None or amount < 0 or (required and not amount)
    field.error = tr("Enter a number.") if bad else None
    return None if bad else amount


def _date(field: ft.TextField) -> date | None:
    try:
        value = parse_day(field.value)
    except ValueError:
        field.error = tr("Use day/month/year, for example 31/12/2026.")
        return None
    field.error = None
    return value


def edit_figures(app) -> None:
    house_id = app.house.id
    finance = app.repo.property(house_id).finance
    labels = {
        "purchase_price": (tr("Purchase price"), _MONEY),
        "purchase_costs": (tr("Purchase costs (IMT, stamp duty, notary)"), _MONEY),
        "area_m2": (tr("Area in m²"), {"keyboard_type": DECIMAL_KEYBOARD}),
        "reference_price_m2": (tr("Area's price per m² (for example from INE)"), _MONEY),
        "estimated_value": (tr("Your own value estimate (optional)"), _MONEY),
        "sale_fee_rate": (tr("Agency fee on sale, %"), {"keyboard_type": DECIMAL_KEYBOARD}),
    }
    fields = {
        name: ft.TextField(
            label=label,
            value=f"{getattr(finance, name):.2f}" if getattr(finance, name) else "",
            **extra,
        )
        for name, (label, extra) in labels.items()
    }

    def submit():
        values = {name: _number(field) for name, field in fields.items()}
        fee = values["sale_fee_rate"]
        if fee is not None and fee > 100:
            fields["sale_fee_rate"].error = tr("Use 0 to 100.")
            return False
        if any(value is None for value in values.values()):
            return False
        app.repo.save_finance(house_id, replace(finance, **values))
        return True

    _form(app, tr("Purchase and value"), list(fields.values()), submit)


def _choice(label: str, value: str, options: dict[str, str]) -> ft.Dropdown:
    return ft.Dropdown(
        label=label,
        value=value or "",
        options=[ft.DropdownOption(key="", text=tr("Not set"))]
        + [ft.DropdownOption(key=k, text=tr(t)) for k, t in options.items()],
    )


def _year(field: ft.TextField, first: int, last: int) -> int | None:
    """Empty is zero, "not set"."""
    text = (field.value or "").strip()
    if not text:
        field.error = None
        return 0
    if text.isdigit() and first <= int(text) <= last:
        field.error = None
        return int(text)
    field.error = tr('Use a year between {0} and {1}.', first, last)
    return None


def edit_profile(app) -> None:
    house_id = app.house.id
    profile = app.repo.property(house_id).profile
    this_year = date.today().year

    kind = _choice(tr("Type"), profile.property_type, PROPERTY_TYPES)
    typology = ft.TextField(label=tr("Typology (for example T2)"), value=profile.typology)
    built = ft.TextField(
        label=tr("Year built"), value=str(profile.build_year or ""),
        keyboard_type=ft.KeyboardType.NUMBER,
    )
    condition = _choice(tr("Condition"), profile.condition, CONDITIONS)
    energy = _choice(tr("Energy class"), profile.energy_class, {c: c for c in ENERGY_CLASSES})
    certified = ft.TextField(
        label=tr("Certificate year"), value=str(profile.energy_year or ""),
        keyboard_type=ft.KeyboardType.NUMBER,
    )
    postal = ft.TextField(label=tr("Postal code (1234-567)"), value=profile.postal_code)
    address = ft.TextField(label=tr("Street, number, floor"), value=profile.address, max_length=300)
    city = ft.TextField(label=tr("Town or city"), value=profile.city)
    municipality = ft.TextField(label=tr("Municipality"), value=profile.municipality)
    district = ft.TextField(label=tr("District"), value=profile.district)
    streets = ft.Dropdown(label=tr("Streets with this postal code"), visible=False)
    appraisal = ft.TextField(
        label=tr("Last appraisal value"),
        value=f"{profile.appraisal_value:.2f}" if profile.appraisal_value else "", **_MONEY,
    )
    appraised = ft.TextField(
        label=tr("Appraisal date (day/month/year)"),
        value=date_text(profile.appraisal_date) if profile.appraisal_date else "",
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

    def submit():
        year = _year(built, 1500, this_year + 5)
        issued = _year(certified, 2000, this_year)
        value = _number(appraisal)
        when = _date(appraised) if appraised.value.strip() else None
        code = postal.value.strip()
        valid_code = not code or (
            len(code) == 8 and code[4] == "-" and (code[:4] + code[5:]).isdigit()
        )
        postal.error = None if valid_code else tr("Use the form 1234-567.")
        if None in (year, issued, value) or not valid_code or (appraised.value.strip() and not when):
            return False
        app.repo.save_profile(house_id, replace(
            profile,
            property_type=kind.value or "", typology=typology.value.strip()[:20],
            build_year=year, condition=condition.value or "", energy_class=energy.value or "",
            energy_year=issued, address=address.value.strip(), postal_code=code,
            city=city.value.strip(), municipality=municipality.value.strip(),
            district=district.value.strip(), appraisal_value=value, appraisal_date=when,
        ))
        return True

    _form(app, tr("About the house"), [
        kind, typology, built, condition, energy, certified, postal,
        secondary_button(tr("Find by postal code"), search, ft.Icons.SEARCH),
        streets, address, city, municipality, district, appraisal, appraised,
    ], submit)


def add_cost(app) -> None:
    house_id = app.house.id
    kind = ft.Dropdown(
        label=tr("What"), value="condominium",
        options=[ft.DropdownOption(key=k, text=tr(t)) for k, t in COST_KINDS.items()],
    )
    amount = ft.TextField(label=tr("Amount"), **_MONEY)
    how_often = ft.Dropdown(
        label=tr("How often"), value="monthly",
        options=[ft.DropdownOption(key=k, text=tr(t)) for k, (t, _) in FREQUENCIES.items()],
    )
    note = ft.TextField(label=tr("Note (insurer, policy number...)"), max_length=200)

    ends = ft.TextField(label=tr("Insurance ends on (optional)"))

    def submit():
        value = _number(amount, required=True)
        ends_on = _date(ends) if ends.value.strip() else None
        if value is None or (ends.value.strip() and not ends_on):
            return False
        app.repo.add_cost(house_id, FixedCost(
            None, kind.value, value, how_often.value, note.value.strip(), ends_on))
        return True

    _form(app, tr("Add fixed cost"), [kind, amount, how_often, note, ends], submit)


def add_payment(app) -> None:
    house_id = app.house.id
    amount = ft.TextField(label=tr("Amount"), autofocus=True, **_MONEY)
    what = ft.TextField(label=tr("What for (optional)"), max_length=200)
    when = ft.TextField(label=tr("Date"), value=date_text(date.today()))

    def submit():
        value, paid_on = _number(amount, required=True), _date(when)
        if value is None or paid_on is None:
            return False
        app.repo.add_payment(house_id, Payment(None, paid_on, what.value.strip(), value))
        return True

    _form(app, tr("Add payment"), [amount, what, when], submit)


def add_comparable(app) -> None:
    house_id = app.house.id
    what = ft.TextField(label=tr("Which house"), autofocus=True, max_length=200)
    price = ft.TextField(label=tr("Price"), **_MONEY)
    area = ft.TextField(label=tr("Area in m²"), keyboard_type=DECIMAL_KEYBOARD)
    sold = ft.Checkbox(label=tr("It was sold at this price"), value=False)
    link = ft.TextField(label=tr("Link (optional)"))
    where = ft.TextField(label=tr("Where it is (optional)"), max_length=300)

    def submit():
        cost, size = _number(price, required=True), _number(area, required=True)
        what.error = None if what.value.strip() else tr("Enter a description.")
        if cost is None or size is None or what.error:
            return False
        app.repo.add_comparable(
            house_id,
            Comparable(None, what.value.strip(), cost, size, bool(sold.value), date.today(),
                       link.value.strip(), where.value.strip()),
        )
        return True

    _form(app, tr("Add comparable house"), [what, price, area, sold, where, link], submit)
