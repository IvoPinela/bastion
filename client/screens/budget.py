"""Budget: the month, accounts and certificates, the salary split, simulations and
payment dates. Everything is typed by the owner; nothing connects to a bank."""

from dataclasses import replace
from datetime import date, timedelta
from decimal import Decimal

import flet as ft

from data.repository import RepositoryError
from i18n import tr
from logic import budget as b
from logic import wealth as w
from screens import palette
from logic.formatting import day, money, parse_amount
from logic.loan import parse_rate, plan
from screens.common import (
    DECIMAL_KEYBOARD, M, S, TOUCH, card, grid, heading, muted, pair, secondary_button,
    status_line, title,
)

ZERO = Decimal("0.00")
IGCP_URL = "https://www.igcp.pt/pt/aforristas/produtos-de-aforro/certificados-de-aforro"
SECTIONS = {"month": "My month", "accounts": "Accounts", "invest": "Investments",
            "spending": "Spending", "split": "Salary", "sims": "Simulate", "dates": "Dates"}
SECTION_ICONS = {"month": ft.Icons.CALENDAR_MONTH, "accounts": ft.Icons.ACCOUNT_BALANCE,
                 "invest": ft.Icons.TRENDING_UP, "spending": ft.Icons.SHOPPING_CART,
                 "split": ft.Icons.PAYMENTS, "sims": ft.Icons.CALCULATE,
                 "dates": ft.Icons.EVENT}
KINDS = {"accounts": "Accounts", "certificates": "Certificates", "deposit": "Term deposit",
         "ppr": "Retirement plan (PPR)", "funds": "Funds and ETFs", "shares": "Shares",
         "crypto": "Crypto", "other": "Other"}
CATEGORIES = {"food": "Food", "house": "House", "bills": "Bills", "transport": "Transport",
              "health": "Health", "leisure": "Leisure", "shopping": "Shopping",
              "other": "Other"}
ACCOUNTS = {"main": "Main account", "savings": "Savings account",
            "meal": "Meal card", "flex": "Flex benefits"}
CERTIFICATES = {"aforro": "Savings certificates (Aforro)",
                "tesouro": "Treasury certificates"}


def housing(app) -> b.Housing:
    """The home's monthly cost, from what is recorded for the house."""
    found = app.repo.property(app.house.id)
    loan = app.repo.loan(app.house.id)
    by_kind: dict[str, Decimal] = {}
    for cost in found.costs:
        by_kind[cost.kind] = by_kind.get(cost.kind, ZERO) + cost.yearly

    def month(*kinds: str) -> Decimal:
        return b.cents(sum((by_kind.pop(k, ZERO) for k in kinds), ZERO) / 12)

    paid = ZERO
    premiums = month("home_insurance", "life_insurance")
    typed_mortgage = month("mortgage")
    if loan and loan.capital:
        paid = plan(loan.capital, loan.annual_rate, loan.months).instalment
        premiums = premiums or loan.insurance
    condominium, imi = month("condominium"), month("property_tax")
    other = month(*list(by_kind))
    return b.Housing(paid or typed_mortgage, condominium, premiums, imi, other)


def _dialog(app, title_text: str, fields: list, submit) -> None:
    def save(e):
        try:
            if not submit():
                app.page.update()
                return
        except RepositoryError as error:
            app.close_dialog()
            app.notify(str(error))
            return
        app.close_dialog()
        app.render()
        app.notify(tr("Saved."))

    app.page.show_dialog(ft.AlertDialog(
        title=ft.Text(title_text), scrollable=True,
        content=ft.Column(width=360, tight=True, spacing=M, controls=fields,
                          horizontal_alignment=ft.CrossAxisAlignment.STRETCH),
        actions=[
            ft.TextButton(tr("Cancel"), height=TOUCH, on_click=lambda e: app.close_dialog()),
            ft.FilledButton(tr("Save"), height=TOUCH, on_click=save),
        ],
    ))


def _field(label: str, value=None, help_text: str | None = None) -> ft.TextField:
    return ft.TextField(label=label, value=str(value) if value else "", helper=help_text,
                        keyboard_type=DECIMAL_KEYBOARD)


def _number(field, parse=parse_amount) -> Decimal | None:
    value = parse((field.value or "").strip() or "0")
    field.error = None if value is not None and value >= 0 else tr("Enter a number.")
    return value


def _whole(field, low: int, high: int) -> int | None:
    text = (field.value or "").strip()
    valid = text.isdecimal() and low <= int(text) <= high
    field.error = None if valid else tr("Enter a number from {0} to {1}.", low, high)
    return int(text) if valid else None


def _choice(label: str, value: str, choices: dict) -> ft.Dropdown:
    return ft.Dropdown(label=label, value=value, options=[
        ft.DropdownOption(key=k, text=tr(v)) for k, v in choices.items()])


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
    bought = ft.TextField(label=tr("Date of subscription, YYYY-MM-DD"),
                          value=date.today().isoformat())
    rate = _field(tr("Gross yearly rate, %"), None,
                  tr("Copy it from your statement or from IGCP."))

    def submit():
        value, percent = _number(amount), _number(rate, parse_rate)
        try:
            when = date.fromisoformat((bought.value or "").strip())
            bought.error = None
        except ValueError:
            when, bought.error = None, tr("Use the form YYYY-MM-DD.")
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


def _delete_button(app, budget: b.Budget, name: str, item) -> ft.Control:
    def delete(e):
        def action():
            left = list(getattr(budget, name))
            left.remove(item)
            app.repo.save_budget(replace(budget, **{name: tuple(left)}))
            app.render()

        app.attempt(action)

    return ft.IconButton(ft.Icons.DELETE_OUTLINE, tooltip=tr("Delete"), width=TOUCH,
                         height=TOUCH, on_click=delete)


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
                         f"{c.rate:g}", day(c.bought), money(b.net_interest(c)))),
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
        ft.Text(tr("{0} months", f"{months:g}") if months is not None else "-", size=28,
                weight=ft.FontWeight.W_700),
        pair(tr("Money you can use"), money(money_now)),
        muted(tr("Meal, flex and recently bought certificates do not count.")),
    ]
    return [card(*balances), card(*rows), card(*fund)]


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

        app.attempt(action)

    percent.on_change_end = chosen

    def confirm(e):
        def action():
            app.repo.save_budget(b.confirm(budget, found, proposal, today))
            app.render()
            app.notify(tr("Balances updated."))

        app.attempt(action)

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


def add_payment(app) -> None:
    budget = app.repo.budget()
    name = ft.TextField(label=tr("Payment, for example car insurance"), max_length=60,
                        autofocus=True)
    amount = _field(tr("Amount, €"))
    when = _field(tr("Day of the month, 1 to 31"), 1)
    month = _field(tr("Month, 1 to 12, for once a year"), None,
                   tr("Leave empty for every month."))

    def submit():
        value = _number(amount)
        number = _whole(when, 1, 31)
        yearly = _whole(month, 1, 12) if (month.value or "").strip() else 0
        text = (name.value or "").strip()
        name.error = (tr("Enter a name.") if not text else
                      tr("Never type account or card numbers.")
                      if b.looks_like_number(text) else None)
        if name.error or value is None or value < 0 or number is None or yearly is None:
            return False
        new = b.Due(text, value, number, yearly)
        app.repo.save_budget(replace(budget, payments=(*budget.payments, new)))
        return True

    _dialog(app, tr("Add payment"), [name, amount, when, month], submit)


def _dates(app, budget: b.Budget) -> list[ft.Control]:
    soon = b.upcoming(budget.payments, date.today())
    rows = [heading(tr("Next 60 days"))]
    if not soon:
        rows.append(muted(tr("Add your payments to be warned before they are due.")))
    near = sum((u.amount for u in soon if u.soon), ZERO)
    if near:
        short = near > b.balance_of(budget, "main")
        rows.append(status_line(
            ft.Icons.WARNING_AMBER if short else ft.Icons.NOTIFICATIONS_ACTIVE_OUTLINED,
            tr("Due in the next 7 days: {0}. The main account is short.", money(near))
            if short else tr("Due in the next 7 days: {0}.", money(near)),
            ft.Colors.ERROR if short else None))
    for u in soon:
        rows.append(status_line(
            ft.Icons.SCHEDULE if u.soon else ft.Icons.EVENT_OUTLINED,
            f"{day(u.on)} · {u.name} · {money(u.amount)}"))
    mine = [heading(tr("My payments"))]
    for due in budget.payments:
        mine.append(ft.Row(controls=[
            ft.Column(expand=True, tight=True, spacing=0, controls=[
                ft.Text(due.name),
                muted(tr("{0} on day {1} of month {2}", money(due.amount), due.day, due.month)
                      if due.month else
                      tr("{0} every month on day {1}", money(due.amount), due.day)),
            ]),
            _delete_button(app, budget, "payments", due),
        ]))
    mine.append(secondary_button(tr("Add payment"), lambda e: add_payment(app), ft.Icons.ADD))
    return [card(*rows), card(*mine)]


def _bar(label: str, amount: Decimal, largest: Decimal, total: Decimal | None = None,
         color: str | None = None, icon: str | None = None):
    share = f" · {round(amount / total * 100)}%" if total else ""
    line = pair(label, money(amount) + share)
    if color:
        line = ft.Row(spacing=S, controls=[palette.badge(icon, color) if icon else palette.dot(color),
                                           ft.Container(content=line, expand=True)])
    return ft.Column(tight=True, spacing=2,
                     horizontal_alignment=ft.CrossAxisAlignment.STRETCH, controls=[
                         line,
                         ft.ProgressBar(value=float(min(amount / largest, 1)) if largest else 0,
                                        color=color, bar_height=8, border_radius=4),
                     ])


GROUP_NAMES = {"available": "Money you can reach", "retirement": "Retirement",
               "markets": "Markets", "crypto": "Crypto", "rest": "Other"}
SUB_NAMES = {"supermarket": "Supermarket", "butcher_bakery": "Butcher and bakery",
             "energy": "Electricity and gas", "water": "Water", "telecom": "Phone and internet",
             "rides": "Rides", "fuel": "Fuel", "tolls": "Tolls", "public": "Public transport",
             "eating_out": "Eating out", "subscriptions": "Subscriptions", "travel": "Travel",
             "": "Other"}


def _month_name(stamp: str) -> str:
    return f"{stamp[5:]}/{stamp[:4]}"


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
                 ft.Text(tr("{0} ({1}%)", money(now - put), f"{percent:+g}")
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


def _screenshot(app, text: ft.TextField) -> list[ft.Control]:
    """A picture of the statement becomes lines in the box, to be checked before reading."""
    picker = getattr(app, "statement_picker", None)
    if picker is None:
        return []
    progress = ft.ProgressBar(visible=False, bar_height=8, border_radius=4)
    button = ft.OutlinedButton(
        tr("Read a screenshot"), icon=ft.Icons.IMAGE_SEARCH, height=TOUCH,
        action=ft.PickFiles(picker, file_type=ft.FilePickerFileType.IMAGE, with_data=True))

    def reading(busy: bool) -> None:
        # The button gives way to a bar while the local AI works.
        button.visible, progress.visible = not busy, busy
        app.page.update()

    def done(found: str) -> None:
        text.value, text.error = found, None
        reading(False)

    app.statement_reading = (reading, done)
    return [button, progress, muted(tr(
        "The picture is read by the AI on your computer. Check the lines, then read them."))]


def _spending(app, budget: b.Budget) -> list[ft.Control]:
    text = ft.TextField(label=tr("Paste the lines of your bank statement"), multiline=True,
                        min_lines=4, max_lines=8)

    def read(e):
        found = w.read_statement(text.value or "")
        if not found:
            text.error = tr("No payment found. Each line needs a date and an amount.")
            app.page.update()
            return

        def action():
            new, count = w.add_movements(budget, found)
            app.repo.save_budget(new)
            app.render()
            app.notify(tr("{0} payments added.", count))

        app.attempt(action)

    paste = card(
        heading(tr("From your bank")),
        muted(tr("On the bank's site, export or copy the statement and paste it here. "
                 "Nothing connects to the bank, and long numbers are removed.")),
        text,
        secondary_button(tr("Read the statement"), read, ft.Icons.CONTENT_PASTE),
        *_screenshot(app, text),
    )
    months = w.months_with_spending(budget)
    if not months:
        return [paste]
    month = getattr(app, "spending_month", months[0])
    month = month if month in months else months[0]

    def choose(e):
        app.spending_month = e.control.value
        app.render()

    parts = w.spending(budget, month)
    total = sum((v for _, v in parts), ZERO)
    rows = [
        ft.Dropdown(label=tr("Month"), value=month, on_select=choose, options=[
            ft.DropdownOption(key=m, text=_month_name(m)) for m in months]),
        pair(tr("Spent"), money(total)),
    ]
    earlier = [m for m in months if m < month]
    if earlier:
        before = sum((v for _, v in w.spending(budget, earlier[0])), ZERO)
        rows.append(muted(tr("In {0} it was {1}.", _month_name(earlier[0]), money(before))))
    rows.append(palette.ring(
        [(palette.CATEGORY_COLORS[k], float(v)) for k, v in parts], money(total)))
    for k, v in parts:
        limit = w.limit_of(budget, k)
        rows.append(_bar(tr(CATEGORIES[k]), v, limit or parts[0][1], total,
                         palette.CATEGORY_COLORS[k], palette.CATEGORY_ICONS[k]))
        if limit:
            over = v > limit
            rows.append(status_line(
                ft.Icons.WARNING_AMBER if over else ft.Icons.CHECK_CIRCLE_OUTLINE,
                tr("{0} over the limit of {1}.", money(v - limit), money(limit)) if over else
                tr("{0} left of the limit of {1}.", money(limit - v), money(limit)),
                palette.DANGER if over else None))
        finer = w.subdivisions(budget, month, k)
        if finer:
            rows.append(muted(" · ".join(
                f"{tr(SUB_NAMES[name])} {money(amount)}" for name, amount in finer)))
    rows.append(secondary_button(tr("Monthly limits"), lambda e: edit_limits(app),
                                 ft.Icons.SPEED))
    shown = [m for m in budget.movements if f"{m.on:%Y-%m}" == month]
    lines = [heading(tr("Payments"))]
    for m in shown[:60]:
        lines.append(ft.Row(controls=[
            ft.Column(expand=True, tight=True, spacing=0, controls=[
                ft.Text(m.description or tr(CATEGORIES[m.category])),
                muted(f"{day(m.on)} · {tr(CATEGORIES[m.category])} · {money(m.amount)}"),
            ]),
            ft.PopupMenuButton(icon=ft.Icons.LABEL_OUTLINE, tooltip=tr("Change category"),
                               items=[ft.PopupMenuItem(
                                   content=tr(label),
                                   on_click=_recategorise(app, budget, m, key))
                                   for key, label in CATEGORIES.items()]),
            _delete_button(app, budget, "movements", m),
        ]))
    if len(shown) > 60:
        lines.append(muted(tr("Showing the latest {0}.", 60)))
    fixed = w.recurring(budget)
    extra = []
    if fixed:
        yearly = sum((v for _, v in fixed), ZERO) * 12
        extra.append(card(
            heading(tr("Payments that repeat")),
            muted(tr("Seen in two or more months. About {0} a year.", money(yearly))),
            *[pair(name, money(v)) for name, v in fixed[:15]]))
    return [card(heading(tr("Where it went")), *rows), _bills(app, budget, month), *extra,
            card(*lines), paste]


BILL_NAMES = {"electricity": ("Electricity", ft.Icons.BOLT),
              "water": ("Water", ft.Icons.WATER_DROP),
              "gas": ("Gas", ft.Icons.LOCAL_FIRE_DEPARTMENT),
              "internet": ("Phone and internet", ft.Icons.WIFI),
              "gym": ("Gym", ft.Icons.FITNESS_CENTER),
              "netflix": ("Netflix", ft.Icons.MOVIE), "spotify": ("Spotify", ft.Icons.MUSIC_NOTE),
              "ai": ("AI plan", ft.Icons.AUTO_AWESOME)}


def _bills(app, budget: b.Budget, month: str) -> ft.Control:
    rows: list[ft.Control] = [heading(tr("Bills and subscriptions"))]
    for key, (name, icon) in BILL_NAMES.items():
        spent, limit = w.bill_spent(budget, month, key), w.limit_of(budget, key)
        if not spent and not limit:
            continue
        over = bool(limit) and spent > limit
        rows.append(_bar(tr(name), spent, limit or spent, None,
                         palette.DANGER if over else palette.BLUE, icon))
        if limit:
            rows.append(status_line(
                ft.Icons.WARNING_AMBER if over else ft.Icons.CHECK_CIRCLE_OUTLINE,
                tr("{0} over the limit of {1}.", money(spent - limit), money(limit)) if over
                else tr("{0} left of the limit of {1}.", money(limit - spent), money(limit)),
                palette.DANGER if over else None))
    if len(rows) == 1:
        rows.append(muted(tr("Set an allowance for the gym, water, Netflix and others.")))
    rows.append(secondary_button(tr("Allowances"), lambda e: edit_allowances(app),
                                 ft.Icons.TUNE))
    return card(*rows)


def edit_allowances(app) -> None:
    budget = app.repo.budget()
    fields = {k: _field(tr(n) + ", €", w.limit_of(budget, k)) for k, (n, _) in BILL_NAMES.items()}

    def submit():
        values = {k: _number(f) for k, f in fields.items()}
        if any(v is None or v < 0 for v in values.values()):
            return False
        limits = tuple(x for x in budget.limits if x.category not in BILL_NAMES)
        limits += tuple(b.Limit(k, v) for k, v in values.items() if v)
        app.repo.save_budget(replace(budget, limits=limits))
        return True

    _dialog(app, tr("Allowances"), [
        muted(tr("Leave a category empty to set no limit.")), *fields.values()], submit)


def edit_limits(app) -> None:
    budget = app.repo.budget()
    fields = {k: _field(tr(v) + ", €", w.limit_of(budget, k)) for k, v in CATEGORIES.items()}

    def submit():
        values = {k: _number(f) for k, f in fields.items()}
        if any(v is None or v < 0 for v in values.values()):
            return False
        limits = tuple(x for x in budget.limits if x.category not in CATEGORIES)
        limits += tuple(b.Limit(k, v) for k, v in values.items() if v)
        app.repo.save_budget(replace(budget, limits=limits))
        return True

    _dialog(app, tr("Monthly limits"), [
        muted(tr("Leave a category empty to set no limit.")), *fields.values()], submit)


def _recategorise(app, budget: b.Budget, item: b.Movement, category: str):
    def go(e):
        def action():
            rows = list(budget.movements)
            rows[rows.index(item)] = replace(item, category=category)
            app.repo.save_budget(replace(budget, movements=tuple(rows)))
            app.render()

        app.attempt(action)
    return go


_BODIES = {"month": _month, "accounts": _accounts, "invest": _invest, "spending": _spending,
           "split": _split, "sims": _sims, "dates": _dates}


def budget_view(app) -> list[ft.Control]:
    section = getattr(app, "budget_section", "month")

    def choose(name: str):
        def go(e):
            app.budget_section = name
            app.render()
        return go

    # Chips wrap, so five sections still fit a narrow phone.
    tabs = ft.Row(wrap=True, spacing=S, run_spacing=S, controls=[
        ft.Chip(label=ft.Text(tr(label)), leading=ft.Icon(SECTION_ICONS[key], size=18),
                selected=key == section, on_select=choose(key), show_checkmark=False)
        for key, label in SECTIONS.items()
    ])
    return [title(tr("Budget")), tabs, grid(_BODIES[section](app, app.repo.budget()))]


def seed_budget(repo) -> None:
    """Invented figures for the demo."""
    today = date.today()
    repo.save_budget(b.Budget(
        salary=Decimal("1450.00"), holiday=Decimal("1450.00"),
        christmas=Decimal("1450.00"), meal_day=Decimal("9.60"), flex=Decimal("80.00"),
        food=Decimal("260.00"), flex_spending=Decimal("60.00"), other=Decimal("190.00"),
        accounts=(b.Account("main", Decimal("900.00")),
                  b.Account("savings", Decimal("2500.00"))),
        certificates=(b.Certificate("aforro", "F", Decimal("3000.00"),
                                    today.replace(year=today.year - 1, day=1),
                                    Decimal("2.5")),),
        investments=(
            b.Investment("ppr", "Example PPR", Decimal("1500.00"), Decimal("1610.00"), today),
            b.Investment("funds", "Example world fund", Decimal("2000.00"),
                         Decimal("2240.00"), today)),
        movements=tuple(
            b.Movement(today.replace(day=1), Decimal(amount), w.category_of(name), name)
            for name, amount in (("Continente", "84.30"), ("Galp", "60.00"),
                                 ("EDP", "47.15"), ("Farmacia Central", "18.90"),
                                 ("Netflix", "11.99")))
        + tuple(b.Movement((today.replace(day=1) - timedelta(days=1)).replace(day=1),
                           Decimal(amount), w.category_of(name), name)
                for name, amount in (("EDP", "44.80"), ("Netflix", "11.99"))),
        limits=(b.Limit("food", Decimal("250.00")), b.Limit("transport", Decimal("50.00")),
                b.Limit("electricity", Decimal("60.00")), b.Limit("gym", Decimal("35.00")),
                b.Limit("netflix", Decimal("12.00"))),
        history=(b.Snapshot(f"{today.year - 1}-{today.month:02d}", Decimal("7400.00")),),
        payments=(b.Due("Internet", Decimal("35.00"), 8),
                  b.Due("Car insurance", Decimal("240.00"), 15, today.month % 12 + 1)),
    ))
