"""Outlook: price per m² and land, what is yours over time, condominium works, export."""

from dataclasses import replace
from datetime import date
from decimal import Decimal

import flet as ft

from data.outlook import CondoWork
from data.repository import RepositoryError
from i18n import tr
from logic.formatting import figure, money, parse_amount
from logic.loan import parse_rate
from logic.loan import instalment
from logic.outlook import estimate, my_part
from logic.stress import balances_of, timeline
from screens import chart_kit as kit
from screens.common import (
    DECIMAL_KEYBOARD, M, TOUCH, card, grid, heading, muted, pair, secondary_button,
)
from screens.outlook_charts import bank_card, euribor_card, growth_card
from screens.news import news_cards
from screens.report import report, workbook

ZERO = Decimal("0.00")
# INE publishes the median price per m² by municipality here.
INE_URL = "https://www.ine.pt"


def seed_outlook(repo, house_id) -> None:
    """Invented figures for the demo."""
    from data.outlook import Factors

    repo.save_factors(house_id, Factors(median_price_m2=Decimal("2000.00"),
                                        median_source=tr("Demo figure")))
    year = date.today().year
    for title, when, month, done, total, share, payers in (
        (tr("Roof repair"), year - 1, 5, True, "18000", "8.5", 12),
        (tr("External insulation (ETICS)"), year + 1, 9, False, "64000", "8.5", 12),
    ):
        repo.add_condo_work(house_id, CondoWork(
            None, title, when, done, Decimal(total), Decimal(share),
            month=month, payers=payers))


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


def _number(field, parse=parse_amount) -> Decimal | None:
    value = parse((field.value or "").strip() or "0")
    field.error = None if value is not None else tr("Enter a number.")
    return value


def _field(label: str, value) -> ft.TextField:
    return ft.TextField(label=label, value=str(value) if value else "",
                        keyboard_type=DECIMAL_KEYBOARD)


def edit_factors(app, factors, is_house: bool) -> None:
    house_id = app.house.id
    median = _field(tr("Median price per m² of the area, €"), factors.median_price_m2)
    source = ft.TextField(label=tr("Where it comes from, and the quarter"),
                          value=factors.median_source)
    adjustment = _field(tr("Adjustment for this home, % (can be negative)"), factors.adjustment)
    land = _field(tr("Land, m²"), factors.land_m2)
    land_price = _field(tr("Land price per m², €"), factors.land_price_m2)
    attic = _field(tr("Attic, m²"), factors.attic_m2)
    attic_price = _field(tr("Attic price per m², €"), factors.attic_price_m2)
    outdoor = _field(tr("Surrounding area, m²"), factors.outdoor_m2)
    outdoor_price = _field(tr("Surrounding area price per m², €"), factors.outdoor_price_m2)
    median.helper = tr("The middle sale price in your area. See the INE website.")
    adjustment.helper = tr("Higher if your home is better than usual, lower if worse.")
    attic.helper = tr("0 if there is none. It is usually worth less than the living area.")
    outdoor.helper = tr("Yard, garden or terrace around the home. 0 if there is none.")

    def submit():
        values = [_number(median), _number(adjustment, parse_rate),
                  _number(land), _number(land_price)]
        extras = [_number(f) for f in (attic, attic_price, outdoor, outdoor_price)]
        if any(v is None for v in extras):
            return False
        if any(v is None for v in values) or not -90 <= values[1] <= 200:
            adjustment.error = tr("Use -90 to 200.")
            return False
        app.repo.save_factors(house_id, replace(
            factors, median_price_m2=values[0], adjustment=values[1], land_m2=values[2],
            land_price_m2=values[3], median_source=(source.value or "").strip()[:200],
            attic_m2=extras[0], attic_price_m2=extras[1], outdoor_m2=extras[2],
            outdoor_price_m2=extras[3]))
        return True

    fields = [median, source, adjustment]
    if is_house or factors.land_m2:
        fields += [land, land_price]
    fields += [attic, attic_price, outdoor, outdoor_price]
    _dialog(app, tr("Price factors"), fields, submit)


def _factors_card(app, found) -> ft.Control:
    factors = app.repo.factors(app.house.id)
    profile, finance = found.profile, found.finance
    is_house = profile.property_type in ("house", "land")
    median = factors.median_price_m2 or finance.reference_price_m2
    building, land = estimate(finance.area_m2, median, factors.adjustment,
                              factors.land_m2, factors.land_price_m2)
    kind = {"house": tr("House with its own land"), "apartment": tr("Apartment"),
            "land": tr("Land")}.get(profile.property_type, tr("Type not set"))
    rows: list[ft.Control] = [
        heading(tr("Price per m²")),
        pair(tr("Type of home"), kind),
        pair(tr("Area, m²"), f"{figure(finance.area_m2)}" if finance.area_m2 else "-"),
        pair(tr("Median price per m²"), money(median) if median else "-"),
    ]
    if factors.median_source:
        rows.append(muted(factors.median_source))
    if factors.adjustment:
        rows.append(pair(tr("Adjustment, %"), f"{figure(factors.adjustment)}%"))
    rows.append(pair(tr("Building"), money(building)))
    if factors.land_m2:
        rows.append(pair(tr("Land"), money(land)))
    total = building + land
    for name, size, price in (
        (tr("Attic"), factors.attic_m2, factors.attic_price_m2),
        (tr("Surrounding area"), factors.outdoor_m2, factors.outdoor_price_m2),
    ):
        if size:
            worth = estimate(ZERO, ZERO, ZERO, size, price)[1]
            total += worth
            rows.append(pair(f"{name} ({size.normalize():f} m²)", money(worth)))
    rows += [
        ft.Text(money(total), size=28, weight=ft.FontWeight.W_700),
        muted(tr("An apartment and a house sell at different prices per m², and land counts "
                 "apart. Use the figure for your kind of home and area.")),
        secondary_button(tr("Edit factors"), lambda e: edit_factors(app, factors, is_house),
                         ft.Icons.TUNE),
        ft.TextButton(tr("Open INE (official statistics)"), icon=ft.Icons.OPEN_IN_NEW,
                      height=TOUCH, url=INE_URL),
    ]
    return card(*rows)


def add_work(app) -> None:
    house_id = app.house.id
    name = ft.TextField(label=tr("Work, for example roof or facade"), autofocus=True)
    state = ft.Dropdown(label=tr("State"), value="done", options=[
        ft.DropdownOption(key="done", text=tr("Done")),
        ft.DropdownOption(key="planned", text=tr("Planned")),
    ])
    month = ft.Dropdown(label=tr("Month it was or will be done"), value="0", options=[
        ft.DropdownOption(key="0", text=tr("Not sure")),
        *[ft.DropdownOption(key=str(n), text=f"{n:02d}") for n in range(1, 13)],
    ])
    year = ft.TextField(label=tr("Year"), value=str(date.today().year),
                        keyboard_type=ft.KeyboardType.NUMBER)
    total = _field(tr("Total cost of the building work, €"), "")
    payers = ft.TextField(label=tr("How many people or flats pay"),
                          keyboard_type=ft.KeyboardType.NUMBER,
                          helper=tr("Splits the cost equally. Used only if you leave your share empty."))
    share = _field(tr("Your share (permilage ÷ 10), %"), "")
    share.helper = tr("From the condominium minutes. Example: 85 permilage is 8.5.")

    def submit():
        cost, rate = _number(total), _number(share, parse_rate)
        when = (year.value or "").strip()
        people = (payers.value or "").strip() or "0"
        name.error = None if (name.value or "").strip() else tr("Enter a name.")
        year.error = (None if when.isdecimal() and 1900 <= int(when) <= 2200
                      else tr("Enter a number."))
        payers.error = (None if people.isdecimal() and int(people) <= 10000
                        else tr("Enter a number."))
        if rate is not None and not 0 <= rate <= 100:
            share.error = tr("Use 0 to 100.")
        if not payers.error and not share.error and not int(people) and not rate:
            payers.error = tr("Say how many pay, or give your share.")
        if any(f.error for f in (name, year, total, share, payers)):
            return False
        app.repo.add_condo_work(house_id, CondoWork(
            None, name.value.strip()[:120], int(when), state.value == "done", cost, rate,
            month=int(month.value or 0), payers=int(people)))
        return True

    _dialog(app, tr("Condominium work"),
            [name, state, month, year, total, payers, share], submit)


def work_when(work) -> str:
    return f"{work.month:02d}/{work.year}" if work.month else str(work.year)


def _condo_card(app) -> ft.Control:
    house_id = app.house.id
    works = app.repo.condo_works(house_id)
    rows: list[ft.Control] = [heading(tr("Condominium works"))]
    if not works:
        rows.append(muted(tr("Type each work: what, when, the total cost and how many pay.")))

    def delete(work):
        def go(e):
            def action():
                app.repo.delete_condo_work(house_id, work.id)
                app.render()
            app.attempt(action)
        return go

    planned = ZERO
    for w in works:
        part = my_part(w.total_cost, w.share_rate, w.payers)
        planned += ZERO if w.done else part
        line = f"{money(w.total_cost)} · {tr('Your part')} {money(part)}"
        if w.payers:
            line += f" · {tr('{0} pay', w.payers)}"
        rows.append(ft.Row(controls=[
            ft.Icon(ft.Icons.CHECK_CIRCLE_OUTLINE if w.done else ft.Icons.SCHEDULE, size=20),
            ft.Column(expand=True, tight=True, spacing=0, controls=[
                ft.Text(f"{work_when(w)} · {w.title}"), muted(line),
            ]),
            ft.IconButton(ft.Icons.DELETE_OUTLINE, tooltip=tr("Delete"), width=TOUCH,
                          height=TOUCH, on_click=delete(w)),
        ]))
    if planned:
        rows.append(pair(tr("Still to pay, your part"), money(planned)))
    rows.append(secondary_button(tr("Add work"), lambda e: add_work(app), ft.Icons.ADD))
    return card(*rows)


def _export_card(app) -> ft.Control:
    def save(kind: str, build):
        def go(e):
            async def run() -> None:
                try:
                    data = build(app)
                    name = "".join(c for c in app.house.name if c.isalnum() or c in " -_")
                    await app.picker.save_file(
                        file_name=f"Bastion {name.strip() or 'house'}.{kind}",
                        file_type=ft.FilePickerFileType.CUSTOM, allowed_extensions=[kind],
                        src_bytes=data,
                    )
                except RepositoryError as error:
                    app.notify(str(error))
                    return
                app.notify(tr("File created."))

            app.page.run_task(run)
        return go

    return card(
        heading(tr("Export")),
        muted(tr("Excel keeps the formulas, so you can change the figures and recalculate.")),
        secondary_button(tr("Download Excel"), save("xlsx", workbook), ft.Icons.TABLE_VIEW),
        secondary_button(tr("Download PDF"), save("pdf", report), ft.Icons.PICTURE_AS_PDF),
    )


def _top(app, found) -> ft.Control:
    repo, house_id = app.repo, app.house.id
    factors = repo.factors(house_id)
    value = found.valuation(repo.summary(house_id).house.spent.total).value

    def figures(e):
        edit_factors(app, factors, found.profile.property_type in ("house", "land"))

    if not value:
        return kit.summary(
            tr("Estimated value"), "-",
            tr("Type the area of the house and the price per m² of your area."),
            action=(tr("Add my figures"), figures))
    loan, rental = repo.loan(house_id), repo.invest(house_id)
    rate = rental.appreciation_low if rental else Decimal("2")
    later = timeline(value, rate, balances_of(loan))[10]
    facts = [pair(tr("Estimated value today"), money(value))]
    if loan and loan.capital:
        facts.append(pair(tr("Instalment"),
                          money(instalment(loan.capital, loan.annual_rate, loan.months))))
    return kit.summary(
        tr("Yours in 10 years, cautious scenario"), money(later.yours),
        tr("If prices grow {0}% a year, the house would be worth {1} and you would owe {2}.",
           f"{figure(rate)}", money(later.value), money(later.debt)),
        facts, (tr("Change my figures"), figures))


def outlook_view(app) -> list[ft.Control]:
    found = app.repo.property(app.house.id)
    return [ft.Column(tight=True, spacing=M,
                      horizontal_alignment=ft.CrossAxisAlignment.STRETCH, controls=[
        _top(app, found),
        kit.fold(app, "out_scenarios", tr("What could happen"),
                 [grid([growth_card(app, found), euribor_card(app)])],
                 tr("Scenarios to try. None is a forecast."), opened=True),
        kit.fold(app, "out_figures", tr("My figures"),
                 [grid([_factors_card(app, found), bank_card(app)])],
                 tr("Price per m², land, attic and the loan.")),
        kit.fold(app, "out_condo", tr("Condominium"), [_condo_card(app)],
                 tr("Building works, when they were done and your part.")),
        kit.fold(app, "out_news", tr("News and Euribor today"), [grid(news_cards(app))]),
        kit.fold(app, "out_export", tr("Export"), [_export_card(app)], tr("Excel or PDF.")),
        kit.words(app, "out_words", [
            (tr("Scenario"), tr("An example of what could happen, not a promise.")),
            (tr("Median price per m²"),
             tr("Half of the homes sold for more, half for less, for each square metre.")),
            (tr("Permilage"), tr("Your slice of the building, out of 1000.")),
            ("Euribor", tr("A market rate that changes. The bank updates yours at each review.")),
        ]),
    ])]
