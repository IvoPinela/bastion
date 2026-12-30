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
from logic.search import is_similar, map_url, price_range, searches
from screens import chart_kit as kit
from screens.house_map import map_card
from screens.invest import invest_view
from screens.loan import loan_view
from screens.outlook import outlook_view
from screens.tenants import tenants_view
from screens.common import (
    DECIMAL_KEYBOARD, M, S, TOUCH, card, grid, heading, muted, pair, secondary_button,
    status_line, title,
)
from i18n import tr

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
        value = date.fromisoformat(field.value.strip())
    except ValueError:
        field.error = tr("Use year-month-day, for example 2026-12-31.")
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
        label=tr("Appraisal date (year-month-day)"),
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

    def submit():
        value = _number(amount, required=True)
        if value is None:
            return False
        app.repo.add_cost(
            house_id, FixedCost(None, kind.value, value, how_often.value, note.value.strip())
        )
        return True

    _form(app, tr("Add fixed cost"), [kind, amount, how_often, note], submit)


def certificate_notice(profile) -> ft.Control | None:
    """A warning when the energy certificate has run out or runs out this year or next."""
    until = profile.certificate_until()
    if until is None or until > date.today().year + 1:
        return None
    text = (
        tr("Energy certificate expired in {0}", until) if until < date.today().year
        else tr("Energy certificate expires in {0}", until)
    )
    return status_line(ft.Icons.WARNING_AMBER, text, ft.Colors.ERROR)


def _profile_card(app, profile) -> ft.Control:
    kind = " ".join(
        filter(None, [tr(PROPERTY_TYPES.get(profile.property_type, "")), profile.typology])
    )
    age = profile.age(date.today())
    place = ", ".join(filter(None, [
        profile.address,
        " ".join(filter(None, [profile.postal_code, profile.city])),
    ]))
    energy = profile.energy_class or "-"
    if profile.certificate_until():
        energy += tr(' (valid until {0})', profile.certificate_until())
    rows: list[ft.Control] = [
        heading(tr("About the house")),
        pair(tr("Type"), kind or "-"),
        pair(tr("Year built"), str(profile.build_year or "-")),
        pair(tr("Age"), "-" if age is None else tr("1 year") if age == 1 else tr("{0} years", age)),
        pair(tr("Condition"), tr(CONDITIONS.get(profile.condition, "-"))),
        pair(tr("Energy class"), energy),
        muted(tr("Address")),
        ft.Text(place or "-"),
        pair(tr("Municipality"), profile.municipality or "-"),
        pair(tr("District"), profile.district or "-"),
    ]
    if profile.appraisal_value:
        when = f" ({day(profile.appraisal_date)})" if profile.appraisal_date else ""
        rows.append(pair(tr("Last appraisal"), money(profile.appraisal_value) + when))
    notice = certificate_notice(profile)
    if notice:
        rows.append(notice)
    if place:
        query = urlencode({"query": f"{place}, {profile.municipality}".strip(", ")})
        rows.append(secondary_button(
            tr("Show on map"), None, ft.Icons.MAP_OUTLINED,
            url=f"https://www.openstreetmap.org/search?{query}",
        ))
    rows.append(
        secondary_button(tr("Edit details"), lambda e: edit_profile(app), ft.Icons.EDIT_OUTLINED)
    )
    return card(*rows)


def add_payment(app) -> None:
    house_id = app.house.id
    amount = ft.TextField(label=tr("Amount"), autofocus=True, **_MONEY)
    what = ft.TextField(label=tr("What for (optional)"), max_length=200)
    when = ft.TextField(label=tr("Date"), value=date.today().isoformat())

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


def _removable(app, text: str, detail: str, remove, restore=None, extra=()) -> ft.Control:
    def delete(e):
        def act():
            remove()
            app.render()

            def undo():
                restore()
                app.render()

            app.notify(tr('{0} deleted.', text), undo if restore else None)

        app.attempt(act)

    return ft.Row(
        controls=[
            ft.Column(expand=True, spacing=0, controls=[ft.Text(text), muted(detail)]),
            *extra,
            ft.IconButton(
                ft.Icons.DELETE_OUTLINE, tooltip=tr('Delete {0}', text), width=TOUCH, height=TOUCH,
                on_click=delete,
            ),
        ]
    )


def _paid_bar(price: Decimal, paid: Decimal) -> list[ft.Control]:
    if not price:
        return []
    return [ft.ProgressBar(value=float(min(paid / price, 1)), bar_height=8, border_radius=4)]


def _comparable_links(c) -> list[ft.Control]:
    buttons = []
    if c.location:
        buttons.append(ft.IconButton(
            ft.Icons.MAP_OUTLINED, tooltip=tr('Show {0} on map', c.description),
            width=TOUCH, height=TOUCH, url=map_url(c.location),
        ))
    if c.link.startswith("https://"):
        buttons.append(ft.IconButton(
            ft.Icons.OPEN_IN_NEW, tooltip=tr('Open {0}', c.description),
            width=TOUCH, height=TOUCH, url=c.link,
        ))
    return buttons


def _search_card(profile, value: Decimal | None) -> ft.Control:
    place = profile.municipality or profile.city
    links = searches(profile.property_type, profile.typology, place)
    rows: list[ft.Control] = [heading(tr("Similar houses for sale"))]
    if value:
        low, high = price_range(value)
        rows.append(pair(tr("Price range to look for"), f"{money(low)} - {money(high)}"))
    if not links:
        rows.append(muted(tr("Add the town or municipality in the house details first.")))
    else:
        rows.append(muted(tr("Opens a search in your browser. Add the ones you find above.")))
        rows.append(ft.Row(
            wrap=True, spacing=S, run_spacing=S,
            controls=[secondary_button(label, None, url=url) for label, url in links],
        ))
    return card(*rows)


def purchase_card(app, works: Decimal) -> ft.Control:
    """The overview's widget: paid, still to pay, value and profit."""
    found = app.repo.property(app.house.id)
    result = found.valuation(works)
    price = found.finance.purchase_price
    return card(
        heading(tr("Purchase and value")),
        *_paid_bar(price, result.paid),
        pair(tr("Paid"), money(result.paid)),
        pair(tr("Still to pay"), money(result.remaining) if price else tr("Set the price")),
        pair(tr("Estimated value"), _or_unknown(result.value)),
        pair(tr("Estimated profit"), _or_unknown(result.profit)),
        pair(tr("Fixed costs per month"), money(found.monthly_costs())),
        *filter(None, [certificate_notice(found.profile)]),
        secondary_button(tr("See property"), lambda e: app.go(3), ft.Icons.REAL_ESTATE_AGENT_OUTLINED),
    )


def property_view(app) -> list[ft.Control]:
    repo, house_id = app.repo, app.house.id
    found = repo.property(house_id)
    finance = found.finance
    works = repo.summary(house_id).house.spent.total
    result = found.valuation(works)

    purchase = card(
        heading(tr("Purchase")),
        muted(tr("Still to pay")),
        ft.Text(
            money(result.remaining) if finance.purchase_price else tr("Set the price"),
            size=30, weight=ft.FontWeight.W_700,
        ),
        *_paid_bar(finance.purchase_price, result.paid),
        pair(tr("Purchase price"), money(finance.purchase_price) if finance.purchase_price else "-"),
        pair(tr("Paid"), money(result.paid)),
        *[
            _removable(
                app, money(p.amount), f"{day(p.paid_on)} {p.description}".strip(),
                lambda p=p: repo.delete_payment(house_id, p.id),
                lambda p=p: repo.add_payment(house_id, p),
            )
            for p in found.payments
        ],
        secondary_button(tr("Add payment"), lambda e: add_payment(app), ft.Icons.PAYMENTS_OUTLINED),
    )

    value = card(
        heading(tr("Value and profit")),
        muted(tr("Estimated value")),
        ft.Text(_or_unknown(result.value), size=30, weight=ft.FontWeight.W_700),
        muted(
            tr("From {0}.", tr(result.source)) if result.source
            else tr("Add the area and a comparable house, or your own estimate.")
        ),
        pair(tr("Change since purchase"), _or_unknown(result.appreciation)),
        pair(tr("Works spent"), money(works)),
        pair(tr("Total invested"), money(result.invested)),
        pair(tr("Agency fee"), _or_unknown(result.sale_fee)),
        ft.Divider(height=1),
        pair(tr("Estimated profit if sold"), _or_unknown(result.profit)),
        muted(tr("Before taxes on the sale (capital gains) and any loan costs.")),
        secondary_button(tr("Edit figures"), lambda e: edit_figures(app), ft.Icons.EDIT_OUTLINED),
    )

    others = card(
        heading(tr("Comparable houses")),
        *(
            [
                _removable(
                    app, c.description,
                    (tr("Similar · ") if is_similar(c.price, c.area_m2, result.value,
                                               finance.area_m2) else "")
                    + f"{tr('Sold') if c.sold else tr('Asking')} {money(c.price)} · "
                    f"{c.area_m2:.0f} m² · {money((c.price / c.area_m2).quantize(Decimal('0.01')))}/m²",
                    lambda c=c: repo.delete_comparable(house_id, c.id),
                    lambda c=c: repo.add_comparable(house_id, c),
                    extra=_comparable_links(c),
                )
                for c in found.comparables
            ]
            or [muted(tr("Record houses nearby that were sold or are for sale."))]
        ),
        secondary_button(tr("Add house"), lambda e: add_comparable(app), ft.Icons.ADD_HOME_OUTLINED),
    )

    costs = card(
        heading(tr("Fixed costs")),
        muted(tr("Per month")),
        ft.Text(money(found.monthly_costs()), size=30, weight=ft.FontWeight.W_700),
        pair(tr("Per year"), money(found.yearly_costs())),
        *[
            _removable(
                app, tr(COST_KINDS[c.kind]),
                " · ".join(filter(None, [
                    f"{money(c.amount)} {tr(FREQUENCIES[c.frequency][0]).lower()}", c.note,
                ])),
                lambda c=c: repo.delete_cost(house_id, c.id),
                lambda c=c: repo.add_cost(house_id, c),
            )
            for c in found.costs
        ],
        secondary_button(tr("Add cost"), lambda e: add_cost(app), ft.Icons.ADD),
    )

    def open_row(document) -> list[ft.Control]:
        label = f"{tr(DOCUMENT_KINDS.get(document.kind, 'Document'))}: {document.name}"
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
                    title=ft.Text(tr("Delete this document?")),
                    content=ft.Text(label),
                    actions=[
                        ft.TextButton(tr("Cancel"), height=TOUCH,
                                      on_click=lambda e: app.close_dialog()),
                        ft.FilledButton(tr("Delete"), height=TOUCH, on_click=delete),
                    ],
                )
            )

        buttons: list[ft.Control] = [
            ft.IconButton(ft.Icons.DELETE_OUTLINE, tooltip=tr('Delete {0}', label), width=TOUCH,
                          height=TOUCH, on_click=confirm)
        ]
        if url:
            buttons.insert(0, ft.IconButton(ft.Icons.OPEN_IN_NEW, tooltip=tr('Open {0}', label),
                                            width=TOUCH, height=TOUCH, url=url))
        return [ft.Row(spacing=S, controls=[ft.Text(label, expand=True), *buttons])]

    def choose(e):
        app.document_kind = e.control.value

    documents = card(
        heading(tr("Documents")),
        *(
            [row for d in found.documents for row in open_row(d)]
            or [muted(tr("Keep the purchase contract, deed and floor plan here."))]
        ),
        ft.Dropdown(
            label=tr("Type of document"),
            value=app.document_kind,
            options=[ft.DropdownOption(key=k, text=tr(t)) for k, t in DOCUMENT_KINDS.items()],
            on_select=choose,
        ),
        ft.OutlinedButton(
            tr("Upload PDF or photo"), icon=ft.Icons.UPLOAD_FILE, height=TOUCH,
            action=ft.PickFiles(
                app.picker,
                file_type=ft.FilePickerFileType.CUSTOM,
                allowed_extensions=ALLOWED_EXTENSIONS,
                with_data=True,
            ),
        ),
    )
    about = _profile_card(app, found.profile)
    similar = _search_card(found.profile, result.value)
    section = getattr(app, "property_section", "house")

    def choose(e):
        app.property_section = next(iter(e.control.selected))  # a set or a list
        app.render()

    switch = ft.SegmentedButton(
        selected=[section], show_selected_icon=False, on_change=choose,
        segments=[
            ft.Segment(value="house", label=ft.Text(tr("House"))),
            ft.Segment(value="loan", label=ft.Text(tr("Loan"))),
            ft.Segment(value="value", label=ft.Text(tr("Renting"))),
            ft.Segment(value="outlook", label=ft.Text(tr("Outlook"))),
        ],
    )
    if section == "loan":
        body = loan_view(app)
    elif section == "value":
        part = getattr(app, "rent_part", "figures")

        def pick(e):
            app.rent_part = next(iter(e.control.selected))
            app.render()

        chooser = ft.SegmentedButton(
            selected=[part], show_selected_icon=False, on_change=pick,
            segments=[ft.Segment(value="figures", label=ft.Text(tr("Figures"))),
                      ft.Segment(value="tenants", label=ft.Text(tr("Tenants")))],
        )
        body = [chooser, *(tenants_view(app) if part == "tenants" else invest_view(app))]
    elif section == "outlook":
        body = outlook_view(app)
    else:
        price = finance.purchase_price
        if not price:
            next_step = (tr("Set the price paid"), lambda e: edit_figures(app))
            says = tr("Start with the price you paid. Then add the area of the house.")
        elif result.value is None:
            next_step = (tr("Add the area or a value"), lambda e: edit_figures(app))
            says = tr("With the area and a comparable house, Bastion estimates the value.")
        elif not found.profile.property_type:
            next_step = (tr("Describe the house"), lambda e: edit_profile(app))
            says = tr("Say if it is an apartment or a house, and where it is.")
        else:
            next_step = (tr("Add payment"), lambda e: add_payment(app))
            says = (tr("It is worth about {0} more than you put in.",
                       money(result.value - result.invested))
                    if result.value >= result.invested else
                    tr("You put in about {0} more than it is worth today.",
                       money(result.invested - result.value)))
        top = kit.summary(
            tr("Estimated value"), _or_unknown(result.value), says,
            [pair(tr("Still to pay"), money(result.remaining) if price else "-"),
             pair(tr("Fixed costs per month"), money(found.monthly_costs()))],
            next_step)
        body = [ft.Column(tight=True, spacing=M,
                          horizontal_alignment=ft.CrossAxisAlignment.STRETCH, controls=[
            top,
            kit.fold(app, "house_about", tr("The house"),
                     [map_card(app, found), grid([about, documents])],
                     tr("Where it is, what it is like and its papers.")),
            kit.fold(app, "house_money", tr("Money: purchase and costs"),
                     [grid([purchase, value, costs])],
                     tr("What you paid, what it is worth, what it costs.")),
            kit.fold(app, "house_market", tr("Compare with other houses"),
                     [grid([others, similar])]),
            kit.words(app, "house_words", [
                (tr("Appraisal"), tr("The value given by an expert, usually for the bank.")),
                (tr("Comparable house"),
                 tr("A similar house nearby that was sold or is for sale.")),
                (tr("Energy class"), tr("From A+ (spends little) to F (spends a lot).")),
                (tr("Fixed costs"), tr("What you pay every month or year just for having it.")),
            ]),
        ])]
    return [title(tr("Property")), switch, *body]
