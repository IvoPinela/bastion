"""Invented data, so every screen has something to show. Not real expenses."""

from datetime import date, timedelta
from decimal import Decimal as D

from attachment import Attachment, Kind
from core.money import compute_vat
from i18n import tr
from data.memory import InMemoryRepository
from core.finance import Finance
from data.models import Comparable, FixedCost, Payment, Profile
from data.models import LineKind, NewExpense, NewLine
from logic.forms import ExpenseForm, LineForm
from screens.budget import seed_budget
from screens.invest import seed_invest
from screens.loan import seed_loan
from screens.outlook import seed_outlook
from screens.tenants import seed_tenants
from screens.timeline import seed_timeline
from logic.agenda import Reminder
from screens.plan import seed_plan
from screens.security import seed_security


def demo_repository(today: date | None = None) -> InMemoryRepository:
    today = today or date.today()
    repo = InMemoryRepository()
    repo.is_demo = True

    home = repo.add_house(tr("Oak Street house"), D("18000"))
    cottage = repo.add_house(tr("Lake cottage"), D("5000"))

    kitchen = repo.add_room(home.id, tr("Kitchen"), D("7500"))
    bathroom = repo.add_room(home.id, tr("Bathroom"), D("2200"))
    living = repo.add_room(home.id, tr("Living room"), D("3500"))
    repo.add_room(home.id, tr("Bedroom"), D("0"))
    porch = repo.add_room(cottage.id, tr("Porch"), D("1800"))

    def add(house, days_ago, supplier, lines, invoice=True):
        files = (Attachment("invoice.pdf", 84_000, Kind.PDF),) if invoice else ()
        repo.add_expense(
            house.id,
            NewExpense(today - timedelta(days_ago), supplier, tuple(lines), attachments=files),
        )

    def line(net, rate, room=None, kind=LineKind.MATERIAL, material=None, text=""):
        net, rate = D(net), D(rate)
        return NewLine(
            net, rate, compute_vat(net, rate), kind,
            room.id if room else None, None, material, text,
        )

    add(home, 41, tr("City Council"), [line("320.00", "0", kind=LineKind.LICENCE, text=tr("Works permit"))])
    add(home, 30, "Tile Depot", [
        line("1180.00", "23", bathroom, material=tr("Tile"), text=tr("Wall and floor tiles")),
        line("96.50", "23", bathroom, material=tr("Grout")),
    ])
    add(home, 22, "Rui Plumbing", [line("850.00", "23", bathroom, LineKind.LABOUR)])
    add(home, 12, "Kitchen Studio", [line("3900.00", "23", kitchen, material=tr("Cabinets"))])
    add(home, 5, "Color Center", [
        line("214.80", "23", living, material=tr("Paint")),
        line("42.00", "23", kitchen, material=tr("Paint")),
    ], invoice=False)
    add(home, 2, "Rui Plumbing", [line("240.00", "23", kitchen, LineKind.LABOUR)])
    add(cottage, 9, "Timber Yard", [line("690.00", "23", porch, material=tr("Wood"))])

    repo.save_finance(home.id, Finance(
        purchase_price=D("145000"), purchase_costs=D("6200"), area_m2=D("95"),
        sale_fee_rate=D("5"),
    ))
    for days, what, amount in ((200, tr("Reservation deposit"), "14500"), (150, tr("Deed"), "101500")):
        repo.add_payment(home.id, Payment(None, today - timedelta(days), what, D(amount)))
    for what, price, area, sold, code in (
        (tr("T3 two streets away"), "182000", "92", True, "1000-100"),
        (tr("T3 near the school"), "214000", "104", False, "1000-200"),
    ):
        repo.add_comparable(
            home.id,
            Comparable(None, what, D(price), D(area), sold, today - timedelta(20),
                       location=f"{code} Lisboa"),
        )
    repo.places.update({
        "1000-001": (38.7332, -9.1388), "1000-100": (38.7369, -9.1365),
        "1000-200": (38.7301, -9.1341),
    })
    repo.save_profile(home.id, Profile(
        property_type="apartment", typology="T3", build_year=1988, condition="renovating",
        energy_class="D", energy_year=2025, address=tr("Oak Street 12, 2nd floor"),
        postal_code="1000-001", city="Lisboa", municipality="Lisboa", district="Lisboa",
    ))
    for kind, amount, how_often in (
        ("condominium", "45", "monthly"),
        ("home_insurance", "180", "yearly"),
        ("life_insurance", "32", "monthly"),
        ("property_tax", "240", "yearly"),
    ):
        repo.add_cost(home.id, FixedCost(None, kind, D(amount), how_often))
    seed_loan(repo, home.id)
    seed_invest(repo, home.id)
    seed_outlook(repo, home.id)
    seed_tenants(repo, home.id)
    seed_timeline(repo, home.id)
    repo.add_reminder(home.id, Reminder(
        None, tr("Home insurance"), date.today() + timedelta(days=20), 12))
    repo.save_draft(
        ExpenseForm(home.id, today, supplier="Tile Depot", lines=[LineForm(room_id=kitchen.id)])
    )
    seed_security(repo, home.id)
    seed_plan(repo, home.id)
    seed_budget(repo)
    return repo
