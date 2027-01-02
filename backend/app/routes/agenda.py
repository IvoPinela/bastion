"""Deadlines, the income tax summary and the backup of everything to the drive."""

import json
import zipfile
from contextlib import suppress
from dataclasses import asdict
from datetime import date
from decimal import Decimal
from pathlib import Path
from types import SimpleNamespace
from typing import Annotated, Literal
from uuid import UUID

from fastapi import APIRouter, Depends, HTTPException, Query, Response
from postgrest import APIError
from pydantic import BaseModel, Field

from app.config import Settings, get_settings
from app.routes.common import User, UserDb, database, every, one, require_role
from app.services import agenda

router = APIRouter(tags=["agenda"])
KEPT_BACKUPS = 30
BACKUP_TABLES = (
    "houses", "house_members", "rooms", "materials", "expenses", "expense_lines",
    "attachments", "scanners", "devices", "device_ports", "alerts", "house_finance",
    "payments", "comparables", "house_documents", "house_profile", "fixed_costs",
    "plan_rooms", "plan_items", "house_loan", "loan_changes", "room_photos", "house_invest",
    "plan_furniture", "house_factors", "condo_works", "user_budgets", "tenants",
    "tenant_files", "tenant_events", "tenant_people", "reminders")


class ReminderWrite(BaseModel):
    title: str = Field(min_length=1, max_length=120, pattern=r"\S")
    due: date
    every_months: Literal[0, 1, 3, 6, 12] = 0


def _rows(db, table: str, house_id: UUID) -> list[dict]:
    return every(lambda: db.table(table).select("*").eq("house_id", str(house_id)))


def _money(value) -> Decimal:
    return Decimal(str(value or 0)).quantize(Decimal("0.01"))


def _data(db, house_id: UUID) -> dict:
    tenants = [SimpleNamespace(
        id=r["id"], name=r["name"], start=date.fromisoformat(r["start_date"]),
        end=date.fromisoformat(r["end_date"]) if r["end_date"] else None,
        rent=_money(r["rent"])) for r in _rows(db, "tenants", house_id)]
    events = [SimpleNamespace(
        tenant_id=r["tenant_id"], happened=date.fromisoformat(r["happened"]), kind=r["kind"],
        amount=_money(r["amount"]), item=r["item"], detail=r["detail"], paid_by=r["paid_by"])
        for r in _rows(db, "tenant_events", house_id)]
    costs = [SimpleNamespace(kind=r["kind"], amount=_money(r["amount"]),
                             frequency=r["frequency"], note=r.get("note") or "",
                             ends_on=date.fromisoformat(r["ends_on"]) if r.get("ends_on") else None)
             for r in _rows(db, "fixed_costs", house_id)]
    return {"tenants": tenants, "events": events, "costs": costs}


@router.get("/houses/{house_id}/reminders")
def read_reminders(house_id: UUID, db: UserDb, user: User):
    with database():
        require_role(db, house_id, user, "owner", "editor", "viewer")
        return sorted(_rows(db, "reminders", house_id), key=lambda r: r["due"])


@router.post("/houses/{house_id}/reminders", status_code=201)
def add_reminder(house_id: UUID, body: ReminderWrite, db: UserDb, user: User):
    with database():
        require_role(db, house_id, user, "owner", "editor")
        row = {"house_id": str(house_id), **body.model_dump(mode="json")}
        return one(db.table("reminders").insert(row).execute().data, "Reminder")


@router.put("/houses/{house_id}/reminders/{reminder_id}")
def change_reminder(house_id: UUID, reminder_id: UUID, body: ReminderWrite, db: UserDb,
                    user: User):
    with database():
        require_role(db, house_id, user, "owner", "editor")
        query = db.table("reminders").update(body.model_dump(mode="json"))
        query = query.eq("house_id", str(house_id)).eq("id", str(reminder_id))
        return one(query.execute().data, "Reminder")


@router.post("/houses/{house_id}/reminders/{reminder_id}/done", status_code=204)
def finish_reminder(house_id: UUID, reminder_id: UUID, db: UserDb, user: User) -> None:
    """A repeating reminder moves to its next date; a single one is removed."""
    with database():
        require_role(db, house_id, user, "owner", "editor")
        found = [r for r in _rows(db, "reminders", house_id) if r["id"] == str(reminder_id)]
        row = one(found, "Reminder")
        following = agenda.done(agenda.Reminder(
            row["id"], row["title"], date.fromisoformat(row["due"]), row["every_months"]))
        table = db.table("reminders")
        query = table.delete() if following is None else table.update(
            {"due": following.due.isoformat()})
        query.eq("house_id", str(house_id)).eq("id", str(reminder_id)).execute()


@router.delete("/houses/{house_id}/reminders/{reminder_id}", status_code=204)
def delete_reminder(house_id: UUID, reminder_id: UUID, db: UserDb, user: User) -> None:
    with database():
        require_role(db, house_id, user, "owner", "editor")
        query = db.table("reminders").delete().eq("house_id", str(house_id))
        one(query.eq("id", str(reminder_id)).execute().data, "Reminder")


@router.get("/houses/{house_id}/alerts-due")
def read_alerts(house_id: UUID, db: UserDb, user: User):
    with database():
        require_role(db, house_id, user, "owner", "editor", "viewer")
        data = _data(db, house_id)
        profile = _rows(db, "house_profile", house_id)
        reminders = [agenda.Reminder(r["id"], r["title"], date.fromisoformat(r["due"]),
                                     r["every_months"])
                     for r in _rows(db, "reminders", house_id)]
    found = agenda.alerts(date.today(), data["tenants"], data["events"],
                          profile[0]["energy_year"] if profile else 0, data["costs"], reminders)
    return [asdict(a) for a in found]


@router.get("/houses/{house_id}/tax/{year}")
def read_tax(house_id: UUID, year: int, db: UserDb, user: User):
    with database():
        require_role(db, house_id, user, "owner", "editor", "viewer")
        data = _data(db, house_id)
        lines = _rows(db, "expense_lines", house_id)
        spent: dict = {}
        for line in lines:
            spent[line["expense_id"]] = spent.get(line["expense_id"], Decimal(0)) + _money(
                line["net_amount"]) + _money(line["vat_amount"])
        expenses = [(date.fromisoformat(r["spent_on"]), r["supplier"],
                     spent.get(r["id"], Decimal(0)))
                    for r in _rows(db, "expenses", house_id)]
    rows = agenda.tax_rows(year, date.today(), data["tenants"], data["events"], data["costs"],
                           expenses)
    return {"totals": agenda.totals(rows), "rows": [asdict(r) for r in rows]}


@router.post("/backup")
def backup(db: UserDb, user: User, response: Response,
           settings: Annotated[Settings, Depends(get_settings)],
           auto: Annotated[bool, Query()] = False):
    """One ZIP a day with every table the signed-in user can read."""
    root = Path(settings.drive_folder) if settings.drive_folder else None
    if root is None or not root.is_dir():
        raise HTTPException(503, "Set up the drive folder first")
    # One file per account, so two people on this computer never overwrite each other.
    folder = root / "Copias de seguranca" / str(user.id)[:8]
    target = folder / f"bastion-{date.today():%Y-%m-%d}.zip"
    if auto and target.exists():
        return {"file": target.name, "made": False}
    tables = {}
    with database():
        for table in BACKUP_TABLES:
            try:
                tables[table] = every(lambda: db.table(table).select("*"))
            except APIError as error:
                if error.code != "42501":  # a table this user may not read at all
                    raise
    try:
        folder.mkdir(parents=True, exist_ok=True)
        partial = target.with_suffix(".part")
        with zipfile.ZipFile(partial, "w", zipfile.ZIP_DEFLATED) as archive:
            for table, rows in tables.items():
                archive.writestr(f"{table}.json", json.dumps(rows, ensure_ascii=False, indent=1))
        partial.replace(target)
    except OSError:
        raise HTTPException(503, "Cannot write to the drive folder") from None
    for old in sorted(folder.glob("bastion-*.zip"))[:-KEPT_BACKUPS]:
        with suppress(OSError):
            old.unlink()
    return {"file": target.name, "made": True}
