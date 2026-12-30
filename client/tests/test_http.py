"""Sign-in, settings and the HTTP repository.

The repository talks to the real backend application, with a fake database, so a
change on either side of the API shows up here. Nothing leaves this process.
"""

import importlib.util
import sys
from datetime import date
from decimal import Decimal as D
from pathlib import Path
from types import SimpleNamespace
from uuid import uuid4

import httpx
import pytest
from fastapi import Depends, HTTPException, Request
from fastapi.testclient import TestClient

BACKEND = Path(__file__).resolve().parents[2] / "backend"
sys.path.append(str(BACKEND))

from app.auth import CurrentUser, get_current_user  # noqa: E402
from app.db import get_supabase  # noqa: E402
from app.main import create_app  # noqa: E402

from attachment import make_attachment  # noqa: E402
from config import Config, ConfigError, load_config  # noqa: E402
from data.auth import SupabaseAuth  # noqa: E402
from data.http import HttpRepository  # noqa: E402
from core.finance import Finance  # noqa: E402
from data.models import Comparable, FixedCost, LineKind, NewExpense, NewLine, Payment  # noqa: E402
from data.models import Profile  # noqa: E402
from data.repository import RepositoryError, SignedOutError  # noqa: E402
from logic.forms import ExpenseForm  # noqa: E402
from screens.expenses import show_expense  # noqa: E402

spec = importlib.util.spec_from_file_location(
    "fake_supabase", BACKEND / "tests" / "fake_supabase.py")
fake_supabase = importlib.util.module_from_spec(spec)
spec.loader.exec_module(fake_supabase)

CONFIG = Config("http://192.168.1.10:8000", "https://unit-test.supabase.co", "sb_publishable_x")
PDF = b"%PDF-1.7 invoice"


class Server:
    """Supabase Auth, the Bastion API and signed file links, all in memory."""

    def __init__(self):
        self.db = fake_supabase.FakeSupabase(uuid4())
        self.valid = set()
        self.issued = 0
        self.requests = []
        self.down = None  # substring of the URL that cannot be reached
        app = create_app()

        def database(user: CurrentUser = Depends(get_current_user)):
            return self.db

        app.dependency_overrides[get_supabase] = database
        app.dependency_overrides[get_current_user] = self._user
        self.api = TestClient(app)

    def _user(self, request: Request):
        token = request.headers.get("Authorization", "").removeprefix("Bearer ")
        if token not in self.valid:
            raise HTTPException(401, "Not authenticated")
        return CurrentUser(self.db.user_id, None, token)

    def _tokens(self):
        self.issued += 1
        token = f"access-{self.issued}"
        self.valid.add(token)
        return httpx.Response(200, json={
            "access_token": token, "refresh_token": f"refresh-{self.issued}",
            "expires_in": 3600})

    def handle(self, request: httpx.Request) -> httpx.Response:
        self.requests.append(request)
        url = str(request.url)
        if self.down and self.down in url:
            raise httpx.ConnectError("refused", request=request)
        if request.url.path == "/auth/v1/token":
            body = request.read().decode()
            if request.url.params["grant_type"] == "password":
                if '"right"' not in body:
                    return httpx.Response(400, json={"error_code": "invalid_credentials"})
                return self._tokens()
            return self._tokens() if f"refresh-{self.issued}" in body else httpx.Response(400)
        if request.url.path == "/auth/v1/logout":
            return httpx.Response(204)
        if request.url.path.startswith("/sign/"):
            assert "Authorization" not in request.headers
            stored = self.db.files.get(request.url.path.removeprefix("/sign/"))
            return httpx.Response(200, content=stored[0]) if stored else httpx.Response(404)
        response = self.api.request(
            request.method, request.url.raw_path.decode(), content=request.read(),
            headers=dict(request.headers))
        return httpx.Response(
            response.status_code, content=response.content, headers=response.headers)


@pytest.fixture
def server():
    return Server()


def connect(server, password="right"):
    transport = httpx.MockTransport(server.handle)
    auth = SupabaseAuth(CONFIG, transport=transport)
    session = auth.sign_in("owner@example.com", password)
    return HttpRepository(CONFIG.api_url, auth, session, transport=transport)


@pytest.fixture
def repo(server):
    return connect(server)


@pytest.fixture
def house(repo):
    return repo.add_house("Home", D("1000.00"))


def new_expense(room=None, attachments=(), **extra):
    line = NewLine(D("100.00"), D("23"), D("23.00"), LineKind.LABOUR,
                   room.id if room else None, **extra)
    return NewExpense(date(2026, 12, 1), "Shop", (line,), "note", attachments)


def invoice(name="invoice.pdf", data=PDF):
    return make_attachment(name, len(data), data)


# Sign-in


def test_wrong_password(server):
    with pytest.raises(RepositoryError, match="email or password"):
        connect(server, "wrong")


def test_sign_in_sends_the_publishable_key(server, repo):
    assert server.requests[0].headers["apikey"] == "sb_publishable_x"


def test_tokens_are_not_printed(server, repo):
    text = repr(repo.session) + repr(repo.__dict__)
    assert "access-1" not in text and "refresh-1" not in text


def test_auth_unreachable(server):
    server.down = "supabase.co"
    with pytest.raises(RepositoryError, match="Cannot reach the sign-in service"):
        connect(server)


def test_expired_access_token_is_renewed_once(server, repo, house):
    server.valid.clear()
    repo.refresh()
    assert [h.name for h in repo.list_houses()] == ["Home"]
    assert server.issued == 2


def test_rejected_refresh_signs_out(server, repo, house):
    server.valid.clear()
    server.issued += 1  # the stored refresh token is no longer the current one
    repo.refresh()
    with pytest.raises(SignedOutError):
        repo.list_houses()


def test_sign_out(server, repo):
    repo.sign_out()
    assert server.requests[-1].url.path == "/auth/v1/logout"


# Data


def test_houses_rooms_and_materials(repo, house):
    assert repo.list_houses() == [house] and house.budget == D("1000.00")
    assert repo.update_house(house.id, "Flat", D("2.50")).budget == D("2.50")
    room = repo.add_room(house.id, "Kitchen", D("500"))
    assert repo.update_room(house.id, room.id, "Bath", D("600")).name == "Bath"
    assert [r.name for r in repo.list_rooms(house.id)] == ["Bath"]
    with pytest.raises(RepositoryError, match="already exists"):
        repo.add_room(house.id, "bath", D("1"))
    assert repo.add_material(house.id, "Tile") == repo.add_material(house.id, "tile")
    repo.delete_room(house.id, room.id)
    assert repo.list_rooms(house.id) == []


def test_expense_with_new_material_and_invoice(server, repo, house):
    room = repo.add_room(house.id, "Kitchen", D("500"))
    saved = repo.add_expense(
        house.id, new_expense(room, (invoice(),), new_material="Tile"))
    [listed] = repo.list_expenses(house.id)
    assert listed == saved
    assert (listed.total, listed.note) == (D("123.00"), "note")
    assert [m.name for m in repo.list_materials(house.id)] == ["Tile"]
    [file] = listed.attachments
    assert file.name == "invoice.pdf" and file.size_label == ""
    assert repo.attachment_url(listed, file).startswith("https://unit-test.supabase.co/sign/")
    summary = repo.summary(house.id)
    assert summary.house.spent.total == D("123.00")
    assert summary.rooms[0].spent.total == D("123.00")
    with pytest.raises(RepositoryError, match="1 expense uses it"):
        repo.delete_room(house.id, room.id)


def test_screens_reuse_what_was_loaded(server, repo, house):
    repo.summary(house.id), repo.list_materials(house.id)
    sent = len(server.requests)
    repo.list_houses(), repo.list_rooms(house.id), repo.list_expenses(house.id)
    repo.summary(house.id), repo.list_materials(house.id)
    assert len(server.requests) == sent


def test_delete_and_undo_keeps_the_invoice(server, repo, house):
    saved = repo.add_expense(house.id, new_expense(attachments=(invoice(),)))
    removed = repo.delete_expense(house.id, saved.id)
    assert not server.db.files and repo.list_expenses(house.id) == []
    repo.restore_expense(removed)
    assert [data for data, _ in server.db.files.values()] == [PDF]
    assert len(repo.list_expenses(house.id)) == 1


def test_failed_upload_leaves_no_expense(server, repo, house):
    server.db.failures[("upload", "storage")] = httpx.ReadTimeout("x")
    with pytest.raises(RepositoryError):
        repo.add_expense(house.id, new_expense(attachments=(invoice(),)))
    assert repo.list_expenses(house.id) == [] and not server.db.files


def test_unsupported_file_is_refused_before_anything_is_sent(server, repo, house):
    with pytest.raises(RepositoryError, match="scan.gif"):
        repo.add_expense(house.id, new_expense(attachments=(invoice("scan.gif"),)))
    assert server.db.tables["expenses"] == []


@pytest.mark.parametrize(("down", "message"), [
    ("192.168.1.10", "Cannot reach the Bastion API at http://192.168.1.10:8000"),
])
def test_unreachable_api(server, repo, down, message):
    server.down = down
    with pytest.raises(RepositoryError, match=message):
        repo.list_houses()


def test_viewer_gets_a_clear_refusal(server, repo, house):
    server.db.set_role(str(house.id), "viewer")
    with pytest.raises(RepositoryError, match="Not allowed"):
        repo.add_room(house.id, "Bath", D("1"))


def test_drafts_stay_on_the_device(server, repo, house):
    form = ExpenseForm(house.id, date(2026, 12, 1), supplier="Shop")
    sent = len(server.requests)
    repo.save_draft(form)
    assert [d.supplier for d in repo.list_drafts(house.id)] == ["Shop"]
    repo.delete_draft(house.id, form.id)
    assert repo.list_drafts(house.id) == [] and len(server.requests) == sent


# Settings


def test_settings_from_environment_and_file(tmp_path):
    file = tmp_path / ".env"
    file.write_text(
        "﻿# comment\nSUPABASE_URL=https://a.supabase.co/\n"
        "SUPABASE_ANON_KEY='sb_publishable_file'\n", encoding="utf-8")
    config = load_config({"BASTION_API_URL": "http://10.0.0.5:8000/"}, [file])
    assert config == Config("http://10.0.0.5:8000", "https://a.supabase.co", "sb_publishable_file")
    assert config.can_sign_in and "sb_publishable_file" not in repr(config)


def test_without_settings_only_the_demo_works():
    config = load_config({}, [])
    assert not config.can_sign_in and config.api_url == "http://127.0.0.1:8000"


@pytest.mark.parametrize("values", [
    {"SUPABASE_ANON_KEY": "sb_secret_abc"},
    {"SUPABASE_ANON_KEY": "eyJhbGciOiJIUzI1NiJ9.eyJyb2xlIjoic2VydmljZV9yb2xlIn0.x"},
    {"SUPABASE_URL": "http://a.supabase.co"},
    {"BASTION_API_URL": "http://example.com"},
    {"BASTION_API_URL": "ftp://192.168.1.2"},
])
def test_unsafe_settings_are_refused(values):
    with pytest.raises(ConfigError):
        load_config(values, [])


@pytest.mark.parametrize("url", [
    "http://localhost:8000", "http://192.168.1.2:8000", "http://my-pc.local:8000",
    "http://my-pc:8000", "https://api.example.com"])
def test_api_addresses_allowed(url):
    assert load_config({"BASTION_API_URL": url}, []).api_url == url


# Screens over the API


def test_screens_with_real_data(server, repo, house):
    from ui import BastionApp

    class Page:
        width, web, navigation_bar, floating_action_button = 375, True, None, None
        platform = None

        def __init__(self):
            self.controls, self.dialogs = [], []

        def update(self):
            pass

        def show_dialog(self, dialog):
            self.dialogs.append(dialog)

        def pop_dialog(self):
            pass

    saved = repo.add_expense(house.id, new_expense(attachments=(invoice(),)))
    page, messages = Page(), []
    app = BastionApp(page, repo, messages.append)
    app.render()

    show_expense(app, saved)
    buttons = page.dialogs[-1].content.controls
    assert any((getattr(c, "url", None) or "").startswith("https://") for c in buttons)

    app.delete(saved)
    assert repo.list_expenses(house.id) == []
    page.dialogs[-1].action.on_click(None)  # Undo
    assert len(repo.list_expenses(house.id)) == 1 and len(server.db.files) == 1

    server.down = "192.168.1.10"
    app.add_expense()  # already loaded, so the form still opens
    app.leave_form()
    app.reload()
    assert app.house.id == house.id
    app.sign_out()
    assert messages == [""]


def test_link_served_by_the_api_is_completed_with_its_address(monkeypatch):
    repo = HttpRepository.__new__(HttpRepository)
    repo.api_url = "http://192.168.1.10:8000/"
    monkeypatch.setattr(repo, "_send", lambda *a: httpx.Response(200, json={"url": "/files/t.s"}))
    expense = SimpleNamespace(house_id="h", id="e")
    link = repo.attachment_url(expense, SimpleNamespace(remote_id="f"))
    assert link == "http://192.168.1.10:8000/files/t.s"


def test_property_round_trip(repo, house):
    repo.save_finance(house.id, Finance(purchase_price=D("100000.00"), area_m2=D("80.00")))
    repo.add_payment(house.id, Payment(None, date(2026, 12, 1), "Deposit", D("10000.00")))
    repo.add_comparable(
        house.id, Comparable(None, "T2", D("90000.00"), D("75.00"), True, date(2026, 12, 1))
    )
    repo.add_document(house.id, "contract", invoice())
    found = repo.property(house.id)
    result = found.valuation(D("0"))
    assert (result.remaining, result.value) == (D("90000.00"), D("96000.00"))
    [document] = found.documents
    assert repo.document_url(house.id, document)
    repo.delete_document(house.id, document.id)
    repo.delete_payment(house.id, found.payments[0].id)
    assert not repo.property(house.id).documents and not repo.property(house.id).payments


def test_profile_and_costs_round_trip(repo, house):
    profile = Profile(property_type="apartment", build_year=1990, city="Porto",
                      appraisal_value=D("150000.00"), appraisal_date=date(2026, 6, 1))
    repo.save_profile(house.id, profile)
    repo.add_cost(house.id, FixedCost(None, "condominium", D("40.00"), "quarterly"))
    found = repo.property(house.id)
    assert found.profile == profile and found.yearly_costs() == D("160.00")
    repo.delete_cost(house.id, found.costs[0].id)
    assert not repo.property(house.id).costs
