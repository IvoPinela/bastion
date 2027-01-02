"""My month and the salary split: what comes in, what goes out and where it goes."""

from dataclasses import replace
from datetime import date

import flet as ft

from i18n import tr
from logic import budget as b
from logic.formatting import money
from screens.budget_common import _attempt, _choice, _dialog, _field, _number, _whole, housing
from screens.common import TOUCH, card, heading, muted, pair, secondary_button, status_line


def edit_month(app) -> None:
    budget = app.repo.budget()
    amounts = {
        "salary": _field(tr("Net salary a month, €"), budget.salary,
                         tr("What reaches your account.")),
        "holiday": _field(tr("Holiday subsidy, € net"), budget.holiday,
                          tr("Leave at zero if it is already in the salary.")),
        "christmas": _field(tr("Christmas subsidy, € net"), budget.christmas),
        "meal_day": _field(tr("Meal allowance per day, €"), budget.meal_day),
        "flex": _field(tr("Flex benefits a month, €"), budget.flex,
                       tr("Money from work that only pays certain things.")),
        "food": _field(tr("Food a month, €"), budget.food),
        "flex_spending": _field(tr("Monthly spending that flex can pay, €"),
                                budget.flex_spending),
        "other": _field(tr("Other fixed expenses a month, €"), budget.other,
                        tr("Water, power, internet, transport. Not the house loan.")),
    }
    days = _field(tr("Days with meal allowance a month"), budget.meal_days)
    mode = _choice(tr("Meal allowance paid on"), budget.meal_mode,
                   {"card": "Meal card", "cash": "With the salary"})
    holiday = _field(tr("Holiday subsidy month, 1 to 12"), budget.holiday_month)
    christmas = _field(tr("Christmas subsidy month, 1 to 12"), budget.christmas_month)

    def submit():
        values = {name: _number(field) for name, field in amounts.items()}
        counts = {"meal_days": _whole(days, 0, 31), "holiday_month": _whole(holiday, 1, 12),
                  "christmas_month": _whole(christmas, 1, 12)}
        if any(v is None or v < 0 for v in (*values.values(), *counts.values())):
            return False
        app.repo.save_budget(replace(budget, **values, **counts, meal_mode=mode.value))
        return True

    a = amounts
    _dialog(app, tr("My month"), [
        a["salary"], a["holiday"], holiday, a["christmas"], christmas, a["meal_day"], days,
        mode, a["flex"], a["food"], a["flex_spending"], a["other"],
    ], submit)


def _month(app, budget: b.Budget) -> list[ft.Control]:
    home = housing(app)
    today = date.today()
    found = b.month_plan(budget, home, today.month)
    action = secondary_button(tr("Edit my figures"), lambda e: edit_month(app),
                              ft.Icons.EDIT_OUTLINED)
    if not budget.salary:
        return [card(
            heading(tr("Start here")),
            muted(tr("Type your net salary, meal allowance and expenses to see what is left.")),
            action,
        )]
    answer = card(
        heading(tr("Left this month")),
        ft.Text(money(found.left), size=28, weight=ft.FontWeight.W_700,
                color=ft.Colors.ERROR if found.left < 0 else None),
        muted(tr("Money in {0}, money out {1}.", money(found.money_in),
                 money(found.money_out))),
        pair(tr("On average, with the subsidies"), money(b.average_left(budget, home))),
        action,
    )
    pockets = [heading(tr("Pockets")), pair(tr("Salary"), money(found.salary))]
    if found.subsidy:
        pockets.append(pair(tr("Subsidy this month"), money(found.subsidy)))
    if found.meal_cash:
        pockets.append(pair(tr("Meal allowance"), money(found.meal_cash)))
    if found.meal_card:
        pockets += [pair(tr("Meal card"), money(found.meal_card)),
                    muted(tr("Pays only food. Unused: {0}.", money(found.card_left)))]
    if found.flex:
        pockets += [pair(tr("Flex benefits"), money(found.flex)),
                    muted(tr("Pays only what flex allows. Unused: {0}.",
                             money(found.flex_left)))]
    house = [
        heading(tr("The house, a month")),
        muted(tr("From the loan and fixed costs of {0}. Edit them in Property.",
                 app.house.name)),
        pair(tr("Loan instalment"), money(home.loan)),
        pair(tr("Condominium"), money(home.condominium)),
        pair(tr("Insurance"), money(home.insurance)),
        pair(tr("Property tax (IMI)"), money(home.imi)),
        pair(tr("Other house costs"), money(home.other)),
        pair(tr("Food paid with your money"), money(found.food_from_money)),
        pair(tr("Other expenses"), money(found.other + found.flex_from_money)),
    ]
    return [answer, card(*pockets), card(*house)]


def _split(app, budget: b.Budget) -> list[ft.Control]:
    today = date.today()
    found = b.month_plan(budget, housing(app), today.month)
    if not budget.salary:
        return [card(heading(tr("Start here")), muted(tr(
            "Type your salary in My month first.")))]
    proposal = b.propose_split(found, budget.save_rate)
    done = budget.confirmed == f"{today:%Y-%m}"
    percent = ft.Slider(min=0, max=100, divisions=20, value=budget.save_rate, label="{value}%")

    def chosen(e):
        def action():
            app.repo.save_budget(replace(budget, save_rate=round(percent.value)))
            app.render()

        _attempt(app, action)

    percent.on_change_end = chosen

    def confirm(e):
        def action():
            app.repo.save_budget(b.confirm(budget, found, proposal, today))
            app.render()
            app.notify(tr("Balances updated."))

        _attempt(app, action)

    rows = [
        heading(tr("When the salary arrives")),
        pair(tr("Money in"), money(found.money_in)),
        pair(tr("Keep for house and expenses"), money(found.money_out)),
        pair(tr("Move to savings"), money(proposal.savings)),
        pair(tr("Free to spend"), money(proposal.free)),
    ]
    if proposal.meal_card:
        rows.append(pair(tr("Meal card"), money(proposal.meal_card)))
    if proposal.flex:
        rows.append(pair(tr("Flex benefits"), money(proposal.flex)))
    if found.left < 0:
        rows.append(status_line(ft.Icons.WARNING_AMBER, tr(
            "The expenses are higher than the money in."), ft.Colors.ERROR))
    rows += [
        muted(tr("Share of what is left that goes to savings: {0}%.", budget.save_rate)),
        percent,
        status_line(ft.Icons.CHECK_CIRCLE_OUTLINE, tr("Already confirmed this month."))
        if done else ft.FilledButton(tr("Confirm and update balances"), height=TOUCH,
                                     on_click=confirm),
        muted(tr("Only the balances in this app change. No money moves.")),
    ]
    return [card(*rows)]
