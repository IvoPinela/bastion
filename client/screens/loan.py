"""The home loan of the selected house, an early repayment simulator and charts."""

from dataclasses import replace
from datetime import date
from decimal import Decimal

import flet as ft

from data.loan import Loan
from data.repository import RepositoryError
from i18n import tr
from logic.formatting import money, parse_amount
from logic.loan import (
    FIXED, MAX_MONTHS, VARIABLE, Comparison, compare, default_fee_rate, instalment, parse_rate,
    plan,
)
from screens.charts import capital_chart, kind_chart, room_chart
from screens.common import (
    DECIMAL_KEYBOARD, M, S, TOUCH, card, grid, heading, muted, pair, secondary_button, title,
)

_MONEY = {"prefix": "€ ", "keyboard_type": DECIMAL_KEYBOARD}


def seed_loan(repo, house_id) -> None:
    """Invented figures for the demo."""
    repo.save_loan(house_id, Loan(
        Decimal("98500.00"), VARIABLE, Decimal("2.150"), Decimal("0.900"), 336, Decimal("32.00"),
    ))


def _percent(value: Decimal) -> str:
    text = f"{value:.3f}".rstrip("0").rstrip(".")
    return f"{text}%"


def _term(months: int) -> str:
    years, rest = divmod(months, 12)
    return tr("{0} years and {1} months", years, rest)


def edit_loan(app, loan: Loan | None) -> None:
    house_id = app.house.id
    capital = ft.TextField(
        label=tr("Capital still owed"), value=f"{loan.capital:.2f}" if loan else "", **_MONEY
    )
    rate_type = ft.Dropdown(
        label=tr("Type of rate now"),
        value=loan.rate_type if loan else VARIABLE,
        options=[
            ft.DropdownOption(key=VARIABLE, text=tr("Variable (Euribor + spread)")),
            ft.DropdownOption(key=FIXED, text=tr("Fixed")),
        ],
    )
    rate = ft.TextField(
        label=tr("Euribor, or the fixed rate, % a year"),
        value=str(loan.rate) if loan else "", keyboard_type=DECIMAL_KEYBOARD,
    )
    spread = ft.TextField(
        label=tr("Spread, % (variable rate only)"),
        value=str(loan.spread) if loan else "", keyboard_type=DECIMAL_KEYBOARD,
    )
    months = ft.TextField(
        label=tr("Months left"), value=str(loan.months) if loan else "",
        keyboard_type=ft.KeyboardType.NUMBER,
    )
    insurance = ft.TextField(
        label=tr("Monthly insurance (optional)"),
        value=f"{loan.insurance:.2f}" if loan and loan.insurance else "", **_MONEY,
    )

    def save(e):
        fixed = rate_type.value == FIXED
        owed = parse_amount(capital.value or "")
        base = parse_rate(rate.value)
        extra = Decimal("0") if fixed else parse_rate(spread.value)
        left = (months.value or "").strip()
        premium = parse_amount((insurance.value or "").strip() or "0")
        capital.error = None if owed else tr("Enter an amount, for example 2500.")
        rate.error = (
            None if base is not None and -10 <= base <= 100 and not (fixed and base < 0)
            else tr("Enter a rate, for example 2.35.")
        )
        spread.error = (
            None if extra is not None and 0 <= extra <= 100
            else tr("Enter a rate, for example 2.35.")
        )
        months.error = (
            None if left.isdecimal() and 1 <= int(left) <= MAX_MONTHS
            else tr("Use 1 to {0} months.", MAX_MONTHS)
        )
        insurance.error = None if premium is not None else tr("Enter a number.")
        if any(f.error for f in (capital, rate, spread, months, insurance)):
            app.page.update()
            return
        try:
            app.repo.save_loan(
                house_id, Loan(owed, rate_type.value, base, extra, int(left), premium)
            )
        except RepositoryError as error:
            app.close_dialog()
            app.notify(str(error))
            return
        app.close_dialog()
        app.render()
        app.notify(tr("Saved."))

    app.page.show_dialog(
        ft.AlertDialog(
            title=ft.Text(tr("Home loan")),
            scrollable=True,
            content=ft.Column(
                width=360, tight=True, spacing=M,
                horizontal_alignment=ft.CrossAxisAlignment.STRETCH,
                controls=[
                    muted(tr("Copy these from your bank statement. Bastion never asks for bank "
                             "passwords or connects to your bank.")),
                    capital, rate_type, rate, spread, months, insurance,
                ],
            ),
            actions=[
                ft.TextButton(tr("Cancel"), height=TOUCH, on_click=lambda e: app.close_dialog()),
                ft.FilledButton(tr("Save"), height=TOUCH, on_click=save),
            ],
        )
    )


def _confirm(app, text: str, button: str, action) -> None:
    def yes(e):
        app.close_dialog()
        app.attempt(action)

    app.page.show_dialog(
        ft.AlertDialog(
            title=ft.Text(button),
            content=ft.Text(text),
            actions=[
                ft.TextButton(tr("Cancel"), height=TOUCH, on_click=lambda e: app.close_dialog()),
                ft.FilledButton(button, height=TOUCH, on_click=yes),
            ],
        )
    )


def _replace_loan(app, before: Loan, after: Loan | None, message: str) -> None:
    house_id = app.house.id

    def store(loan):
        if loan is None:
            app.repo.delete_loan(house_id)
        else:
            app.repo.save_loan(house_id, loan)
        app.render()

    store(after)
    app.notify(message, lambda: store(before))


def _summary_card(app, loan: Loan) -> ft.Control:
    rows: list[ft.Control] = [heading(tr("Home loan"))]
    if not loan.capital:
        rows.append(ft.Text(tr("Loan paid off."), size=22, weight=ft.FontWeight.W_700))
    else:
        monthly = instalment(loan.capital, loan.annual_rate, loan.months)
        interest = plan(loan.capital, loan.annual_rate, loan.months).interest
        rows += [
            muted(tr("Estimated monthly instalment")),
            ft.Text(money(monthly), size=30, weight=ft.FontWeight.W_700),
        ]
        if loan.insurance:
            rows.append(pair(tr("With insurance"), money(monthly + loan.insurance)))
        rows += [
            pair(tr("Capital still owed"), money(loan.capital)),
            pair(tr("Annual rate"), _percent(loan.annual_rate)),
            pair(tr("Time left"), _term(loan.months)),
            pair(tr("Interest still to pay"), money(interest)),
            muted(tr("Estimate at today's rate. Your bank's figures may differ.")),
        ]

    def remove(e):
        _confirm(
            app, tr("The loan figures of this house are removed from Bastion."), tr("Delete"),
            lambda: _replace_loan(app, loan, None, tr("Loan removed.")),
        )

    rows += [
        secondary_button(tr("Edit loan"), lambda e: edit_loan(app, loan), ft.Icons.EDIT_OUTLINED),
        ft.TextButton(tr("Remove loan"), height=TOUCH, on_click=remove),
    ]
    return card(*rows)


def _results(app, loan: Loan, found: Comparison) -> list[ft.Control]:
    def block(name, option, apply_text) -> list[ft.Control]:
        new = option.plan
        months = new.months
        rows: list[ft.Control] = [
            ft.Divider(height=1),
            heading(name),
            pair(tr("New instalment"), money(new.instalment if months else Decimal("0"))),
            pair(tr("Time left"), _term(months)),
            pair(tr("Interest saved"), money(option.interest_saved)),
            pair(tr("Saved after the fee"), money(option.net_saving)),
        ]
        if option.insurance_saved:
            rows.append(pair(tr("Insurance not paid"), money(option.insurance_saved)))
        after = replace(loan, capital=new.capital, months=months)

        def apply(e):
            _confirm(
                app,
                tr("This only updates the figures in Bastion. Ask your bank to make the "
                   "repayment, then check the new figures on your statement."),
                apply_text,
                lambda: _replace_loan(app, loan, after, tr("Loan updated.")),
            )

        rows.append(secondary_button(apply_text, apply, ft.Icons.CHECK))
        return rows

    return [
        pair(tr("Fee"), money(found.fee)),
        pair(tr("You pay today"), money(found.amount + found.fee)),
        *block(tr("Shorter term"), found.shorter_term, tr("Apply shorter term")),
        *block(tr("Lower instalment"), found.lower_instalment, tr("Apply lower instalment")),
        ft.Divider(height=1),
        heading(tr("Capital over time")),
        *capital_chart([
            (tr("Today's loan"), found.current.balances()),
            (tr("Shorter term"), found.shorter_term.plan.balances()),
            (tr("Lower instalment"), found.lower_instalment.plan.balances()),
        ]),
    ]


def _simulator_card(app, loan: Loan) -> ft.Control:
    amount = ft.TextField(label=tr("Amount to repay early"), **_MONEY)
    fee = ft.TextField(
        label=tr("Early repayment fee, %"),
        value=str(default_fee_rate(loan.rate_type, date.today())),
        keyboard_type=DECIMAL_KEYBOARD,
    )
    results = ft.Column(
        tight=True, spacing=S, horizontal_alignment=ft.CrossAxisAlignment.STRETCH
    )

    def calculate(e):
        value = parse_amount(amount.value or "")
        percent = parse_rate(fee.value)
        amount.error = (
            None if value and value <= loan.capital
            else tr("Enter an amount up to {0}.", money(loan.capital))
        )
        fee.error = (
            None if percent is not None and 0 <= percent <= 100 else tr("Use 0 to 100.")
        )
        results.controls = [] if amount.error or fee.error else _results(
            app, loan, compare(
                loan.capital, loan.annual_rate, loan.months, value, percent, loan.insurance
            )
        )
        app.page.update()

    note = (
        tr("Legal maximum: 2% of the amount repaid during a fixed-rate period.")
        if loan.rate_type == FIXED
        else tr("Legal maximum on variable rate: 0.5% until 31 December 2026. The 2027 State "
                "Budget ends it from 1 January 2027; confirm with your bank before paying.")
    )
    return card(
        heading(tr("Repay early")),
        amount, fee, muted(note),
        secondary_button(tr("Compare"), calculate, ft.Icons.CALCULATE_OUTLINED),
        muted(tr("This is an estimate. Taxes on the fee and later rate changes are not "
                 "included.")),
        results,
    )


def loan_view(app) -> list[ft.Control]:
    repo, house_id = app.repo, app.house.id
    loan = repo.loan(house_id)
    summary = repo.summary(house_id)
    if loan is None:
        cards = [card(
            heading(tr("Home loan")),
            muted(tr("Type the figures from your bank statement to see the instalment and try "
                     "an early repayment.")),
            secondary_button(tr("Add loan"), lambda e: edit_loan(app, None), ft.Icons.ADD),
        )]
    else:
        cards = [_summary_card(app, loan)]
        if loan.capital:
            current = plan(loan.capital, loan.annual_rate, loan.months)
            cards.append(_simulator_card(app, loan))
            cards.append(card(
                heading(tr("Capital over time")),
                *capital_chart([(tr("Today's loan"), current.balances())]),
            ))
    cards += [kind_chart(summary.by_kind), room_chart(summary.rooms)]
    return [title(tr("Loan and charts")), grid(cards)]
