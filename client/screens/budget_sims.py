"""Simulations: a goal, the Euribor, early repayment, a lodger and money growing."""

from datetime import date

import flet as ft

from i18n import tr
from logic import budget as b
from logic import wealth as w
from logic.formatting import money
from logic.loan import parse_rate
from screens.budget_common import ZERO, _field, _number, _whole, housing
from screens.common import S, card, heading, muted, secondary_button


def _simulation(title_text: str, help_text: str, fields: list, run) -> ft.Card:
    """``run`` returns the lines of the answer, or None when a figure is wrong."""
    answer = ft.Column(tight=True, spacing=S,
                       horizontal_alignment=ft.CrossAxisAlignment.STRETCH)

    def calculate(e):
        lines = run()
        answer.controls = [ft.Text(line) for line in lines or ()]
        for control in (*fields, answer):
            try:
                control.update()
            except RuntimeError:  # not on a page
                pass

    return card(heading(title_text), muted(help_text), *fields,
                secondary_button(tr("Calculate"), calculate, ft.Icons.CALCULATE_OUTLINED),
                answer)


def _sims(app, budget: b.Budget) -> list[ft.Control]:
    home = housing(app)
    spare = b.average_left(budget, home)
    loan = app.repo.loan(app.house.id)
    loan = loan if loan and loan.capital else None
    today = date.today()

    goal, saved = _field(tr("Goal, €")), _field(tr("Already saved, €"),
                                               b.balance_of(budget, "savings"))
    monthly = _field(tr("Saved each month, €"),
                     max(b.propose_split(b.month_plan(budget, home, 0),
                                         budget.save_rate).savings, ZERO))

    def run_goal():
        values = [_number(f) for f in (goal, saved, monthly)]
        if any(v is None or v < 0 for v in values):
            return None
        months = b.months_to_goal(*values)
        if months is None:
            return [tr("With nothing saved each month the goal is not reached.")]
        return [tr("You reach it in {0} months.", months)]

    cards = [_simulation(tr("Time to reach a goal"), tr("For a trip, works or a car."),
                         [goal, saved, monthly], run_goal)]

    points = _field(tr("Euribor rise, points"), "1")

    def run_euribor():
        value = _number(points, parse_rate)
        if value is None or not 0 <= value <= 20:
            return None
        more = b.euribor_up(loan.capital, loan.annual_rate, loan.months, value)
        return [tr("The instalment rises {0} a month.", money(more)),
                tr("Left a month, on average: {0}.", money(spare - more))]

    rent = _field(tr("Rent for the room, € a month"))
    tax = _field(tr("Tax on the rent, %"), None,
                 tr("The rate you would pay. Empty shows the figure before tax."))
    extra = _field(tr("Extra costs a month, €"))

    def run_rent():
        values = [_number(rent), _number(tax, parse_rate), _number(extra)]
        if any(v is None or v < 0 for v in values) or values[1] > 100:
            return None
        gain = b.room_rent(*values)
        return [tr("Extra money a month: {0}.", money(gain)),
                tr("Left a month, on average: {0}.", money(spare + gain))]

    amount = _field(tr("Money to use, €"))
    rate = _field(tr("Gross yearly rate of your savings, %"))

    def run_amortise():
        value, percent = _number(amount), _number(rate, parse_rate)
        if value is None or percent is None or not 0 <= percent <= 100:
            return None
        if not 0 < value <= loan.capital:
            amount.error = tr("Use more than zero and at most the capital owed.")
            return None
        found = b.amortise_or_save(loan.capital, loan.annual_rate, loan.months,
                                   loan.rate_type, value, percent, today)
        best = (tr("Repaying early gives more.") if found.amortise > found.save
                else tr("Saving gives more."))
        return [tr("Repaying early saves {0} of interest.", money(found.amortise)),
                tr("Saving it earns {0} after tax.", money(found.save)), best,
                tr("Over {0} months, at today's rates. An estimate, not advice.",
                   found.months)]

    if loan:
        cards += [
            _simulation(tr("If the Euribor rises"), tr(
                "The Euribor is the market rate that moves a variable loan."),
                [points], run_euribor) if loan.rate_type == "variable" else
            card(heading(tr("If the Euribor rises")), muted(tr(
                "Your rate is fixed, so the instalment does not change."))),
            _simulation(tr("Repay the loan or save"), tr(
                "Compares paying part of the loan now with keeping the money saved."),
                [amount, rate], run_amortise),
        ]
    else:
        cards.append(card(heading(tr("Loan simulations")), muted(tr(
            "Type your loan in Property to simulate the Euribor and early repayment."))))
    cards.append(_simulation(tr("Rent a room"), tr("What a lodger would add to your month."),
                             [rent, tax, extra], run_rent))

    start, each = _field(tr("Starting with, €")), _field(tr("Added each month, €"))
    yearly = _field(tr("Yearly rate you assume, %"), None,
                    tr("Your own guess. Nobody can promise it."))
    years = _field(tr("Years, 1 to 50"), 10)

    def run_growth():
        values = [_number(start), _number(each), _number(yearly, parse_rate)]
        span = _whole(years, 1, 50)
        if span is None or any(v is None or v < 0 for v in values) or values[2] > 30:
            return None
        found = w.grow(*values, span)
        return [tr("You put in {0}.", money(found.put)),
                tr("It becomes {0} before tax.", money(found.final)),
                tr("About {0} after 28% tax on the gain.", money(found.net))]

    cards.append(_simulation(tr("Money growing over time"),
                             tr("Compound interest: the gains also earn."),
                             [start, each, yearly, years], run_growth))
    return cards
