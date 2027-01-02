"""Tenants: months, profit, timeline and folders."""

import io
import zipfile
from datetime import date
from decimal import Decimal as D
from pathlib import Path
from uuid import uuid4

from attachment import Attachment, Kind
from data.demo import demo_repository
from logic.tenants import Tenant, folders_zip, months_between, result, safe_part, timeline


def test_months_and_profit_by_hand():
    assert months_between(date(2025, 1, 1), date(2025, 12, 31)) == 12
    assert months_between(date(2025, 1, 1), date(2025, 1, 10)) == 0
    t = Tenant(None, "A", date(2025, 1, 1), date(2025, 12, 31), D("800"), D("1600"),
               D("1000"), D("500"), 2, D("300"))
    r = result(t, date(2026, 6, 1))
    assert (r.months, r.received, r.kept, r.costs, r.profit) == (
        12, D("8000"), D("600"), D("6300"), D("2300"))


def test_a_name_cannot_leave_its_folder():
    assert safe_part("..\\..\\x") == "x" and safe_part("../..") == "sem-nome"
    t = Tenant(uuid4(), "=cmd/../..", date(2025, 3, 1))
    data = folders_zip("Casa", [t], [(t.id, "before", "../a.jpg", b"1")], date(2026, 1, 1))
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        names = archive.namelist()
        assert all(".." not in n.split("/") and not n.startswith("/") for n in names)
        assert b"'=cmd" in archive.read("Casa/Arrendamento/resumo.csv")


def test_demo_tenants_files_and_removal():
    repo = demo_repository()
    house = repo.list_houses()[0]
    first = repo.tenants(house.id)[0]
    repo.add_tenant_file(house.id, first.id, "before", Attachment("a.jpg", 1, Kind.IMAGE, data=b"x"))
    assert repo.tenant_file_data(house.id, repo.tenant_files(house.id)[-1]) == b"x"
    assert len(timeline(repo.tenants(house.id), date.today())[2]) == 2
    repo.delete_tenant(house.id, first.id)
    assert all(f.tenant_id != first.id for f in repo.tenant_files(house.id)) and len(repo.tenants(house.id)) == 1


def test_backend_copy_is_the_same():
    root = Path(__file__).resolve().parents[2]
    assert (root / "client/logic/tenants.py").read_bytes() == (
        root / "backend/app/services/tenants.py").read_bytes()


def test_history_colours_and_repairs():
    from logic.tenants import TenantEvent, colours, history

    a = Tenant(uuid4(), "A", date(2025, 1, 1), date(2025, 12, 31), D("800"), D("800"), D("800"))
    b = Tenant(uuid4(), "B", date(2026, 1, 1))
    assert colours([b, a])[a.id] == colours([a])[a.id] != colours([a, b])[b.id]
    fix = TenantEvent(uuid4(), a.id, date(2025, 5, 1), "repair", D("100"), "tap")
    assert result(a, date(2026, 6, 1), (fix,)).costs == D("100")
    assert [r[1] for r in history(a, [fix])] == [
        "Left", "Deposit you gave back", "Repair", "Came in", "Deposit paid to you"]
