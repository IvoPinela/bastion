"""Investments: what the owner has, where it is and how it changed."""

from dataclasses import replace
from datetime import date
from decimal import Decimal

import flet as ft

from i18n import tr
from logic import budget as b
from logic import wealth as w
from logic.formatting import day, figure, money
from screens import palette
from screens.budget_common import (
    KINDS, ZERO, _bar, _choice, _delete_button, _dialog, _field, _month_name, _number,
)
from screens.common import TOUCH, card, heading, muted, pair, secondary_button


GROUP_NAMES = {"available": "Money you can reach", "retirement": "Retirement",
               "markets": "Markets", "crypto": "Crypto", "rest": "Other"}


def edit_investment(app, item: b.Investment | None = None) -> None:
    budget = app.repo.budget()
    kind = _choice(tr("Type"), item.kind if item else "deposit",
                   {k: KINDS[k] for k in w.INVESTMENT_KINDS})
    name = ft.TextField(label=tr("Name, for example world fund"), max_length=60,
                        value=item.name if item else "")
    invested = _field(tr("Money you put in, €"), item.invested if item else None)
    value = _field(tr("Worth today, €"), item.value if item else None,
                   tr("Copy it from your statement."))

    def submit():
        put, now = _number(invested), _number(value)
        text = (name.value or "").strip()
        name.error = (tr("Enter a name.") if not text else
                      tr("Never type account or card numbers.")
                      if b.looks_like_number(text) else None)
        if name.error or put is None or now is None or put < 0 or now < 0:
            return False
        new = b.Investment(kind.value, text, put, now, date.today())
        rest = list(budget.investments)
        if item:
            rest[rest.index(item)] = new
        else:
            rest.append(new)
        app.repo.save_budget(replace(budget, investments=tuple(rest)))
        return True

    _dialog(app, tr("Investment"), [kind, name, invested, value], submit)


def _house_equity(app) -> Decimal | None:
    """The estimate of the house less what is still owed on it."""
    found = app.repo.property(app.house.id)
    value = found.valuation(app.repo.summary(app.house.id).house.spent.total).value
    if not value:
        return None
    loan = app.repo.loan(app.house.id)
    return value - (loan.capital if loan and loan.capital else ZERO)


def _invest(app, budget: b.Budget) -> list[ft.Control]:
    total = w.worth(budget)
    equity = _house_equity(app)
    head = [heading(tr("What you have")),
            ft.Text(money(total), size=28, weight=ft.FontWeight.W_700),
            muted(tr("Accounts, certificates and investments."))]
    if equity is not None:
        head += [pair(tr("House, less the loan"), money(equity)),
                 pair(tr("With the house"), money(total + equity))]
    parts = w.allocation(budget)
    where = [heading(tr("Where it is"))]
    if not parts:
        where.append(muted(tr("Nothing written down yet.")))
    else:
        where.append(palette.ring(
            [(palette.KIND_COLORS[k], float(v)) for k, v in parts], money(total)))
    held = dict(parts)
    for group, kinds in w.GROUPS:
        mine_kinds = [(k, held[k]) for k in kinds if k in held]
        if not mine_kinds:
            continue
        where.append(pair(tr(GROUP_NAMES[group]), money(sum(v for _, v in mine_kinds))))
        where += [_bar(tr(KINDS[k]), v, total, total, palette.KIND_COLORS[k],
                       palette.KIND_ICONS[k])
                  for k, v in mine_kinds]

    put, now, percent = w.gain(budget)
    mine = [heading(tr("Investments"))]
    if budget.investments:
        mine += [pair(tr("Put in"), money(put)), pair(tr("Worth today"), money(now)),
                 ft.Text(tr("{0} ({1}%)", money(now - put), f"{figure(percent, '+g')}")
                         if percent is not None else money(now - put),
                         color=ft.Colors.ERROR if now < put else ft.Colors.PRIMARY,
                         weight=ft.FontWeight.W_600)]
    else:
        mine.append(muted(tr("Add deposits, retirement plans, funds or shares.")))
    for item in budget.investments:
        mine.append(ft.Row(controls=[
            ft.Column(expand=True, tight=True, spacing=0, controls=[
                ft.Text(f"{item.name} · {tr(KINDS[item.kind])}"),
                muted(tr("{0} put in, worth {1} · {2}", money(item.invested),
                         money(item.value), day(item.updated))),
            ]),
            ft.IconButton(ft.Icons.EDIT_OUTLINED, tooltip=tr("Edit"), width=TOUCH,
                          height=TOUCH, on_click=lambda e, i=item: edit_investment(app, i)),
            _delete_button(app, budget, "investments", item),
        ]))
    mine.append(secondary_button(tr("Add investment"), lambda e: edit_investment(app),
                                 ft.Icons.ADD))
    mine.append(muted(tr("Values are the ones you type. This is a record, not advice.")))

    history = budget.history[-12:]
    past = [heading(tr("Month by month"))]
    if len(history) < 2:
        past.append(muted(tr("The evolution appears after the second month.")))
    largest = max((s.total for s in history), default=ZERO)
    past += [_bar(_month_name(s.month), s.total, largest) for s in reversed(history)]
    return [card(*head), card(*where), card(*mine), card(*past)]
