"""Houses, rooms, materials, expenses and attachments (T008, T010)."""

from uuid import uuid4

import httpx
import pytest
from fastapi.testclient import TestClient
from storage3.exceptions import StorageApiError

from app.auth import get_token_verifier
from app.config import get_settings
from app.db import create_user_client, get_supabase
from app.main import create_app
from app.routes import attachments as attachment_routes
from tests.conftest import ANON_KEY
from tests.fake_supabase import FakeSupabase

PDF = b"%PDF-1.7 invoice"
JPEG = b"\xff\xd8\xff\xe0 photo"
PNG = b"\x89PNG\r\n\x1a\n photo"
WEBP = b"RIFF\x00\x00\x00\x00WEBPVP8 "
HEIC = b"\x00\x00\x00\x18ftypheic\x00\x00\x00\x00"


@pytest.fixture
def db():
    return FakeSupabase(uuid4())


@pytest.fixture
def api(db, settings, verifier, make_token):
    app = create_app()
    app.dependency_overrides[get_settings] = lambda: settings
    app.dependency_overrides[get_token_verifier] = lambda: verifier
    app.dependency_overrides[get_supabase] = lambda: db
    client = TestClient(app)
    client.headers["Authorization"] = f"Bearer {make_token(sub=db.user_id)}"
    return client


def ok(response, status=200):
    assert response.status_code == status, response.text
    return response.json() if response.content else None


@pytest.fixture
def house(api):
    return ok(api.post("/houses", json={"name": "Home", "budget": "1000.00"}), 201)


@pytest.fixture
def base(house):
    return f"/houses/{house['id']}"


@pytest.fixture
def room(api, base):
    return ok(api.post(f"{base}/rooms", json={"name": "Kitchen", "budget": "500"}), 201)


def line(**extra):
    return {"kind": "material", "net_amount": "100.00", "vat_rate": "23", **extra}


def new_expense(api, base, *lines, **extra):
    body = {"spent_on": "2026-12-01", "supplier": "Shop", "lines": list(lines) or [line()], **extra}
    return api.post(f"{base}/expenses", json=body)


@pytest.fixture
def expense(api, base, room):
    return ok(new_expense(api, base, line(room_id=room["id"])), 201)


def upload(api, base, expense, content=PDF, name="Invoice 1.pdf"):
    return api.post(
        f"{base}/expenses/{expense['id']}/attachments",
        params={"filename": name}, content=content,
        headers={"Content-Type": "application/octet-stream"},
    )


def test_every_data_route_needs_a_token():
    client = TestClient(create_app())
    paths = create_app().openapi()["paths"]
    checked = 0
    for path, methods in paths.items():
        if path in ("/health", "/scans", "/files/{token}"):
            continue
        url = path
        while "{" in url:
            url = url[: url.index("{")] + str(uuid4()) + url[url.index("}") + 1 :]
        for method in methods:
            assert client.request(method, url).status_code == 401, (method, path)
            checked += 1
    assert checked > 20


# Houses


def test_house_crud(api, house):
    assert (house["name"], house["budget"]) == ("Home", "1000.00")
    assert [h["id"] for h in ok(api.get("/houses"))] == [house["id"]]
    changed = ok(api.patch(f"/houses/{house['id']}", json={"budget": "2500.50"}))
    assert (changed["name"], changed["budget"]) == ("Home", "2500.50")
    ok(api.delete(f"/houses/{house['id']}"), 204)
    assert ok(api.get("/houses")) == []


@pytest.mark.parametrize("body", [
    {}, {"name": " ", "budget": "1"}, {"name": "x", "budget": "-1"},
    {"name": "x", "budget": "1.001"}, {"name": "x", "budget": "1", "created_by": str(uuid4())}])
def test_bad_house_is_refused(api, body):
    ok(api.post("/houses", json=body), 422)


@pytest.mark.parametrize("body", [{}, {"name": None}, {"budget": None}])
def test_empty_house_update_is_refused(api, house, body):
    ok(api.patch(f"/houses/{house['id']}", json=body), 422)


def test_house_of_someone_else_is_not_found(api):
    other = str(uuid4())
    ok(api.patch(f"/houses/{other}", json={"name": "x"}), 404)
    ok(api.delete(f"/houses/{other}"), 404)


def test_only_the_owner_deletes_a_house_and_its_files(api, db, house, base, expense):
    ok(upload(api, base, expense), 201)
    db.set_role(house["id"], "editor")
    ok(api.delete(base), 403)
    assert db.files and db.tables["houses"]
    db.set_role(house["id"], "owner")
    ok(api.delete(base), 204)
    assert not db.files and not db.tables["attachments"] and not db.tables["expenses"]


def test_viewer_cannot_change_anything(api, db, house, base, room, expense):
    attachment = ok(upload(api, base, expense), 201)
    db.set_role(house["id"], "viewer")
    ok(api.patch(base, json={"name": "x"}), 404)
    ok(api.post(f"{base}/rooms", json={"name": "Bath", "budget": "1"}), 403)
    ok(api.patch(f"{base}/rooms/{room['id']}", json={"name": "x"}), 404)
    ok(api.delete(f"{base}/expenses/{expense['id']}"), 403)
    ok(api.delete(f"{base}/expenses/{expense['id']}/attachments/{attachment['id']}"), 403)
    ok(upload(api, base, expense), 403)
    ok(new_expense(api, base), 403)
    assert len(db.files) == 1 and len(db.tables["expenses"]) == 1


# Rooms and materials


def test_room_crud(api, base, room):
    assert [r["name"] for r in ok(api.get(f"{base}/rooms"))] == ["Kitchen"]
    changed = ok(api.patch(f"{base}/rooms/{room['id']}", json={"name": "Cozinha"}))
    assert (changed["name"], changed["budget"]) == ("Cozinha", "500")
    ok(api.delete(f"{base}/rooms/{room['id']}"), 204)
    ok(api.delete(f"{base}/rooms/{room['id']}"), 404)


def test_room_names_are_unique(api, base, room):
    response = api.post(f"{base}/rooms", json={"name": "kitchen", "budget": "1"})
    assert response.status_code == 409
    assert response.json()["detail"] == "A room with this name already exists."


def test_room_in_use_is_not_deleted(api, base, room, expense):
    response = api.delete(f"{base}/rooms/{room['id']}")
    assert response.status_code == 409
    assert "1 expense uses it" in response.json()["detail"]


def test_material_is_created_once_and_managed(api, base):
    first = ok(api.post(f"{base}/materials", json={"name": "Tile"}), 201)
    again = ok(api.post(f"{base}/materials", json={"name": " tile "}), 200)
    assert again["id"] == first["id"]
    url = f"{base}/materials/{first['id']}"
    assert ok(api.patch(url, json={"name": "Tiles"}))["name"] == "Tiles"
    assert [m["name"] for m in ok(api.get(f"{base}/materials"))] == ["Tiles"]
    ok(new_expense(api, base, line(material_id=first["id"])), 201)
    ok(api.delete(url), 409)


def test_database_errors_are_not_leaked(api, db):
    db.failures[("select", "houses")] = httpx.ConnectError("secret host")
    response = api.get("/houses")
    assert response.status_code == 503 and "secret" not in response.text


# Expenses


def test_expense_with_several_lines(api, base, room):
    created = ok(new_expense(
        api, base, line(room_id=room["id"]),
        line(net_amount="0.50", kind="labour", vat_amount="0.11"), note="n"), 201)
    amounts = sorted((float(l["net_amount"]), float(l["vat_amount"])) for l in created["lines"])
    assert amounts == [(0.5, 0.11), (100.0, 23.0)]
    listed = ok(api.get(f"{base}/expenses"))
    assert [e["id"] for e in listed] == [created["id"]] and listed[0]["attachments"] == []
    assert ok(api.get(f"{base}/expenses/{created['id']}"))["supplier"] == "Shop"


@pytest.mark.parametrize("bad", [
    line(net_amount="0"), line(net_amount="-1"), {"kind": "material", "vat_rate": "23"},
    line(vat_rate="-1"), line(kind="food")])
def test_bad_line_is_refused(api, db, base, bad):
    ok(new_expense(api, base, bad), 422)
    assert db.tables["expenses"] == []


def test_expense_needs_a_line(api, base):
    ok(api.post(f"{base}/expenses",
                json={"spent_on": "2026-12-01", "supplier": "S", "lines": []}), 422)


def test_expense_is_not_left_without_lines(api, db, base):
    ok(new_expense(api, base, line(room_id=str(uuid4()))), 422)
    assert db.tables["expenses"] == [] and db.tables["expense_lines"] == []


def test_update_expense(api, db, base, expense):
    url = f"{base}/expenses/{expense['id']}"
    changed = ok(api.patch(url, json={"supplier": "Other", "note": "hi"}))
    assert (changed["supplier"], changed["note"], len(changed["lines"])) == ("Other", "hi", 1)
    changed = ok(api.patch(url, json={"lines": [line(net_amount="5"), line(net_amount="6")]}))
    assert sorted(float(l["net_amount"]) for l in changed["lines"]) == [5.0, 6.0]
    assert ok(api.patch(url, json={"note": None}))["note"] is None
    ok(api.patch(url, json={"lines": []}), 422)
    ok(api.patch(url, json={}), 422)


def test_failed_line_replacement_keeps_the_old_lines(api, db, base, expense):
    url = f"{base}/expenses/{expense['id']}"
    ok(api.patch(url, json={"lines": [line(room_id=str(uuid4()))]}), 422)
    assert [l["id"] for l in ok(api.get(url))["lines"]] == [expense["lines"][0]["id"]]
    db.failures[("delete", "expense_lines")] = httpx.ReadTimeout("x")
    ok(api.patch(url, json={"lines": [line(net_amount="9")]}), 503)
    assert [l["id"] for l in ok(api.get(url))["lines"]] == [expense["lines"][0]["id"]]


def test_delete_expense_removes_its_files(api, db, base, expense):
    ok(upload(api, base, expense), 201)
    ok(api.delete(f"{base}/expenses/{expense['id']}"), 204)
    assert not db.files and not db.tables["attachments"] and not db.tables["expense_lines"]
    ok(api.delete(f"{base}/expenses/{expense['id']}"), 404)


def test_expense_is_kept_if_its_files_cannot_be_removed(api, db, base, expense):
    ok(upload(api, base, expense), 201)
    db.failures[("remove", "storage")] = StorageApiError("boom secret", "x", 500)
    response = api.delete(f"{base}/expenses/{expense['id']}")
    assert response.status_code == 503 and "secret" not in response.text
    assert db.tables["expenses"] and db.tables["attachments"]


# Attachments


@pytest.mark.parametrize(("content", "mime", "extension"), [
    (PDF, "application/pdf", ".pdf"), (JPEG, "image/jpeg", ".jpg"), (PNG, "image/png", ".png"),
    (WEBP, "image/webp", ".webp"), (HEIC, "image/heic", ".heic")])
def test_upload_takes_the_type_from_the_content(api, db, house, base, expense,
                                                content, mime, extension):
    stored = ok(upload(api, base, expense, content, "../../Fatura nº 1.exe"), 201)
    path = stored["storage_path"]
    assert path.startswith(f"{house['id']}/{expense['id']}/") and path.count("/") == 2
    assert path.endswith(extension) and path.isascii() and " " not in path
    assert stored["mime_type"] == mime and db.files[path] == (content, mime)


@pytest.mark.parametrize(("content", "status"), [
    (b"", 422), (b"MZ\x90 program", 415), (b"<svg/>", 415), (b"GIF89a", 415)])
def test_upload_refuses_other_content(api, db, base, expense, content, status):
    ok(upload(api, base, expense, content), status)
    assert not db.files


def test_upload_size_limit(api, db, base, expense, monkeypatch):
    assert attachment_routes.MAX_BYTES == 10 * 1024 * 1024
    monkeypatch.setattr(attachment_routes, "MAX_BYTES", len(PDF))
    ok(upload(api, base, expense, PDF), 201)
    ok(upload(api, base, expense, PDF + b"x"), 413)

    def chunks():
        yield PDF
        yield b"more"

    ok(upload(api, base, expense, chunks()), 413)
    assert len(db.files) == 1


def test_upload_needs_an_existing_expense(api, db, base):
    ok(upload(api, base, {"id": str(uuid4())}), 404)
    assert not db.files


def test_failed_attachment_record_removes_the_file(api, db, base, expense):
    db.failures[("insert", "attachments")] = httpx.ReadTimeout("x")
    ok(upload(api, base, expense), 503)
    assert not db.files


def test_signed_url_is_short_lived_and_scoped(api, base, expense):
    stored = ok(upload(api, base, expense), 201)
    url = f"{base}/expenses/{expense['id']}/attachments/{stored['id']}/url"
    response = api.get(url)
    body = ok(response)
    assert body["expires_in"] <= 300 and f"exp={body['expires_in']}" in body["url"]
    assert response.headers["Cache-Control"] == "no-store"
    ok(api.get(f"{base}/expenses/{uuid4()}/attachments/{stored['id']}/url"), 404)
    ok(api.get(f"/houses/{uuid4()}/expenses/{expense['id']}/attachments/{stored['id']}/url"), 404)


def test_delete_attachment(api, db, base, expense):
    stored = ok(upload(api, base, expense), 201)
    url = f"{base}/expenses/{expense['id']}/attachments/{stored['id']}"
    ok(api.delete(url), 204)
    assert not db.files and not db.tables["attachments"]
    ok(api.delete(url), 404)


def test_record_of_a_missing_file_can_still_be_deleted(api, db, base, expense):
    stored = ok(upload(api, base, expense), 201)
    db.files.clear()
    ok(api.delete(f"{base}/expenses/{expense['id']}/attachments/{stored['id']}"), 204)


def test_storage_requests_carry_the_users_jwt(settings, make_token, monkeypatch):
    sent = []

    def send(self, request, **kwargs):
        sent.append(request)
        return httpx.Response(200, json=[], request=request)

    monkeypatch.setattr(httpx.Client, "send", send)
    token = make_token()
    create_user_client(settings, token).storage.from_("attachments").remove(["a/b/c"])
    assert sent[0].url.path == "/storage/v1/object/attachments"
    assert sent[0].headers["Authorization"] == f"Bearer {token}"
    assert sent[0].headers["apikey"] == ANON_KEY
