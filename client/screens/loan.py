"""The home loan of the selected house, an early repayment simulator and charts."""

from dataclasses import replace
from datetime import date
from decimal import Decimal

import flet as ft

from data.loan import Loan, apply_change
from data.repository import RepositoryError
from i18n import tr
from logic.formatting import money, parse_amount
from logic.loan import (
    FIXED, MAX_MONTHS, VARIABLE, Comparison, add_months, compare, default_fee_rate, instalment,
    parse_rate, plan, progress,
)
from screens.chart_kit import fold, words
from screens.charts import capital_chart, kind_chart, room_chart
from screens.common import (
    DECIMAL_KEYBOARD, M, S, TOUCH, card, grid, heading, muted, pair, secondary_button, title,
)

_MONEY = {"prefix": "€ ", "keyboard_type": DECIMAL_KEYBOARD}


def seed_loan(repo, house_id) -> None:
    """Invented figures for the demo."""
    repo.save_loan(house_id, Loan(
        Decimal("98500.00"), VARIABLE, Decimal("2.150"), Decimal("0.900"), 336, Decimal("32.00"),
        Decimal("116000.00"),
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
        helper=tr("On your statement, for example 2.35."),
    )
    spread = ft.TextField(
        label=tr("Spread, % (variable rate only)"),
        value=str(loan.spread) if loan else "", keyboard_type=DECIMAL_KEYBOARD,
        helper=tr("The bank's margin, written in your contract."),
    )
    months = ft.TextField(
        label=tr("Months left"), value=str(loan.months) if loan else "",
        keyboard_type=ft.KeyboardType.NUMBER,
    )
    insurance = ft.TextField(
        label=tr("Monthly insurance (optional)"),
        value=f"{loan.insurance:.2f}" if loan and loan.insurance else "", **_MONEY,
    )

    borrowed = ft.TextField(
        label=tr("Amount first borrowed (optional)"),
        value=f"{loan.borrowed:.2f}" if loan and loan.borrowed else "", **_MONEY,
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
        first = parse_amount((borrowed.value or "").strip() or "0")
        borrowed.error = None if first is not None else tr("Enter a number.")
        if any(f.error for f in (capital, rate, spread, months, insurance, borrowed)):
            app.page.update()
            return
        try:
            app.repo.save_loan(
                house_id, Loan(owed, rate_type.value, base, extra, int(left), premium, first)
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
                    capital, rate_type, rate, spread, months, insurance, borrowed,
                ],
            ),
            actions=[
                ft.TextButton(tr("Cancel"), height=TOUCH, on_click=lambda e: app.close_dialog()),
                ft.FilledButton(tr("Save"), height=TOUCH, on_click=save),
            ],
        )
    )


def _month_year(months: int) -> str:
    month, year = add_months(date.today(), months)
    return f"{month:02d}/{year}"


def new_conditions(app, loan: Loan) -> None:
    house_id = app.house.id
    on_date = ft.TextField(label=tr("From (year-month-day)"), value=date.today().isoformat())
    rate_type = ft.Dropdown(
        label=tr("Type of rate now"), value=loan.rate_type,
        options=[
            ft.DropdownOption(key=VARIABLE, text=tr("Variable (Euribor + spread)")),
            ft.DropdownOption(key=FIXED, text=tr("Fixed")),
        ],
    )
    rate = ft.TextField(label=tr("Euribor, or the fixed rate, % a year"), value=str(loan.rate),
                        keyboard_type=DECIMAL_KEYBOARD)
    spread = ft.TextField(label=tr("Spread, % (variable rate only)"), value=str(loan.spread),
                          keyboard_type=DECIMAL_KEYBOARD)

    def save(e):
        fixed = rate_type.value == FIXED
        base = parse_rate(rate.value)
        extra = Decimal("0") if fixed else parse_rate(spread.value)
        try:
            when = date.fromisoformat((on_date.value or "").strip())
        except ValueError:
            when = None
        on_date.error = None if when else tr("Use the form 2026-03-31.")
        rate.error = (
            None if base is not None and -10 <= base <= 100 and not (fixed and base < 0)
            else tr("Enter a rate, for example 2.35.")
        )
        spread.error = (
            None if extra is not None and 0 <= extra <= 100
            else tr("Enter a rate, for example 2.35.")
        )
        if on_date.error or rate.error or spread.error:
            app.page.update()
            return
        try:
            after, change = apply_change(loan, when, rate_type.value, base, extra)
            app.repo.add_loan_change(house_id, change)
            app.repo.save_loan(house_id, after)
        except RepositoryError as error:
            app.close_dialog()
            app.notify(str(error))
            return
        app.close_dialog()
        app.render()
        app.notify(tr("Saved."))

    app.page.show_dialog(ft.AlertDialog(
        title=ft.Text(tr("New conditions")), scrollable=True,
        content=ft.Column(
            width=360, tight=True, spacing=M,
            horizontal_alignment=ft.CrossAxisAlignment.STRETCH,
            controls=[on_date, rate_type, rate, spread],
        ),
        actions=[
            ft.TextButton(tr("Cancel"), height=TOUCH, on_click=lambda e: app.close_dialog()),
            ft.FilledButton(tr("Save"), height=TOUCH, on_click=save),
        ],
    ))


def _history_card(app, loan: Loan) -> ft.Control:
    rows: list[ft.Control] = [heading(tr("Changes of conditions"))]
    changes = app.repo.loan_changes(app.house.id)
    if not changes:
        rows.append(muted(tr("Record here each new Euribor, spread or fixed rate.")))

    def delete(change):
        def action():
            app.repo.delete_loan_change(app.house.id, change.id)
            app.render()

        return lambda e: _confirm(app, tr("The entry is removed. The loan figures stay as they are."),
                                  tr("Delete"), action)

    for c in changes:
        kind = tr("Fixed") if c.rate_type == FIXED else f"Euribor {_percent(c.rate)} + {_percent(c.spread)}"
        before = instalment(c.capital, c.previous_rate, c.months)
        after = instalment(c.capital, c.annual_rate, c.months)
        rows += [
            ft.Divider(height=1),
            ft.Row(controls=[
                ft.Container(expand=True, content=ft.Text(f"{c.on_date:%d/%m/%Y} · {kind}")),
                ft.IconButton(ft.Icons.DELETE_OUTLINE, tooltip=tr("Delete"), width=TOUCH,
                              height=TOUCH, on_click=delete(c)),
            ]),
            pair("TAN", f"{_percent(c.previous_rate)} → {_percent(c.annual_rate)}"),
            pair(tr("Instalment"), f"{money(before)} → {money(after)}"),
        ]
    rows.append(secondary_button(
        tr("New conditions"), lambda e: new_conditions(app, loan), ft.Icons.ADD))
    return card(*rows)


def _progress_card(app, loan: Loan) -> ft.Control:
    found = plan(loan.capital, loan.annual_rate, loan.months)
    values = ft.Column(tight=True, spacing=S, horizontal_alignment=ft.CrossAxisAlignment.STRETCH)

    def show(months: int) -> None:
        repaid, interest, owed = progress(found, months)
        rows: list[ft.Control] = [
            pair(tr("By"), _month_year(months)),
            pair(tr("Capital repaid from today"), money(repaid)),
            pair(tr("Interest paid from today"), money(interest)),
            pair(tr("Capital still owed"), money(owed)),
        ]
        if loan.borrowed >= owed and loan.borrowed:
            done = (loan.borrowed - owed) / loan.borrowed
            rows += [
                pair(tr("Already repaid of the amount borrowed"),
                     f"{money(loan.borrowed - owed)} ({done:.0%})"),
                ft.ProgressBar(value=float(done), height=8),
            ]
        values.controls = rows

    def moved(e):
        show(int(e.control.value))
        values.update()

    start = min(12, found.months)
    show(start)
    return card(
        heading(tr("When will it be paid")),
        pair(tr("Last instalment"), _month_year(found.months)),
        muted(tr("Move to see a date in the future.")),
        ft.Slider(min=0, max=max(found.months, 1), value=start, on_change=moved),
        values,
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
        muted(tr("This is an estimate. The fee includes stamp duty. Later rate changes are "
                 "not included.")),
        results,
    )


def _terms(app) -> ft.Control:
    return words(app, "loan_words", [
        ("TAN", tr("The yearly interest rate you pay: the Euribor plus the spread.")),
        ("Euribor", tr("A market rate that changes. The bank updates yours at each review.")),
        (tr("Spread"), tr("The bank's margin, written in your contract.")),
        (tr("Instalment"), tr("What you pay every month: part interest, part capital.")),
        (tr("Repay early"), tr("Paying part of the capital now, to pay less interest.")),
    ])


def loan_view(app) -> list[ft.Control]:
    repo, house_id = app.repo, app.house.id
    loan = repo.loan(house_id)
    summary = repo.summary(house_id)
    spending = fold(app, "loan_spending", tr("Where the works money went"),
                    [grid([kind_chart(summary.by_kind), room_chart(summary.rooms)])])
    groups: list[ft.Control] = []
    if loan is None:
        groups.append(card(
            heading(tr("Home loan")),
            muted(tr("Type the figures from your bank statement to see the instalment and try "
                     "an early repayment.")),
            muted(tr("You need: the capital still owed, the rate (Euribor and spread, or "
                     "fixed) and the months left. Insurance is optional.")),
            secondary_button(tr("Add loan"), lambda e: edit_loan(app, None), ft.Icons.ADD),
        ))
    else:
        groups.append(_summary_card(app, loan))
        if loan.capital:
            current = plan(loan.capital, loan.annual_rate, loan.months)
            groups += [
                fold(app, "loan_when", tr("When will it be paid"), [
                    _progress_card(app, loan),
                    card(heading(tr("Capital over time")),
                         *capital_chart([(tr("Today's loan"), current.balances())])),
                ], tr("Pick a date and see what is left.")),
                fold(app, "loan_early", tr("Try an early repayment"), [_simulator_card(app, loan)],
                     tr("Nothing changes until you confirm.")),
                fold(app, "loan_changes", tr("The bank changed my rate"),
                     [_history_card(app, loan)], tr("Record each new Euribor or spread.")),
            ]
    groups += [spending, _terms(app)]
    return [title(tr("Loan and charts")), ft.Column(
        tight=True, spacing=M, controls=groups,
        horizontal_alignment=ft.CrossAxisAlignment.STRETCH)]
