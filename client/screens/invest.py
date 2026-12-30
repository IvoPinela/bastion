"""Value over time, renting and selling of the selected house (Portugal only).

Charts are Flet canvas shapes. Colour is never the only signal: lines differ in
dash pattern, donut slices are numbered and every chart has its figures in text.
"""

import asyncio
import math
from dataclasses import replace
from datetime import date
from decimal import Decimal

import flet as ft
import flet.canvas as cv

from data.repository import RepositoryError
from i18n import tr
from logic.formatting import money, parse_amount, rate as percent
from logic.invest import (
    CONTRACT_RATES, INE_AVERAGE, MODERATE_RENT, Rental, choose, flows, history,
    payback, projection, rental_years, sale_costs, yields,
)
from logic.loan import instalment, parse_rate
from screens import chart_kit as kit
from screens.common import (
    swatch,
    DECIMAL_KEYBOARD, M, S, TOUCH, XS, card, grid, heading, muted, pair, secondary_button,
    status_line, title,
)

_MONEY = {"prefix": "€ ", "keyboard_type": DECIMAL_KEYBOARD}
CHART_HEIGHT = 180
DONUT = 180
_FIRST_WIDTH = 300
"""Used until the client reports the real width."""

_DONUT_COLORS = (
    ft.Colors.PRIMARY, ft.Colors.TERTIARY, ft.Colors.ERROR, ft.Colors.SECONDARY,
    ft.Colors.OUTLINE, ft.Colors.PRIMARY_CONTAINER, ft.Colors.TERTIARY_CONTAINER,
)
# (colour, dash pattern, legend mark): low, base, high
_LINES = (
    (ft.Colors.ERROR, [2, 4], "┈┈┈"),
    (ft.Colors.PRIMARY, None, "━━━"),
    (ft.Colors.TERTIARY, [10, 5], "╍╍╍"),
)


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


# Editing


def edit_rental(app, rental: Rental) -> None:
    house_id = app.house.id
    finance = app.repo.property(house_id).finance

    def cash(label, value):
        return ft.TextField(label=label, value=f"{value:.2f}" if value else "", **_MONEY)

    def number(label, value):
        return ft.TextField(label=label, value=f"{value.normalize():f}",
                            keyboard_type=DECIMAL_KEYBOARD)

    price = cash(tr("Price paid for the house"), finance.purchase_price)
    bought = ft.TextField(
        label=tr("Bought on (year-month-day)"),
        value=rental.purchase_date.isoformat() if rental.purchase_date else "",
    )
    money_fields = {
        "rent": cash(tr("Monthly rent"), rental.rent),
        "condominium": cash(tr("Condominium a month"), rental.condominium),
        "imi": cash(tr("IMI a year"), rental.imi),
        "insurance": cash(tr("House insurance a year"), rental.insurance),
        "maintenance": cash(tr("Maintenance and repairs a year"), rental.maintenance),
    }
    numbers = {
        "empty_months": (number(tr("Months empty a year"), rental.empty_months), 0, 12),
        "management_rate": (number(tr("Management fee, % of rent"), rental.management_rate),
                            0, 100),
        "tax_rate": (number(tr("IRS rate on the rent, %"), rental.tax_rate), 0, 100),
        "rent_growth": (number(tr("Rent increase a year, %"), rental.rent_growth), -50, 50),
        "appreciation_low": (number(tr("Value change a year, low, %"),
                                    rental.appreciation_low), -50, 50),
        "appreciation_base": (number(tr("Value change a year, base, %"),
                                     rental.appreciation_base), -50, 50),
        "appreciation_high": (number(tr("Value change a year, high, %"),
                                     rental.appreciation_high), -50, 50),
        "sale_tax_rate": (number(tr("Your IRS rate for the sale gain, %"), rental.sale_tax_rate),
                          0, 100),
        "other_return": (number(tr("Return on sale money elsewhere, % a year"),
                                rental.other_return), -50, 50),
    }
    years = ft.TextField(label=tr("Years to look ahead"), value=str(rental.years),
                         keyboard_type=ft.KeyboardType.NUMBER)
    names = {
        "standard": tr("Under 5 years (25%)"),
        "years5": tr("Home lease of 5 to 10 years (15%)"),
        "years10": tr("Home lease of 10 to 20 years (10%)"),
        "years20": tr("Home lease of 20 years or more (5%)"),
        "moderate": tr("Moderate rent up to €2,300, 2026 rule (10%)"),
    }
    contract = ft.Dropdown(
        label=tr("Type of lease"), value=rental.contract,
        options=[ft.DropdownOption(key=k, text=v) for k, v in names.items()],
    )

    def step(heading_text: str, fields: list, opened: bool = False) -> ft.ExpansionTile:
        return ft.ExpansionTile(
            title=ft.Text(heading_text, weight=ft.FontWeight.W_600), expanded=opened,
            maintain_state=True, controls=[ft.Container(padding=S, content=ft.Column(
                tight=True, spacing=M, controls=fields,
                horizontal_alignment=ft.CrossAxisAlignment.STRETCH))],
        )

    empty = numbers["empty_months"][0]
    steps = [
        step(tr("1. The purchase and the rent"),
             [price, bought, money_fields["rent"], empty], True),
        step(tr("2. What the house costs you"),
             [*(money_fields[k] for k in ("condominium", "imi", "insurance", "maintenance")),
              numbers["management_rate"][0]]),
        step(tr("3. Taxes"),
             [contract, numbers["tax_rate"][0], numbers["sale_tax_rate"][0]]),
        step(tr("4. Looking ahead (already filled in)"),
             [*(numbers[k][0] for k in ("rent_growth", "appreciation_low", "appreciation_base",
                                        "appreciation_high", "other_return")), years]),
    ]
    empty.helper = tr("Months a year with no tenant.")
    numbers["management_rate"][0].helper = tr("What an agency charges. 0 if you do it yourself.")
    numbers["sale_tax_rate"][0].helper = tr("The IRS rate on your top income.")
    numbers["other_return"][0].helper = tr("What the sale money could earn, for example a deposit.")

    def picked(e):
        numbers["tax_rate"][0].value = str(CONTRACT_RATES[contract.value])
        app.page.update()

    contract.on_select = picked

    def save(e):
        values = {}
        for name, field in money_fields.items():
            values[name] = parse_amount((field.value or "").strip() or "0")
            field.error = None if values[name] is not None else tr("Enter a number.")
        for name, (field, low, high) in numbers.items():
            found = parse_rate((field.value or "").strip() or "0")
            good = found is not None and low <= found <= high
            values[name] = found if good else None
            field.error = None if good else tr("Use {0} to {1}.", low, high)
        cost = parse_amount((price.value or "").strip() or "0")
        price.error = None if cost is not None else tr("Enter a number.")
        ahead = (years.value or "").strip()
        good = ahead.isdecimal() and 1 <= int(ahead) <= 40
        years.error = None if good else tr("Use {0} to {1}.", 1, 40)
        text = (bought.value or "").strip()
        try:
            when = date.fromisoformat(text) if text else None
            bought.error = (tr("The date cannot be in the future.")
                            if when and when > date.today() else None)
        except ValueError:
            when = None
            bought.error = tr("Use year-month-day, for example 2026-12-31.")
        fields = [price, bought, years, *money_fields.values(),
                  *(f for f, _, _ in numbers.values())]
        if any(f.error for f in fields):
            for tile in steps:  # open the steps that hold a mistake
                if any(getattr(f, "error", None) for f in tile.controls[0].content.controls):
                    tile.expanded = True
            app.page.update()
            return
        try:
            app.repo.save_invest(house_id, Rental(
                purchase_date=when, contract=contract.value, years=int(ahead), **values
            ))
            if cost != finance.purchase_price:
                app.repo.save_finance(house_id, replace(finance, purchase_price=cost))
        except RepositoryError as error:
            app.close_dialog()
            app.notify(str(error))
            return
        app.close_dialog()
        app.render()
        app.notify(tr("Saved."))

    n = {name: field for name, (field, _, _) in numbers.items()}
    app.page.show_dialog(ft.AlertDialog(
        title=ft.Text(tr("Renting figures")), scrollable=True,
        content=ft.Column(
            width=360, tight=True, spacing=M,
            horizontal_alignment=ft.CrossAxisAlignment.STRETCH,
            controls=[muted(tr("You type these. Bastion never connects to your bank.")), *steps],
        ),
        actions=[
            ft.TextButton(tr("Cancel"), height=TOUCH, on_click=lambda e: app.close_dialog()),
            ft.FilledButton(tr("Save"), height=TOUCH, on_click=save),
        ],
    ))


# Charts


class _FadeIn(ft.Container):
    """Appears gently once it is on screen."""

    def did_mount(self):
        super().did_mount()
        self.page.run_task(self._show)

    async def _show(self):
        await asyncio.sleep(0.05)
        self.opacity = 1
        try:
            self.update()
        except RuntimeError:  # the screen was replaced meanwhile
            pass


def _fade(content: ft.Control) -> ft.Control:
    return _FadeIn(content=content, opacity=0, animate_opacity=400)


def _canvas(draw, label: str, height: int = CHART_HEIGHT) -> ft.Control:
    """``draw(width, height)`` returns the shapes; they follow the real width."""

    def resized(e):
        e.control.shapes = draw(e.width, e.height)
        e.control.update()

    return _fade(ft.Semantics(label=label, content=cv.Canvas(
        shapes=draw(_FIRST_WIDTH, height), height=height, on_resize=resized,
    )))


def _stroke(color, width=3, dash=None) -> ft.Paint:
    return ft.Paint(color=color, stroke_width=width, stroke_dash_pattern=dash,
                    style=ft.PaintingStyle.STROKE)


def _scale(values, height: float):
    """Value to y, on a scale that always includes zero."""
    top = float(max(max(values), 0))
    bottom = float(min(min(values), 0))
    span = (top - bottom) or 1.0
    return lambda v: 2 + (height - 4) * (top - float(v)) / span


def _path(points, paint, closed=False):
    elements = [cv.Path.MoveTo(*points[0]), *(cv.Path.LineTo(*p) for p in points[1:])]
    if closed:
        elements.append(cv.Path.Close())
    return cv.Path(elements, paint=paint)


def line_chart_shapes(lines, width: float, height: float, band=None) -> list:
    """``lines`` are ((x, value) points, colour, dash). ``band`` is (low, high) points."""
    every = [p for points, _, _ in lines for p in points]
    if width <= 0 or not every:
        return []
    first = float(min(x for x, _ in every))
    span = float(max(x for x, _ in every)) - first or 1.0
    y = _scale([v for _, v in every], height)

    def place(points):
        return [(width * (float(x) - first) / span, y(v)) for x, v in points]

    shapes: list = [cv.Line(0, y(0), width, y(0),
                            paint=ft.Paint(color=ft.Colors.OUTLINE_VARIANT, stroke_width=1))]
    if band:
        low, high = band
        shapes.append(_path(
            place(low) + place(high)[::-1],
            ft.Paint(color=ft.Colors.with_opacity(0.18, ft.Colors.PRIMARY),
                     style=ft.PaintingStyle.FILL),
            closed=True,
        ))
    shapes += [_path(place(points), _stroke(color, dash=dash))
               for points, color, dash in lines if len(points) > 1]
    return shapes


def bar_shapes(values: list[Decimal], width: float, height: float) -> list:
    if width <= 0 or not values:
        return []
    y = _scale(values, height)
    step = width / len(values)
    shapes: list = [
        cv.Rect(
            i * step + step * 0.15, min(y(v), y(0)), step * 0.7, abs(y(v) - y(0)),
            border_radius=3,
            paint=ft.Paint(color=ft.Colors.PRIMARY if v >= 0 else ft.Colors.ERROR),
        )
        for i, v in enumerate(values)
    ]
    shapes.append(cv.Line(0, y(0), width, y(0),
                          paint=ft.Paint(color=ft.Colors.OUTLINE, stroke_width=1)))
    return shapes


def donut_shapes(parts: list[Decimal], width: float, height: float) -> list:
    """One ring slice per part, clockwise from the top, numbered from 1."""
    total = sum(parts)
    size = min(width, height) - 32
    if not total or size <= 0:
        return []
    left, top = (width - size) / 2, (height - size) / 2
    angle = -math.pi / 2
    shapes: list = []
    for i, value in enumerate(parts):
        sweep = 2 * math.pi * float(value / total)
        gap = 0.02 if sweep > 0.08 else 0
        shapes.append(cv.Arc(left, top, size, size, angle + gap / 2, sweep - gap,
                             paint=_stroke(_DONUT_COLORS[i % len(_DONUT_COLORS)], 24)))
        if sweep > 0.25:  # room for the number
            middle = angle + sweep / 2
            radius = size / 2 + 20
            shapes.append(cv.Text(
                width / 2 + radius * math.cos(middle), height / 2 + radius * math.sin(middle),
                str(i + 1), alignment=ft.Alignment.CENTER,
                style=ft.TextStyle(size=12, color=ft.Colors.ON_SURFACE),
            ))
        angle += sweep
    return shapes


def _cells(*values: str, header: bool = False) -> ft.Row:
    return ft.Row(spacing=XS, controls=[
        ft.Text(value, expand=True, size=12, weight=ft.FontWeight.W_600 if header else None,
                text_align=ft.TextAlign.START if i == 0 else ft.TextAlign.END)
        for i, value in enumerate(values)
    ])


def _legend(mark: str, color: str, text: str) -> ft.Row:
    return ft.Row(spacing=S, controls=[
        *([ft.Text(mark.split()[0])] if mark[:1].isdigit() else []),
        swatch(color, mark),
        ft.Text(text, expand=True, size=13),
    ])


def _sample(count: int) -> list[int]:
    """At most about six year numbers out of ``count``, ending with the last."""
    step = max(1, math.ceil(count / 6))
    return sorted(range(count, 0, -step))


# Cards


def _value_card(app, rental, price, value_now, typed_value, past, paths) -> ft.Control:
    ahead = [[(Decimal(n), v) for n, v in enumerate(path)] for path in paths]
    band = ([min(p, key=lambda q: q[1]) for p in zip(*ahead)],
            [max(p, key=lambda q: q[1]) for p in zip(*ahead)])
    source = (
        tr("Value from the Property screen; the past is drawn as a steady rate.")
        if typed_value
        else tr("Estimate: the price moved by the INE House Price Index since the purchase.")
    )
    names = (tr("Low"), tr("Base"), tr("High"))
    rates = (rental.appreciation_low, rental.appreciation_base, rental.appreciation_high)
    table = [_cells("", *names, header=True)]
    table += [_cells(tr("Year {0}", n), *(money(p[n]) for p in paths))
              for n in _sample(rental.years)]
    def said(year, values):
        past_value, base = values[0], values[2]
        if year < 0:
            return tr("In {0} it was worth about {1}.", date.today().year + year,
                      money(past_value))
        if not year:
            return tr("Today it is worth about {0}: {1} more than you paid.",
                      money(value_now), money(value_now - price))
        return tr("In {0} it could be worth about {1}, between {2} and {3}.",
                  date.today().year + year, money(base), money(values[1]), money(values[3]))

    series = [(tr("From purchase to today"), past, ft.Colors.ON_SURFACE_VARIANT, None, "━")]
    series += [(tr("{0}: {1} a year", name, percent(r)), points, color, dash, mark)
               for name, r, points, (color, dash, mark) in zip(names, rates, ahead, _LINES)]
    return card(
        *kit.question(tr("How much could my house be worth?"), tr("Estimated value over time")),
        muted(tr("Estimated value today")),
        ft.Text(money(value_now), size=30, weight=ft.FontWeight.W_700),
        muted(source),
        pair(tr("Price paid for the house"), money(price)),
        pair(tr("Change since purchase"), money(value_now - price)),
        *kit.line_chart(
            series, tr("Line chart of the estimated value. The table below has the figures."),
            band=band, selected=rental.years, sentence=said,
        ),
        *table,
        muted(tr("Low: prices stop. Base: European Central Bank inflation target (2%). High: "
                 "INE average 2016-2025 ({0}). Past growth is not a forecast; prices can fall.",
                 percent(INE_AVERAGE))),
        secondary_button(tr("Edit figures"), lambda e: edit_rental(app, rental),
                         ft.Icons.EDIT_OUTLINED),
    )


def _cash_card(app, rental, first, monthly_loan, value_now, invested) -> ft.Control:
    def row(label, value):
        return _cells(label, money((value / 12).quantize(Decimal("0.01"))), money(value))

    found = yields(rental, value_now)
    back = payback(invested, first.operating)
    rows: list[ft.Control] = [
        *kit.question(tr("Does renting pay for itself?"), tr("If you rent it out")),
        kit.answer(
            tr("Yes: about {0} is left over each month, after costs, tax and loan.",
               money((first.cash / 12).quantize(Decimal("0.01"))))
            if first.cash >= 0 else
            tr("No: you would add about {0} each month from your pocket.",
               money((-first.cash / 12).quantize(Decimal("0.01"))))),
        muted(tr("Cash flow a month, first year")),
        ft.Text(money((first.cash / 12).quantize(Decimal("0.01"))), size=30,
                weight=ft.FontWeight.W_700),
        _cells("", tr("Per month"), tr("Per year"), header=True),
        row(tr("Rent received"), first.rent),
        row(tr("Running costs"), -first.costs),
        row(tr("IRS on the rent ({0})", percent(rental.tax_rate)), -first.tax),
        row(tr("Profit after tax"), first.operating),
        row(tr("Loan payments"), -first.loan),
        row(tr("Cash flow"), first.cash),
    ]
    if monthly_loan:
        rows.append(pair(tr("Loan instalment with insurance"), money(monthly_loan)))
    rows += [
        muted(tr("Yield: what the rent gives each year, as a share of the value of the house.")),
        pair(tr("Gross yield"), percent(found[0]) if found else "-"),
        pair(tr("Net yield after IRS"), percent(found[1]) if found else "-"),
        pair(tr("Total invested"), money(invested)),
        pair(tr("Years to recover the investment"), f"{back}" if back else tr("Never")),
        muted(tr("Yields are on today's value. Years to recover use profit after tax, before "
                 "the loan.")),
    ]
    if rental.contract == "moderate" and rental.rent > MODERATE_RENT:
        rows.append(status_line(
            ft.Icons.WARNING_AMBER,
            tr("The rent is above the moderate limit: the 10% rate does not apply."),
            ft.Colors.ERROR,
        ))
    rows.append(secondary_button(
        tr("Edit figures"), lambda e: edit_rental(app, rental), ft.Icons.EDIT_OUTLINED))
    return card(*rows)


def _donut_card(first) -> ft.Control:
    items = [
        (tr("Loan payments"), first.loan),
        (tr("IRS on rent"), first.tax),
        (tr("Condominium"), first.condominium),
        (tr("Property tax (IMI)"), first.imi),
        (tr("Home insurance"), first.insurance),
        (tr("Maintenance"), first.maintenance),
        (tr("Management"), first.management),
    ]
    items = [(name, value) for name, value in items if value > 0]
    total = sum((v for _, v in items), Decimal("0.00"))
    rows: list[ft.Control] = kit.question(
        tr("What eats the rent?"), tr("Where the money goes, first year"))
    if not total:
        return card(*rows, muted(tr("No expenses to show.")))
    biggest, most = max(items, key=lambda item: item[1])
    rows.append(kit.answer(tr("The biggest cost is {0}: {1} of {2} a year.",
                              biggest.lower(), money(most), money(total))))
    rows.append(_canvas(
        lambda w, h: donut_shapes([v for _, v in items], w, h),
        tr("Donut chart of the yearly expenses. The list below has the figures."), DONUT,
    ))
    rows += [
        _legend(f"{i} ●", _DONUT_COLORS[(i - 1) % len(_DONUT_COLORS)],
                f"{name}: {money(value)} ({value / total:.0%})")
        for i, (name, value) in enumerate(items, 1)
    ]
    rows.append(pair(tr("Per year"), money(total)))
    return card(*rows)


def _years_cards(years) -> list[ft.Control]:
    cash = [y.flows.cash for y in years]
    total = [(Decimal(0), Decimal(0)), *((Decimal(y.number), y.cumulative) for y in years)]
    picked = _sample(len(years))
    short_years = sum(1 for value in cash if value < 0)
    bars = card(
        *kit.question(tr("How much is left each year?"), tr("Cash flow each year")),
        kit.answer(
            tr("Every year leaves money over, about {0} in the first.", money(cash[0]))
            if not short_years else
            tr("In {0} of {1} years you have to add money; the first year is {2}.",
               short_years, len(cash), money(cash[0]))),
        _canvas(lambda w, h: kit.year_bar_shapes(cash, w, h),
                tr("Bar chart of the yearly cash flow. The table below has the figures."), 200),
        muted(tr("Above the line: money left over. Below: money you add.")),
        *[_cells(tr("Year {0}", n), money(cash[n - 1])) for n in picked],
    )

    def said(year, values):
        if values[0] >= 0:
            return tr("By {0} renting will have left you {1} in total.",
                      date.today().year + year, money(values[0]))
        return tr("By {0} you will have added {1} in total.",
                  date.today().year + year, money(-values[0]))

    line = card(
        *kit.question(tr("How much do I gain in total?"), tr("Profit added up")),
        *kit.line_chart(
            [(tr("Added up"), total, ft.Colors.PRIMARY, None, "━")],
            tr("Line chart of the added up cash flow. The table below has the figures."),
            sentence=said,
        ),
        muted(tr("Cash flow after tax and loan, without the value of the house.")),
        _cells("", tr("Added up"), tr("Loan owed"), header=True),
        *[_cells(tr("Year {0}", n), money(years[n - 1].cumulative), money(years[n - 1].balance))
          for n in picked],
    )
    return [bars, line]


def _choice_card(rental, choices, fee, tax, capital, value_now) -> ft.Control:
    """``choices`` holds the low, base and high lists."""
    base = choices[1]
    last = base[-1]
    verdict = (
        tr("Base case: renting ends {0} ahead after {1} years.",
           money(last.difference), rental.years)
        if last.difference > 0
        else tr("Base case: selling now ends {0} ahead after {1} years.",
                money(-last.difference), rental.years)
    )
    lines = [
        ([(Decimal(n), c.difference) for n, c in enumerate(found, 1)], color, dash)
        for found, (color, dash, _) in zip(choices, _LINES)
    ]
    names = (tr("Low"), tr("Base"), tr("High"))

    def ahead_by(year, values):
        words = (tr("In {0}, in the base case, renting is ahead by {1}.") if values[1] >= 0
                 else tr("In {0}, in the base case, selling now is ahead by {1}."))
        return words.replace("{0}", str(date.today().year + year)).replace(
            "{1}", money(abs(values[1])))

    return card(
        *kit.question(tr("Is it better to rent or to sell now?"), tr("Rent or sell")),
        pair(tr("Sale price today"), money(value_now)),
        pair(tr("Agency fee"), money(-fee)),
        pair(tr("IRS on the gain (estimate)"), money(-tax)),
        pair(tr("Loan to repay"), money(-capital)),
        pair(tr("Left if you sell now"), money(value_now - fee - tax - capital)),
        ft.Text(verdict, weight=ft.FontWeight.W_600),
        muted(tr("Renting minus selling now. Above zero, renting is ahead.")),
        *kit.line_chart(
            [(name, points, color, dash, mark)
             for name, (points, color, dash), (_, _, mark) in zip(names, lines, _LINES)],
            tr("Line chart of renting against selling. The table below has the figures."),
            sentence=ahead_by,
        ),
        _cells("", tr("Sell now"), tr("Rent, then sell"), header=True),
        *[_cells(tr("Year {0}", n), money(base[n - 1].sell_now),
                 money(base[n - 1].rent_then_sell)) for n in _sample(rental.years)],
        muted(tr("Half of the gain is taxed at your rate. The inflation coefficient and the "
                 "reinvestment exemption are not included. Sale money earns {0} a year.",
                 percent(rental.other_return))),
    )


def _rules_card() -> ft.Control:
    return card(
        heading(tr("Tax rules used (checked 30 December 2026)")),
        muted(tr("IRS Code art. 72: 25% on home rents; 15%, 10% or 5% for permanent home "
                 "leases of at least 5, 10 or 20 years.")),
        muted(tr("Art. 41: costs paid to obtain the rent are deducted, including condominium, "
                 "IMI and repairs. Loan interest, furniture and appliances are not.")),
        muted(tr("Decree-Law 97/2026: 10% for rents up to €2,300 from 2026. The 2027 State "
                 "Budget, approved and signed, ends it from 2027; the Constitutional Court is "
                 "reviewing it, the Government says it will not apply it, and older leases may "
                 "keep it. Confirm with the tax office.")),
        muted(tr("Not included: adding the rent to your other income, withholding, losses "
                 "carried forward and extra reductions for lowering the rent.")),
        secondary_button(tr("IRS rates (official)"), None, ft.Icons.OPEN_IN_NEW,
                         url="https://info.portaldasfinancas.gov.pt/pt/informacao_fiscal/"
                             "codigos_tributarios/cirs_rep/Pages/irs72.aspx"),
        secondary_button(tr("INE house prices"), None, ft.Icons.OPEN_IN_NEW,
                         url="https://www.ine.pt"),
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
