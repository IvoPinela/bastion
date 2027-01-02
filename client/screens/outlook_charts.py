"""Outlook pictures: value and debt over 30 years, the bank loan and Euribor scenarios."""

from datetime import date
from decimal import Decimal

import flet as ft

from i18n import tr
from logic.formatting import figure, money
from logic.invest import Rental
from logic.loan import VARIABLE, add_months, plan
from logic.stress import HORIZON, STEPS, balances_of, stress, timeline
from screens import chart_kit as kit
from screens.common import M, S, card, muted, pair

SCENARIOS = (("low", "Cautious"), ("base", "Middle"), ("high", "Optimistic"))
# Key, label, colour, dash, legend mark.
LINES = (
    ("value", "Value", ft.Colors.ON_SURFACE_VARIANT, [2, 4], "┈"),
    ("yours", "Yours", ft.Colors.PRIMARY, None, "━"),
    ("debt", "Owed to the bank", ft.Colors.ERROR, [10, 5], "╍"),
)


def _update(control: ft.Control) -> None:
    try:
        control.update()
    except RuntimeError:  # not on a page
        pass


def _rate(rental, key: str) -> Decimal:
    name = f"appreciation_{key}"
    return getattr(rental, name) if rental else getattr(Rental, name)


def _signed(value: Decimal) -> str:
    return ("+" if value > 0 else "") + money(value)


def growth_card(app, found) -> ft.Control:
    repo, house_id = app.repo, app.house.id
    value = found.valuation(repo.summary(house_id).house.spent.total).value
    rows: list[ft.Control] = kit.question(
        tr("How much of the house will be mine?"), tr("What is yours over time"))
    if not value:
        rows.append(muted(tr("Add the area and a price per m², or your own estimate.")))
        return card(*rows)
    rental = repo.invest(house_id)
    balances = balances_of(repo.loan(house_id))
    note = muted("")
    holder = ft.Column(tight=True, spacing=S,
                       horizontal_alignment=ft.CrossAxisAlignment.STRETCH)

    def said(year, values):
        worth, _, debt = values
        yours = values[1]
        return tr("{0}: the house is worth {1}, you owe {2}, so {3} is yours.",
                  date.today().year + year, money(worth), money(debt), money(yours))

    def remember(year):
        app.outlook_year = year

    def scenario(key: str) -> None:
        app.outlook_scenario = key
        rate = _rate(rental, key)
        data = timeline(value, rate, balances)
        note.value = tr("Prices grow {0}% a year. An assumption, not a forecast.", f"{figure(rate)}")
        if key != "low":
            note.value += " " + tr("Over many years a high rate gives unlikely values.")
        holder.controls = kit.line_chart(
            [(tr(name), [(y.number, getattr(y, field)) for y in data], colour, dash, mark)
             for field, name, colour, dash, mark in LINES],
            tr("Chart of value, debt and what is yours over 30 years"),
            selected=getattr(app, "outlook_year", 10), on_pick=remember, sentence=said,
        )

    def picked(e):
        scenario(next(iter(e.control.selected)))
        for control in (holder, note):
            _update(control)

    selected = getattr(app, "outlook_scenario", "low")
    scenario(selected)
    return card(
        *kit.question(tr("How much of the house will be mine?"), tr("What is yours over time")),
        ft.SegmentedButton(
            selected=[selected], show_selected_icon=False, on_change=picked,
            segments=[ft.Segment(value=k, label=ft.Text(tr(name), size=12))
                      for k, name in SCENARIOS],
        ),
        note,
        holder,
    )


def bank_card(app) -> ft.Control:
    loan = app.repo.loan(app.house.id)
    rows: list[ft.Control] = kit.question(
        tr("What do I owe the bank?"), tr("Your loan at the bank"))
    if not loan or not loan.capital:
        rows.append(muted(tr("Paid off.") if loan else
                          tr("Add the loan in the Loan section to see it here.")))
        return card(*rows)
    found = plan(loan.capital, loan.annual_rate, loan.months)
    month, year = add_months(date.today(), found.months)
    rows += [
        kit.answer(tr("You owe {0} and pay {1} a month until {2}.", money(loan.capital),
                      money(found.instalment + loan.insurance), f"{month:02d}/{year}")),
        pair(tr("Capital still owed"), money(loan.capital)),
        pair("TAN", f"{figure(loan.annual_rate)}%"),
    ]
    if loan.rate_type == VARIABLE:
        rows += [pair("Euribor", f"{figure(loan.rate)}%"), pair("Spread", f"{figure(loan.spread)}%")]
        rows.append(muted(tr("TAN is the yearly interest you pay: the Euribor (a market rate "
                             "that changes) plus the spread (the bank's margin).")))
    else:
        rows.append(muted(tr("Fixed rate")))
    rows.append(pair(tr("Instalment"), money(found.instalment)))
    if loan.insurance:
        rows += [
            pair(tr("Insurance a month"), money(loan.insurance)),
            pair(tr("Total a month"), money(found.instalment + loan.insurance)),
        ]
    rows += [
        pair(tr("Months left"), str(found.months)),
        pair(tr("Last instalment"), f"{month:02d}/{year}"),
        pair(tr("Interest still to pay"), money(found.interest)),
        muted(tr("From what you typed. Bastion never connects to the bank.")),
    ]
    return card(*rows)


def euribor_card(app) -> ft.Control:
    loan = app.repo.loan(app.house.id)
    rows: list[ft.Control] = kit.question(
        tr("If the Euribor changes, how much will I pay?"), tr("What if the Euribor changes"))
    if not loan or not loan.capital:
        rows.append(muted(tr("Needs a loan with capital still owed.")))
        return card(*rows)
    if loan.rate_type != VARIABLE:
        rows.append(muted(tr("Your rate is fixed: the Euribor does not change the instalment "
                             "while it stays fixed.")))
        return card(*rows)

    def at(delta: Decimal):
        return stress(loan.capital, loan.rate, loan.spread, loan.months, delta)

    result = ft.Column(tight=True, spacing=S,
                       horizontal_alignment=ft.CrossAxisAlignment.STRETCH)

    def show(delta: Decimal) -> None:
        found = at(delta)
        if found.month_difference > 0 and delta == 1:
            words = tr("If the Euribor rises 1 point, you pay {0} more a month.",
                       money(found.month_difference))
        elif found.month_difference > 0:
            words = tr("If the Euribor rises {0} points, you pay {1} more a month.",
                       f"{figure(delta)}", money(found.month_difference))
        elif found.month_difference < 0:
            words = tr("If the Euribor falls {0} points, you pay {1} less a month.",
                       f"{figure(-delta)}", money(-found.month_difference))
        else:
            words = tr("With the Euribor as it is, you pay {0} a month.", money(found.instalment))
        result.controls = [
            kit.answer(words),
            pair(tr("Euribor change, points"), f"{figure(delta, '+g')}"),
            pair("TAN", f"{figure(found.annual_rate)}%"),
            ft.Text(money(found.instalment), size=28, weight=ft.FontWeight.W_700),
            pair(tr("Difference a month"), _signed(found.month_difference)),
            pair(tr("Difference a year"), _signed(found.year_difference)),
        ]

    def moved(e):
        app.outlook_delta = Decimal(round(e.control.value * 4)) / 4
        show(app.outlook_delta)
        _update(result)

    delta = getattr(app, "outlook_delta", Decimal("1"))
    show(delta)
    steps = [at(step) for step in STEPS]
    top = max(s.instalment for s in steps) or Decimal("1")
    rows += [
        muted(tr("Move to try a rise or a fall. These are scenarios, not a forecast.")),
        muted(tr("1 point means, for example, going from 2% to 3%.")),
        ft.Slider(min=-2, max=4, divisions=24, value=float(delta), on_change=moved),
        result,
        ft.Container(height=M),
    ]
    for s in steps:
        rows += [
            pair(tr("Today") if not s.delta else f"Euribor {figure(s.delta, '+g')}", money(s.instalment)),
            ft.ProgressBar(
                value=float(s.instalment / top), height=10, border_radius=4,
                color=ft.Colors.PRIMARY if s.delta <= 0 else ft.Colors.ERROR),
        ]
    rows.append(muted(tr("The bank applies a new Euribor only at the next review of the loan.")))
    return card(*rows)
