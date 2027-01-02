"""Value over time, renting and selling of the selected house (Portugal only).

Charts are Flet canvas shapes (``invest_charts``), the cards are in ``invest_cards``
and the figures are typed in the dialog of ``invest_form``.
"""

from datetime import date
from decimal import Decimal

import flet as ft

from i18n import tr
from logic.formatting import money
from logic.invest import (
    Rental, choose, history, projection, rental_years, sale_costs,
)
from logic.loan import instalment
from screens import chart_kit as kit
from screens.common import M, card, grid, heading, muted, pair, secondary_button, title
from screens.invest_cards import (
    _cash_card, _choice_card, _donut_card, _rules_card, _value_card, _years_cards,
)
from screens.invest_charts import bar_shapes, donut_shapes, line_chart_shapes
from screens.invest_form import edit_rental

__all__ = ["bar_shapes", "donut_shapes", "invest_view", "line_chart_shapes", "seed_invest"]


def seed_invest(repo, house_id) -> None:
    """Invented figures for the demo."""
    repo.save_invest(house_id, Rental(
        purchase_date=date(2021, 6, 1), rent=Decimal("750.00"), empty_months=Decimal("1"),
        condominium=Decimal("35.00"), imi=Decimal("240.00"), insurance=Decimal("180.00"),
        maintenance=Decimal("400.00"),
    ))


def _suggested(found) -> Rental:
    """Start from the fixed costs and payments already on the Property screen."""
    def yearly(kind):
        return sum((c.yearly for c in found.costs if c.kind == kind), Decimal("0.00"))

    return Rental(
        purchase_date=min((p.paid_on for p in found.payments), default=None),
        condominium=(yearly("condominium") / 12).quantize(Decimal("0.01")),
        imi=yearly("property_tax"),
        insurance=yearly("home_insurance"),
    )


def invest_view(app) -> list[ft.Control]:
    repo, house_id = app.repo, app.house.id
    found = repo.property(house_id)
    finance = found.finance
    rental = repo.invest(house_id) or _suggested(found)
    works = repo.summary(house_id).house.spent.total
    head = [
        title(tr("Value and renting")),
        muted(tr("For homes in Portugal only. Estimates, not tax or investment advice.")),
    ]
    edit = secondary_button(tr("Add the figures"), lambda e: edit_rental(app, rental),
                            ft.Icons.EDIT_OUTLINED)
    price = finance.purchase_price
    if not price or not rental.purchase_date:
        return [*head, grid([card(
            heading(tr("Start here")),
            muted(tr("Add the price paid and the purchase date to see the value over time.")),
            edit,
        ), _rules_card()])]

    valuation = found.valuation(works)
    past = history(price, rental.purchase_date, date.today(), valuation.value)
    value_now = past[-1][1]
    paths = [projection(value_now, r, rental.years) for r in (
        rental.appreciation_low, rental.appreciation_base, rental.appreciation_high)]
    worth = _value_card(app, rental, price, value_now, valuation.value, past, paths)
    def stack(*controls) -> ft.Column:
        return ft.Column(tight=True, spacing=M, controls=list(controls),
                         horizontal_alignment=ft.CrossAxisAlignment.STRETCH)

    def figures(e):
        edit_rental(app, rental)

    terms = kit.words(app, "rent_words", [
        (tr("Cash flow"), tr("What is left each month after costs, tax and the loan.")),
        (tr("Yield"), tr("What the rent gives each year, as a share of the value of the house.")),
        ("IMI", tr("The yearly property tax paid to the municipality.")),
        ("IRS", tr("Income tax, also charged on rent and on the gain of a sale.")),
    ])
    rules = kit.fold(app, "rent_rules", tr("Tax rules used"), [_rules_card()])
    if not rental.rent:
        first_answer = kit.summary(
            tr("Estimated value today"), money(value_now),
            tr("Add the monthly rent to know if renting is worth it."),
            action=(tr("Add the rent"), figures))
        waiting = card(
            heading(tr("If you rent it out")),
            muted(tr("Add the monthly rent to see cash flow, yields and renting against "
                     "selling.")),
            secondary_button(tr("Add the figures"), figures, ft.Icons.ADD),
        )
        return [*head, stack(first_answer, waiting,
                             kit.fold(app, "rent_value", tr("Value over time"), [worth]),
                             rules, terms)]

    loan = repo.loan(house_id)
    capital = loan.capital if loan else Decimal("0.00")
    monthly_loan = Decimal("0.00")
    if capital:
        monthly_loan = instalment(capital, loan.annual_rate, loan.months) + loan.insurance
    years = rental_years(rental, loan)
    first = years[0].flows
    extra = (finance.sale_fee_rate, price, finance.purchase_costs, works)
    choices = [choose(rental, years, path, capital, *extra) for path in paths]
    fee, tax = sale_costs(value_now, *extra, rental.sale_tax_rate)
    monthly = (first.cash / 12).quantize(Decimal("0.01"))
    ahead = choices[1][-1].difference
    top = kit.summary(
        tr("Left over each month if you rent"), money(monthly),
        tr("In the middle scenario, renting ends {0} ahead of selling now after {1} years.",
           money(ahead), rental.years) if ahead > 0 else
        tr("In the middle scenario, selling now ends {0} ahead of renting after {1} years.",
           money(-ahead), rental.years),
        [pair(tr("Monthly rent"), money(rental.rent)),
         pair(tr("Estimated value today"), money(value_now))],
        (tr("Change my figures"), figures))
    return [*head, stack(
        top,
        kit.fold(app, "rent_month", tr("Month by month"),
                 [grid([_cash_card(app, rental, first, monthly_loan, value_now,
                                   valuation.invested), _donut_card(first)])],
                 tr("Rent, costs, tax and loan.")),
        kit.fold(app, "rent_choice", tr("Rent or sell?"),
                 [_choice_card(rental, choices, fee, tax, capital, value_now)]),
        kit.fold(app, "rent_years", tr("Year by year"), [grid(_years_cards(years))]),
        kit.fold(app, "rent_value", tr("Value over time"), [worth]),
        rules, terms,
    )]
