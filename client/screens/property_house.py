"""The House section of the property screen: purchase, value, comparables, costs, papers."""

from decimal import Decimal

import flet as ft

from attachment import ALLOWED_EXTENSIONS
from data.models import COST_KINDS, DOCUMENT_KINDS, FREQUENCIES
from data.repository import RepositoryError
from i18n import tr
from logic.formatting import day, money
from logic.search import is_similar
from screens import chart_kit as kit
from screens.common import (
    M, S, TOUCH, card, grid, heading, muted, pair, secondary_button, status_line,
)
from screens.house_map import map_card
from screens.property_cards import (
    _comparable_links, _or_unknown, _paid_bar, _profile_card, _removable, _search_card,
)
from screens.property_forms import add_comparable, add_cost, add_payment, edit_figures, edit_profile


def _purchase_card(app, found, result) -> ft.Control:
    repo, house_id, finance = app.repo, app.house.id, found.finance
    return card(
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


def _value_card(app, result, works) -> ft.Control:
    return card(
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


def _comparables_card(app, found, result) -> ft.Control:
    repo, house_id, finance = app.repo, app.house.id, found.finance
    return card(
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


def _costs_card(app, found) -> ft.Control:
    repo, house_id = app.repo, app.house.id
    return card(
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


def _documents_card(app, found) -> ft.Control:
    repo, house_id = app.repo, app.house.id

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


    return card(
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


def house_section(app, found, works) -> list[ft.Control]:
    finance = found.finance
    result = found.valuation(works)
    purchase = _purchase_card(app, found, result)
    value = _value_card(app, result, works)
    others = _comparables_card(app, found, result)
    costs = _costs_card(app, found)
    documents = _documents_card(app, found)
    about = _profile_card(app, found.profile)
    similar = _search_card(found.profile, result.value)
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
    return [ft.Column(tight=True, spacing=M,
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
