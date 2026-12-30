"""Purchase, value, comparable houses and documents of the selected house."""

from dataclasses import replace
from datetime import date
from decimal import Decimal
from urllib.parse import urlencode

import flet as ft

from attachment import ALLOWED_EXTENSIONS
from data.models import (
    CONDITIONS, COST_KINDS, DOCUMENT_KINDS, ENERGY_CLASSES, FREQUENCIES, PROPERTY_TYPES,
    Comparable, FixedCost, Payment,
)
from data.repository import RepositoryError
from logic.formatting import day, money, parse_amount
from screens.common import (
    DECIMAL_KEYBOARD, M, S, TOUCH, card, grid, heading, muted, pair, secondary_button,
    status_line, title,
)

_MONEY = {"prefix": "€ ", "keyboard_type": DECIMAL_KEYBOARD}


def _or_unknown(value: Decimal | None) -> str:
    return "-" if value is None else money(value)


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
        app.notify("Saved.")

    app.page.show_dialog(
        ft.AlertDialog(
            title=ft.Text(heading_text),
            scrollable=True,
            content=ft.Column(
                width=360, tight=True, spacing=M, controls=fields,
                horizontal_alignment=ft.CrossAxisAlignment.STRETCH,
            ),
            actions=[
                ft.TextButton("Cancel", height=TOUCH, on_click=lambda e: app.close_dialog()),
                ft.FilledButton("Save", height=TOUCH, on_click=save),
            ],
        )
    )


def _number(field: ft.TextField, required: bool = False) -> Decimal | None:
    text = (field.value or "").strip()
    amount = parse_amount(text or "0")
    bad = amount is None or amount < 0 or (required and not amount)
    field.error = "Enter a number." if bad else None
    return None if bad else amount


def _date(field: ft.TextField) -> date | None:
    try:
        value = date.fromisoformat(field.value.strip())
    except ValueError:
        field.error = "Use year-month-day, for example 2026-12-31."
        return None
    field.error = None
    return value


def edit_figures(app) -> None:
    house_id = app.house.id
    finance = app.repo.property(house_id).finance
    labels = {
        "purchase_price": ("Purchase price", _MONEY),
        "purchase_costs": ("Purchase costs (IMT, stamp duty, notary)", _MONEY),
        "area_m2": ("Area in m²", {"keyboard_type": DECIMAL_KEYBOARD}),
        "reference_price_m2": ("Area's price per m² (for example from INE)", _MONEY),
        "estimated_value": ("Your own value estimate (optional)", _MONEY),
        "sale_fee_rate": ("Agency fee on sale, %", {"keyboard_type": DECIMAL_KEYBOARD}),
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
            fields["sale_fee_rate"].error = "Use 0 to 100."
            return False
        if any(value is None for value in values.values()):
            return False
        app.repo.save_finance(house_id, replace(finance, **values))
        return True

    _form(app, "Purchase and value", list(fields.values()), submit)


def _choice(label: str, value: str, options: dict[str, str]) -> ft.Dropdown:
    return ft.Dropdown(
        label=label,
        value=value or "",
        options=[ft.DropdownOption(key="", text="Not set")]
        + [ft.DropdownOption(key=k, text=t) for k, t in options.items()],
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
    field.error = f"Use a year between {first} and {last}."
    return None


def edit_profile(app) -> None:
    house_id = app.house.id
    profile = app.repo.property(house_id).profile
    this_year = date.today().year

    kind = _choice("Type", profile.property_type, PROPERTY_TYPES)
    typology = ft.TextField(label="Typology (for example T2)", value=profile.typology)
    built = ft.TextField(
        label="Year built", value=str(profile.build_year or ""),
        keyboard_type=ft.KeyboardType.NUMBER,
    )
    condition = _choice("Condition", profile.condition, CONDITIONS)
    energy = _choice("Energy class", profile.energy_class, {c: c for c in ENERGY_CLASSES})
    certified = ft.TextField(
        label="Certificate year", value=str(profile.energy_year or ""),
        keyboard_type=ft.KeyboardType.NUMBER,
    )
    postal = ft.TextField(label="Postal code (1234-567)", value=profile.postal_code)
    address = ft.TextField(label="Street, number, floor", value=profile.address, max_length=300)
    city = ft.TextField(label="Town or city", value=profile.city)
    municipality = ft.TextField(label="Municipality", value=profile.municipality)
    district = ft.TextField(label="District", value=profile.district)
    streets = ft.Dropdown(label="Streets with this postal code", visible=False)
    appraisal = ft.TextField(
        label="Last appraisal value",
        value=f"{profile.appraisal_value:.2f}" if profile.appraisal_value else "", **_MONEY,
    )
    appraised = ft.TextField(
        label="Appraisal date (year-month-day)",
        value=profile.appraisal_date.isoformat() if profile.appraisal_date else "",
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
        postal.error = None if valid_code else "Use the form 1234-567."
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

    _form(app, "About the house", [
        kind, typology, built, condition, energy, certified, postal,
        secondary_button("Find by postal code", search, ft.Icons.SEARCH),
        streets, address, city, municipality, district, appraisal, appraised,
    ], submit)


def add_cost(app) -> None:
    house_id = app.house.id
    kind = ft.Dropdown(
        label="What", value="condominium",
        options=[ft.DropdownOption(key=k, text=t) for k, t in COST_KINDS.items()],
    )
    amount = ft.TextField(label="Amount", **_MONEY)
    how_often = ft.Dropdown(
        label="How often", value="monthly",
        options=[ft.DropdownOption(key=k, text=t) for k, (t, _) in FREQUENCIES.items()],
    )
    note = ft.TextField(label="Note (insurer, policy number...)", max_length=200)

    def submit():
        value = _number(amount, required=True)
        if value is None:
            return False
        app.repo.add_cost(
            house_id, FixedCost(None, kind.value, value, how_often.value, note.value.strip())
        )
        return True

    _form(app, "Add fixed cost", [kind, amount, how_often, note], submit)


def certificate_notice(profile) -> ft.Control | None:
    """A warning when the energy certificate has run out or runs out this year or next."""
    until = profile.certificate_until()
    if until is None or until > date.today().year + 1:
        return None
    word = "expired" if until < date.today().year else "expires"
    return status_line(
        ft.Icons.WARNING_AMBER, f"Energy certificate {word} in {until}", ft.Colors.ERROR
    )


def _profile_card(app, profile) -> ft.Control:
    kind = " ".join(
        filter(None, [PROPERTY_TYPES.get(profile.property_type, ""), profile.typology])
    )
    age = profile.age(date.today())
    place = ", ".join(filter(None, [
        profile.address,
        " ".join(filter(None, [profile.postal_code, profile.city])),
    ]))
    energy = profile.energy_class or "-"
    if profile.certificate_until():
        energy += f" (valid until {profile.certificate_until()})"
    rows: list[ft.Control] = [
        heading("About the house"),
        pair("Type", kind or "-"),
        pair("Year built", str(profile.build_year or "-")),
        pair("Age", "-" if age is None else f"{age} year{'' if age == 1 else 's'}"),
        pair("Condition", CONDITIONS.get(profile.condition, "-")),
        pair("Energy class", energy),
        muted("Address"),
        ft.Text(place or "-"),
        pair("Municipality", profile.municipality or "-"),
        pair("District", profile.district or "-"),
    ]
    if profile.appraisal_value:
        when = f" ({day(profile.appraisal_date)})" if profile.appraisal_date else ""
        rows.append(pair("Last appraisal", money(profile.appraisal_value) + when))
    notice = certificate_notice(profile)
    if notice:
        rows.append(notice)
    if place:
        query = urlencode({"query": f"{place}, {profile.municipality}".strip(", ")})
        rows.append(secondary_button(
            "Show on map", None, ft.Icons.MAP_OUTLINED,
            url=f"https://www.openstreetmap.org/search?{query}",
        ))
    rows.append(
        secondary_button("Edit details", lambda e: edit_profile(app), ft.Icons.EDIT_OUTLINED)
    )
    return card(*rows)


def add_payment(app) -> None:
    house_id = app.house.id
    amount = ft.TextField(label="Amount", autofocus=True, **_MONEY)
    what = ft.TextField(label="What for (optional)", max_length=200)
    when = ft.TextField(label="Date", value=date.today().isoformat())

    def submit():
        value, paid_on = _number(amount, required=True), _date(when)
        if value is None or paid_on is None:
            return False
        app.repo.add_payment(house_id, Payment(None, paid_on, what.value.strip(), value))
        return True

    _form(app, "Add payment", [amount, what, when], submit)


def add_comparable(app) -> None:
    house_id = app.house.id
    what = ft.TextField(label="Which house", autofocus=True, max_length=200)
    price = ft.TextField(label="Price", **_MONEY)
    area = ft.TextField(label="Area in m²", keyboard_type=DECIMAL_KEYBOARD)
    sold = ft.Checkbox(label="It was sold at this price", value=False)
    link = ft.TextField(label="Link (optional)")

    def submit():
        cost, size = _number(price, required=True), _number(area, required=True)
        what.error = None if what.value.strip() else "Enter a description."
        if cost is None or size is None or what.error:
            return False
        app.repo.add_comparable(
            house_id,
            Comparable(None, what.value.strip(), cost, size, bool(sold.value), date.today(),
                       link.value.strip()),
        )
        return True

    _form(app, "Add comparable house", [what, price, area, sold, link], submit)


def _removable(app, text: str, detail: str, remove, restore=None) -> ft.Control:
    def delete(e):
        def act():
            remove()
            app.render()

            def undo():
                restore()
                app.render()

            app.notify(f"{text} deleted.", undo if restore else None)

        app.attempt(act)

    return ft.Row(
        controls=[
            ft.Column(expand=True, spacing=0, controls=[ft.Text(text), muted(detail)]),
            ft.IconButton(
                ft.Icons.DELETE_OUTLINE, tooltip=f"Delete {text}", width=TOUCH, height=TOUCH,
                on_click=delete,
            ),
        ]
    )


def _paid_bar(price: Decimal, paid: Decimal) -> list[ft.Control]:
    if not price:
        return []
    return [ft.ProgressBar(value=float(min(paid / price, 1)), bar_height=8, border_radius=4)]


def purchase_card(app, works: Decimal) -> ft.Control:
    """The overview's widget: paid, still to pay, value and profit."""
    found = app.repo.property(app.house.id)
    result = found.valuation(works)
    price = found.finance.purchase_price
    return card(
        heading("Purchase and value"),
        *_paid_bar(price, result.paid),
        pair("Paid", money(result.paid)),
        pair("Still to pay", money(result.remaining) if price else "Set the price"),
        pair("Estimated value", _or_unknown(result.value)),
        pair("Estimated profit", _or_unknown(result.profit)),
        pair("Fixed costs per month", money(found.monthly_costs())),
        *filter(None, [certificate_notice(found.profile)]),
        secondary_button("See property", lambda e: app.go(3), ft.Icons.REAL_ESTATE_AGENT_OUTLINED),
    )


def property_view(app) -> list[ft.Control]:
    repo, house_id = app.repo, app.house.id
    found = repo.property(house_id)
    finance = found.finance
    works = repo.summary(house_id).house.spent.total
    result = found.valuation(works)

    purchase = card(
        heading("Purchase"),
        muted("Still to pay"),
        ft.Text(
            money(result.remaining) if finance.purchase_price else "Set the price",
            size=30, weight=ft.FontWeight.W_700,
        ),
        *_paid_bar(finance.purchase_price, result.paid),
        pair("Purchase price", money(finance.purchase_price) if finance.purchase_price else "-"),
        pair("Paid", money(result.paid)),
        *[
            _removable(
                app, money(p.amount), f"{day(p.paid_on)} {p.description}".strip(),
                lambda p=p: repo.delete_payment(house_id, p.id),
                lambda p=p: repo.add_payment(house_id, p),
            )
            for p in found.payments
        ],
        secondary_button("Add payment", lambda e: add_payment(app), ft.Icons.PAYMENTS_OUTLINED),
    )

    value = card(
        heading("Value and profit"),
        muted("Estimated value"),
        ft.Text(_or_unknown(result.value), size=30, weight=ft.FontWeight.W_700),
        muted(
            f"From {result.source}." if result.source
            else "Add the area and a comparable house, or your own estimate."
        ),
        pair("Change since purchase", _or_unknown(result.appreciation)),
        pair("Works spent", money(works)),
        pair("Total invested", money(result.invested)),
        pair("Agency fee", _or_unknown(result.sale_fee)),
        ft.Divider(height=1),
        pair("Estimated profit if sold", _or_unknown(result.profit)),
        muted("Before taxes on the sale (capital gains) and any loan costs."),
        secondary_button("Edit figures", lambda e: edit_figures(app), ft.Icons.EDIT_OUTLINED),
    )

    others = card(
        heading("Comparable houses"),
        *(
            [
                _removable(
                    app, c.description,
                    f"{'Sold' if c.sold else 'Asking'} {money(c.price)} · "
                    f"{c.area_m2:.0f} m² · {money((c.price / c.area_m2).quantize(Decimal('0.01')))}/m²",
                    lambda c=c: repo.delete_comparable(house_id, c.id),
                    lambda c=c: repo.add_comparable(house_id, c),
                )
                for c in found.comparables
            ]
            or [muted("Record houses nearby that were sold or are for sale.")]
        ),
        secondary_button("Add house", lambda e: add_comparable(app), ft.Icons.ADD_HOME_OUTLINED),
    )

    costs = card(
        heading("Fixed costs"),
        muted("Per month"),
        ft.Text(money(found.monthly_costs()), size=30, weight=ft.FontWeight.W_700),
        pair("Per year", money(found.yearly_costs())),
        *[
            _removable(
                app, COST_KINDS[c.kind],
                " · ".join(filter(None, [
                    f"{money(c.amount)} {FREQUENCIES[c.frequency][0].lower()}", c.note,
                ])),
                lambda c=c: repo.delete_cost(house_id, c.id),
                lambda c=c: repo.add_cost(house_id, c),
            )
            for c in found.costs
        ],
        secondary_button("Add cost", lambda e: add_cost(app), ft.Icons.ADD),
    )

    def open_row(document) -> list[ft.Control]:
        label = f"{DOCUMENT_KINDS.get(document.kind, 'Document')}: {document.name}"
        try:
            url = repo.document_url(house_id, document)
        except RepositoryError as error:
            return [status_line(ft.Icons.ERROR_OUTLINE, str(error), ft.Colors.ERROR)]

        def confirm(e):
            def delete(e):
                app.close_dialog()
                app.attempt(lambda: (repo.delete_document(house_id, document.id), app.render()))

            app.page.show_dialog(
                ft.AlertDialog(
                    title=ft.Text("Delete this document?"),
                    content=ft.Text(label),
                    actions=[
                        ft.TextButton("Cancel", height=TOUCH,
                                      on_click=lambda e: app.close_dialog()),
                        ft.FilledButton("Delete", height=TOUCH, on_click=delete),
                    ],
                )
            )

        buttons: list[ft.Control] = [
            ft.IconButton(ft.Icons.DELETE_OUTLINE, tooltip=f"Delete {label}", width=TOUCH,
                          height=TOUCH, on_click=confirm)
        ]
        if url:
            buttons.insert(0, ft.IconButton(ft.Icons.OPEN_IN_NEW, tooltip=f"Open {label}",
                                            width=TOUCH, height=TOUCH, url=url))
        return [ft.Row(spacing=S, controls=[ft.Text(label, expand=True), *buttons])]

    def choose(e):
        app.document_kind = e.control.value

    documents = card(
        heading("Documents"),
        *(
            [row for d in found.documents for row in open_row(d)]
            or [muted("Keep the purchase contract, deed and floor plan here.")]
        ),
        ft.Dropdown(
            label="Type of document",
            value=app.document_kind,
            options=[ft.DropdownOption(key=k, text=t) for k, t in DOCUMENT_KINDS.items()],
            on_select=choose,
        ),
        ft.OutlinedButton(
            "Upload PDF or photo", icon=ft.Icons.UPLOAD_FILE, height=TOUCH,
            action=ft.PickFiles(
                app.picker,
                file_type=ft.FilePickerFileType.CUSTOM,
                allowed_extensions=ALLOWED_EXTENSIONS,
                with_data=True,
            ),
        ),
    )
    about = _profile_card(app, found.profile)
    return [title("Property"), grid([about, purchase, value, costs, others, documents])]
