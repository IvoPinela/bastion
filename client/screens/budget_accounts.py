"""Balances, savings certificates and the emergency fund."""

from dataclasses import replace
from datetime import date

import flet as ft

from i18n import tr
from logic import budget as b
from logic.formatting import date_text, day, figure, money, parse_day, rate
from logic.loan import parse_rate
from screens.budget_common import (
    ACCOUNTS, CERTIFICATES, ZERO, _choice, _delete_button, _dialog, _field, _number, housing,
)
from screens.common import TOUCH, card, heading, muted, pair, secondary_button


IGCP_URL = "https://www.igcp.pt/pt/aforristas/produtos-de-aforro/certificados-de-aforro"


def edit_balances(app) -> None:
    budget = app.repo.budget()
    fields = {kind: _field(tr(name) + ", €", b.balance_of(budget, kind))
              for kind, name in ACCOUNTS.items()}

    def submit():
        values = {kind: _number(f) for kind, f in fields.items()}
        if any(v is None or v < 0 for v in values.values()):
            return False
        accounts = tuple(b.Account(kind, v) for kind, v in values.items())
        app.repo.save_budget(replace(budget, accounts=accounts))
        return True

    _dialog(app, tr("Balances"), [
        muted(tr("Type only the balances. Never type account or card numbers.")),
        *fields.values(),
    ], submit)


def add_certificate(app) -> None:
    budget = app.repo.budget()
    kind = _choice(tr("Product"), "aforro", CERTIFICATES)
    series = ft.TextField(label=tr("Series, for example F"), max_length=20)
    amount = _field(tr("Amount, €"))
    bought = ft.TextField(label=tr("Date of subscription (day/month/year)"),
                          value=date_text(date.today()))
    rate = _field(tr("Gross yearly rate, %"), None,
                  tr("Copy it from your statement or from IGCP."))

    def submit():
        value, percent = _number(amount), _number(rate, parse_rate)
        try:
            when = parse_day(bought.value or "")
            bought.error = None
        except ValueError:
            when, bought.error = None, tr("Use day/month/year, for example 31/12/2026.")
        name = (series.value or "").strip()
        series.error = (tr("Never type account or card numbers.")
                        if b.looks_like_number(name) else None)
        if value is not None and value <= 0:
            amount.error = tr("Enter a number.")
        if percent is not None and percent > 100:
            rate.error = tr("Enter a number.")
        if any(f.error for f in (series, amount, bought, rate)):
            return False
        new = b.Certificate(kind.value, name, value, when, percent)
        app.repo.save_budget(replace(budget, certificates=(*budget.certificates, new)))
        return True

    _dialog(app, tr("Add certificate"), [kind, series, amount, bought, rate], submit)


def _accounts(app, budget: b.Budget) -> list[ft.Control]:
    balances = [heading(tr("Balances"))]
    balances += [pair(tr(name), money(b.balance_of(budget, kind)))
                 for kind, name in ACCOUNTS.items()]
    balances.append(secondary_button(tr("Update balances"), lambda e: edit_balances(app),
                                     ft.Icons.EDIT_OUTLINED))
    rows = [heading(tr("Certificates"))]
    total = sum((c.amount for c in budget.certificates), ZERO)
    yearly = sum((b.net_interest(c) for c in budget.certificates), ZERO)
    if budget.certificates:
        rows += [pair(tr("Invested"), money(total)),
                 pair(tr("Interest a year after 28% tax, about"), money(yearly))]
    else:
        rows.append(muted(tr("Add each certificate with its series, amount, date and rate.")))
    for c in budget.certificates:
        rows.append(ft.Row(controls=[
            ft.Column(expand=True, tight=True, spacing=0, controls=[
                ft.Text(f"{tr(CERTIFICATES[c.kind])} {c.series}".strip()),
                muted(tr("{0} at {1}% since {2}, about {3} a year", money(c.amount),
                         rate(c.rate).removesuffix("%"), day(c.bought), money(b.net_interest(c)))),
            ]),
            _delete_button(app, budget, "certificates", c),
        ]))
    rows += [
        muted(tr("Estimate at the rate you typed. The real rate can change, so check it "
                 "with IGCP.")),
        secondary_button(tr("Add certificate"), lambda e: add_certificate(app), ft.Icons.ADD),
        ft.TextButton(tr("Open IGCP"), icon=ft.Icons.OPEN_IN_NEW, height=TOUCH, url=IGCP_URL),
    ]
    money_now = b.emergency_money(budget, date.today())
    months = b.months_covered(money_now, b.monthly_needs(budget, housing(app)))
    fund = [
        heading(tr("Emergency fund")),
        muted(tr("How many months you could pay the house, food and fixed expenses with no "
                 "salary. Aim for 3 to 6.")),
        ft.Text(tr("{0} months", f"{figure(months)}") if months is not None else "-", size=28,
                weight=ft.FontWeight.W_700),
        pair(tr("Money you can use"), money(money_now)),
        muted(tr("Meal, flex and recently bought certificates do not count.")),
    ]
    return [card(*balances), card(*rows), card(*fund)]
