"""The figures of a house as an Excel workbook or a PDF report."""

from datetime import date
from decimal import Decimal

from i18n import tr
from logic.export import Formula, pdf, xlsx
from logic.formatting import date_text, money, rate
from logic.loan import plan
from logic.outlook import equity, my_part

ZERO = Decimal("0.00")


def _data(app) -> dict:
    repo, house_id = app.repo, app.house.id
    found = repo.property(house_id)
    loan = repo.loan(house_id)
    works = repo.summary(house_id).house.spent.total
    rental = repo.invest(house_id)
    valuation = found.valuation(works)
    rate = rental.appreciation_low if rental else Decimal("2")
    schedule = (plan(loan.capital, loan.annual_rate, loan.months)
                if loan and loan.capital else None)
    return {
        "name": app.house.name, "found": found, "loan": loan, "plan": schedule,
        "works": works, "valuation": valuation, "rate": rate,
        "years": equity(valuation.value, rate, schedule.balances() if schedule else [ZERO])
        if valuation.value else [],
        "expenses": sorted(repo.list_expenses(house_id), key=lambda e: e.spent_on),
        "condo": repo.condo_works(house_id), "factors": repo.factors(house_id),
    }


def workbook(app) -> bytes:
    d = _data(app)
    finance, factors = d["found"].finance, d["factors"]
    median = factors.median_price_m2 or finance.reference_price_m2
    value = [
        [tr("Item"), tr("Value")],
        [tr("Area, m²"), finance.area_m2],
        [tr("Price per m²"), median],
        [tr("Adjustment, %"), factors.adjustment],
        [tr("Building"), Formula("ROUND(B2*B3*(1+B4/100),2)")],
        [tr("Land, m²"), factors.land_m2],
        [tr("Land price per m²"), factors.land_price_m2],
        [tr("Land"), Formula("ROUND(B6*B7,2)")],
        [tr("Attic, m²"), factors.attic_m2],
        [tr("Attic price per m², €"), factors.attic_price_m2],
        [tr("Attic"), Formula("ROUND(B9*B10,2)")],
        [tr("Surrounding area, m²"), factors.outdoor_m2],
        [tr("Surrounding area price per m², €"), factors.outdoor_price_m2],
        [tr("Surrounding area"), Formula("ROUND(B12*B13,2)")],
        [tr("Estimate with land"), Formula("B5+B8+B11+B14")],
        [],
        [tr("Purchase price"), finance.purchase_price],
        [tr("Purchase costs"), finance.purchase_costs],
        [tr("Works"), d["works"]],
        [tr("Total invested"), Formula("B17+B18+B19")],
    ]
    growth = [[tr("Yearly growth, %"), d["rate"]], [],
              [tr("Year"), tr("Value"), tr("Owed to the bank"), tr("Yours")]]
    for row, year in enumerate(d["years"], 4):
        now = d["valuation"].value
        growth.append([year.number, Formula(f"ROUND({now}*(1+$B$1/100)^A{row},2)"),
                       year.debt, Formula(f"B{row}-C{row}")])
    loan_rows = [[tr("Month"), tr("Interest"), tr("Capital repaid"), tr("Capital still owed")]]
    if d["plan"]:
        loan = d["loan"]
        loan_rows = [
            [tr("Capital still owed"), loan.capital], [tr("Annual rate"), loan.annual_rate],
            [tr("Instalment"), d["plan"].instalment], [], *loan_rows,
        ]
        previous, last = "$B$1", len(d["plan"].schedule)
        for number in range(1, last + 1):
            row = len(loan_rows) + 1
            repaid = (Formula(f"{previous}") if number == last
                      else Formula(f"MIN({previous},$B$3-B{row})"))
            loan_rows.append([number, Formula(f"ROUND({previous}*$B$2/1200,2)"), repaid,
                              Formula(f"{previous}-C{row}")])
            previous = f"D{row}"
    spent = [[tr("Date"), tr("Supplier"), tr("Before VAT"), tr("VAT"), tr("Total")]]
    for e in d["expenses"]:
        row = len(spent) + 1
        spent.append([date_text(e.spent_on), e.supplier, e.net, e.vat,
                      Formula(f"C{row}+D{row}")])
    if d["expenses"]:
        end = len(spent)
        spent.append([tr("Total"), "", Formula(f"SUM(C2:C{end})"), Formula(f"SUM(D2:D{end})"),
                      Formula(f"SUM(E2:E{end})")])
    condo = [[tr("Work"), tr("Year"), tr("State"), tr("Total cost"), tr("Your share, %"),
              tr("Your part"), tr("Month"), tr("How many people or flats pay")]]
    for w in d["condo"]:
        row = len(condo) + 1
        # Same rule as my_part: the share if it is known, else an equal split.
        part = Formula(f"IF(E{row}>0,ROUND(D{row}*E{row}/100,2),"
                       f"IF(H{row}>0,ROUND(D{row}/H{row},2),0))")
        condo.append([w.title, w.year, tr("Done") if w.done else tr("Planned"), w.total_cost,
                      w.share_rate, part, w.month or "", w.payers])
    return xlsx([
        (tr("Value"), value), (tr("Growth"), growth), (tr("Loan"), loan_rows),
        (tr("Expenses"), spent), (tr("Condominium"), condo),
    ])


def report(app) -> bytes:
    d = _data(app)
    finance, valuation = d["found"].finance, d["valuation"]
    sections = [(tr("Value"), [
        f"{tr('Purchase price')}: {money(finance.purchase_price)}",
        f"{tr('Works')}: {money(d['works'])}",
        f"{tr('Total invested')}: {money(valuation.invested)}",
        f"{tr('Estimated value')}: {money(valuation.value) if valuation.value else '-'}",
    ])]
    if d["years"]:
        sections.append((tr("What is yours over time"), [
            f"{tr('Year')} {y.number}: {tr('Value')} {money(y.value)} - "
            f"{tr('Owed to the bank')} {money(y.debt)} = {tr('Yours')} {money(y.yours)}"
            for y in d["years"]
        ]))
    if d["plan"]:
        sections.append((tr("Home loan"), [
            f"{tr('Capital still owed')}: {money(d['loan'].capital)}",
            f"{tr('Annual rate')}: {rate(d['loan'].annual_rate, 3)}",
            f"{tr('Instalment')}: {money(d['plan'].instalment)}",
            f"{tr('Interest still to pay')}: {money(d['plan'].interest)}",
        ]))
    if d["condo"]:
        sections.append((tr("Condominium works"), [
            f"{f'{w.month:02d}/' if w.month else ''}{w.year} {w.title}: "
            f"{money(w.total_cost)} - {tr('Your part')} "
            f"{money(my_part(w.total_cost, w.share_rate, w.payers))}" for w in d["condo"]
        ]))
    if d["expenses"]:
        sections.append((tr("Expenses"), [
            f"{date_text(e.spent_on)}  {e.supplier[:40]}  {money(e.total)}"
            for e in d["expenses"]
        ]))
    sections.append(("", [tr("Estimates, not tax or investment advice."),
                          date_text(date.today())]))
    return pdf(f"Bastion - {d['name']}", sections)
