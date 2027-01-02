"""The house timeline, from the demo records."""

from datetime import date
from decimal import Decimal
from types import SimpleNamespace
from uuid import uuid4

import ui
from data.demo import demo_repository
from data.outlook import CondoWork
from logic.tenants import Tenant, TenantEvent, TenantFile
from logic.timeline import KINDS, build_timeline, of_kind
from screens.timeline import headline, load
from test_shell import Page, shown

TODAY = date(2027, 1, 2)


def test_records_are_ordered_and_sorted_into_kinds():
    tenant = Tenant(uuid4(), "Ana", date(2024, 2, 1), date(2026, 3, 31))
    events = [
        TenantEvent(uuid4(), tenant.id, date(2025, 5, 1), kind, 0, "", "Tap", fixed=False)
        for kind in ("repair", "contact", "note")
    ]
    files = [TenantFile(uuid4(), tenant.id, phase, "a.jpg")
             for phase in ("before", "after", "contract")]
    work = CondoWork(uuid4(), "Roof", 2028, False, Decimal("1000"), Decimal("10"))
    found = build_timeline(today=TODAY, condo_works=[work], tenants=[tenant], events=events,
                           files=files)
    assert [(e.what, e.on) for e in found] == [
        ("condo", date(2028, 1, 1)),
        ("moved_out", date(2026, 3, 31)),
        ("photos", date(2026, 3, 31)),
        ("repair", date(2025, 5, 1)),
        ("moved_in", date(2024, 2, 1)),
        ("photos", date(2024, 2, 1)),
    ]
    assert found[0].planned and not found[0].month_known and found[0].amount == 100
    assert found[3].open_repair
    assert [e.phase for e in of_kind(found, "photos")] == ["after", "before"]
    assert of_kind(found, "") == found


def test_the_demo_has_every_kind():
    repo = demo_repository()
    app = SimpleNamespace(repo=repo, house=repo.list_houses()[0])
    entries = load(app)
    assert {e.kind for e in entries} == set(KINDS)
    assert [e.on for e in entries] == sorted((e.on for e in entries), reverse=True)
    assert all(headline(e) for e in entries)


def test_screen_draws_filters_and_opens_the_record():
    page = Page()
    app = ui.BastionApp(page, demo_repository())
    app.go(ui.TIMELINE_TAB)
    assert "Loan conditions changed" in shown(page) and "Roof repair" in shown(page)
    app.timeline_kind = "condo"
    app.render()
    assert "Roof repair" in shown(page) and "Loan conditions changed" not in shown(page)
