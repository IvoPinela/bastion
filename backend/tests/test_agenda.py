"""Reminders, deadlines, the yearly summary and the backup."""

import zipfile
from datetime import date

from app.config import Settings, get_settings
from app.routes.agenda import BACKUP_TABLES
from tests.test_api import api, base, db, house, ok  # noqa: F401


def test_reminders_deadlines_and_tax(api, db, house, base):
    db.tables.update(reminders=[], tenants=[], tenant_events=[], fixed_costs=[],
                     house_profile=[], expenses=[], expense_lines=[])
    today = date.today().isoformat()
    body = {"title": "Insurance", "due": today, "every_months": 12}
    saved = ok(api.post(f"{base}/reminders", json=body), 201)
    ok(api.post(f"{base}/reminders", json={**body, "every_months": 2}), 422)
    assert ok(api.get(f"{base}/alerts-due"))[0]["subject"] == "Insurance"
    ok(api.put(f"{base}/reminders/{saved['id']}", json={**body, "title": "Home"}))
    ok(api.post(f"{base}/reminders/{saved['id']}/done"), 204)
    assert ok(api.get(f"{base}/reminders"))[0]["due"] > today
    ok(api.post(f"{base}/tenants", json={"name": "Ana", "start_date": "2025-01-01",
                                         "rent": "800"}), 201)
    tax = ok(api.get(f"{base}/tax/2025"))
    assert float(tax["totals"]["income"]) == 9600
    db.set_role(house["id"], "viewer")
    ok(api.post(f"{base}/reminders", json=body), 403)
    ok(api.delete(f"{base}/reminders/{saved['id']}"), 403)


def test_one_backup_a_day_in_the_drive_folder(api, db, house, tmp_path):
    for table in BACKUP_TABLES:
        db.tables.setdefault(table, [])
    api.app.dependency_overrides[get_settings] = lambda: Settings(
        supabase_url="http://localhost", supabase_anon_key="anon",
        BASTION_DRIVE_FOLDER=str(tmp_path))
    made = ok(api.post("/backup"))
    assert made["made"] and not ok(api.post("/backup?auto=true"))["made"]
    path = next(tmp_path.rglob("bastion-*.zip"))
    assert "houses.json" in zipfile.ZipFile(path).namelist()
