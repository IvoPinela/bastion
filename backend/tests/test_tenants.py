"""Tenants and the copy of their files in a drive folder."""

from app.routes.tenants import _copy_to_drive
from tests.test_api import api, base, db, house, ok  # noqa: F401


def test_tenants(api, db, house, base):
    db.tables.update(tenants=[], tenant_files=[], tenant_events=[], tenant_people=[])
    body = {"name": "Ana", "start_date": "2025-01-01", "rent": "800"}
    tenant = ok(api.post(f"{base}/tenants", json=body), 201)
    ok(api.put(f"{base}/tenants/{tenant['id']}", json={**body, "unpaid_months": 1}))
    assert ok(api.get(f"{base}/tenants"))[0]["unpaid_months"] == 1
    ok(api.post(f"{base}/tenants", json={**body, "end_date": "2024-01-01"}), 422)
    event = {"tenant_id": tenant["id"], "happened": "2025-02-01", "kind": "repair",
             "amount": "50"}
    saved = ok(api.post(f"{base}/tenant-events", json=event), 201)
    ok(api.delete(f"{base}/tenant-events/{saved['id']}"), 204)
    person = {"tenant_id": tenant["id"], "name": "Rui", "birth_year": 1990}
    added = ok(api.post(f"{base}/tenant-people", json=person), 201)
    assert ok(api.get(f"{base}/tenant-people"))[0]["name"] == "Rui"
    ok(api.delete(f"{base}/tenant-people/{added['id']}"), 204)
    db.set_role(house["id"], "viewer")
    ok(api.post(f"{base}/tenants", json=body), 403)


def test_copy_stays_inside_the_drive_folder(tmp_path):
    tenant = {"name": "../../Ana", "start_date": "2025-01-01"}
    _copy_to_drive(str(tmp_path), "Casa", tenant, "before", "a.jpg", b"x")
    assert [p.relative_to(tmp_path).as_posix() for p in tmp_path.rglob("*.jpg")] == [
        "Casa/Arrendamento/2025-01 Ana/1 Antes/a.jpg"]
    _copy_to_drive(str(tmp_path / "missing"), "Casa", tenant, "before", "a.jpg", b"x")
    assert not (tmp_path / "missing").exists()
