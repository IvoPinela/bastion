"""Scanner registration, scan ingestion and the device and alert endpoints.

The database and the analysis package are faked: no Supabase project is needed.
"""

import hashlib
from datetime import UTC, datetime, timedelta
from uuid import uuid4

import httpx
import pytest
from fastapi.testclient import TestClient
from postgrest import APIError

from app.auth import CurrentUser, get_current_user
from app.config import get_settings
from app.db import get_supabase
from app.main import create_app
from app.network import db as network_db
from app.network import router as network_router

HOUSE = str(uuid4())
SCANNER = str(uuid4())
DEVICE = str(uuid4())
ALERT = str(uuid4())
ROOM = str(uuid4())
TOKEN = "scanner-token-for-tests-only-0123456789abcdef"
NOW = (datetime.now(UTC) - timedelta(minutes=1)).isoformat()


class Result:
    """An int stands for the row count of a request that returns no rows."""

    def __init__(self, response):
        counted = isinstance(response, int)
        self.data, self.count = ([], response) if counted else (response, None)


class Query:
    """Records a PostgREST call chain and returns the queued response."""

    def __init__(self, db, name, args=None):
        self.db, self.name, self.args, self.calls = db, name, args, []

    def __getattr__(self, method):
        def record(*args, **kwargs):
            self.calls.append((method, args, kwargs))
            return self

        return record

    def execute(self):
        response = self.db.responses[self.name].pop(0)
        if isinstance(response, Exception):
            raise response
        return Result(response)

    def call(self, method):
        return [(args, kwargs) for name, args, kwargs in self.calls if name == method]


class FakeDb:
    def __init__(self):
        self.responses, self.queries = {}, []

    def queue(self, name, *responses):
        self.responses.setdefault(name, []).extend(responses)

    def table(self, name):
        self.queries.append(Query(self, name))
        return self.queries[-1]

    def rpc(self, name, args):
        self.queries.append(Query(self, name, args))
        return self.queries[-1]


@pytest.fixture
def user_db():
    return FakeDb()


@pytest.fixture
def anon_db():
    return FakeDb()


@pytest.fixture
def analysed(monkeypatch):
    """Stand-in for app.security_rules.analyse, recording what it was given."""
    calls = []

    def analyse(state, scan):
        calls.append((state, scan))
        return [{"mac": "aa:bb:cc:dd:ee:ff", "kind": "new_device",
                 "severity": "info", "message": "New device"}]

    monkeypatch.setattr(network_router, "analyse", analyse)
    return calls


@pytest.fixture
def client(user_db, anon_db):
    app = create_app()
    app.dependency_overrides[get_current_user] = lambda: CurrentUser(uuid4(), None, "jwt")
    app.dependency_overrides[get_supabase] = lambda: user_db
    app.dependency_overrides[network_db.get_anon_client] = lambda: anon_db
    return TestClient(app)


def api_error(code):
    return APIError({"code": code, "message": "internal database detail"})


def scanner_row(**overrides):
    return {"id": SCANNER, "house_id": HOUSE, "name": "Hallway Pi", "revoked_at": None,
            "last_seen_at": None, **overrides}


def device_row(**overrides):
    return {
        "id": DEVICE, "house_id": HOUSE, "mac": "aa:bb:cc:dd:ee:ff", "ip": "192.168.1.10",
        "hostname": "tv", "vendor": None, "name": None, "room_id": None, "known": False,
        "first_seen_at": NOW, "last_seen_at": NOW,
        "ports": [{"port": 80, "protocol": "tcp", "service": "http", "open": True,
                   "first_seen_at": NOW, "last_seen_at": NOW}],
        **overrides}


def alert_row(**overrides):
    return {"id": ALERT, "house_id": HOUSE, "device_id": DEVICE, "kind": "new_device",
            "severity": "info", "message": "New device", "created_at": NOW,
            "acknowledged_at": None, **overrides}


def a_device(**overrides):
    return {"mac": "AA-BB-CC-DD-EE-FF", "ip": "192.168.1.10", "hostname": "tv",
            "vendor": "Acme", "ports": [{"port": 80, "protocol": "tcp", "service": "http"}],
            **overrides}


def a_scan(*devices, **overrides):
    return {"scanned_at": NOW, "devices": list(devices) or [a_device()], **overrides}


def post_scan(client, body, token=TOKEN):
    headers = {"X-Scanner-Token": token} if token is not None else {}
    if isinstance(body, (bytes, str)):
        return client.post("/scans", content=body, headers=headers)
    return client.post("/scans", json=body, headers=headers)


def ready(anon_db):
    anon_db.queue("scanner_state", {"house_id": HOUSE, "devices": []})
    anon_db.queue("submit_scan", {"devices": 1, "alerts": 1})


# --- Scanner registration and revocation -------------------------------------------


def test_registration_shows_the_token_once_and_stores_only_its_hash(client, user_db):
    user_db.queue("scanners", [], [scanner_row()], [scanner_row()])

    response = client.post(f"/houses/{HOUSE}/scanners", json={"name": " Hallway Pi "})

    assert response.status_code == 201
    token = response.json()["token"]
    assert len(token) >= 43
    assert response.headers["Cache-Control"] == "no-store"
    (row,), options = user_db.queries[0].call("insert")[0]
    assert row["token_hash"] == hashlib.sha256(token.encode()).hexdigest()
    assert (row["house_id"], row["name"]) == (HOUSE, "Hallway Pi")
    assert token not in str(user_db.queries[0].calls)
    assert options["returning"] == "minimal"
    assert "token_hash" not in response.text

    listed = client.get(f"/houses/{HOUSE}/scanners")
    assert listed.status_code == 200
    assert "token" not in listed.text
    assert "token_hash" not in str(user_db.queries[-1].call("select"))


def test_each_scanner_gets_a_different_token(client, user_db):
    user_db.queue("scanners", [], [scanner_row()], [], [scanner_row()])
    url = f"/houses/{HOUSE}/scanners"
    first = client.post(url, json={"name": "a"}).json()["token"]
    second = client.post(url, json={"name": "b"}).json()["token"]
    assert first != second


@pytest.mark.parametrize("body", [{}, {"name": " "}, {"name": "x" * 101},
                                  {"name": "a", "token_hash": "0" * 64}])
def test_bad_registration_is_rejected(client, user_db, body):
    assert client.post(f"/houses/{HOUSE}/scanners", json=body).status_code == 422
    assert user_db.queries == []


def test_registration_refused_by_rls_is_403(client, user_db):
    user_db.queue("scanners", api_error("42501"))
    response = client.post(f"/houses/{HOUSE}/scanners", json={"name": "a"})
    assert response.status_code == 403
    assert "internal" not in response.text
    assert "token" not in response.json()


def test_revocation(client, user_db):
    user_db.queue("scanners", 1)
    response = client.delete(f"/houses/{HOUSE}/scanners/{SCANNER}")
    assert response.status_code == 204
    query = user_db.queries[0]
    ((values,), options), = query.call("update")
    assert list(values) == ["revoked_at"]
    # token_hash is not readable, so the updated row must not be asked back.
    assert options == {"count": "exact", "returning": "minimal"}
    assert (("id", SCANNER), {}) in query.call("eq")
    assert (("house_id", HOUSE), {}) in query.call("eq")


def test_revoking_an_invisible_scanner_is_404(client, user_db):
    user_db.queue("scanners", 0)
    assert client.delete(f"/houses/{HOUSE}/scanners/{SCANNER}").status_code == 404


@pytest.mark.parametrize("method, path", [
    ("post", "scanners"), ("get", "scanners"), ("delete", f"scanners/{SCANNER}"),
    ("get", "devices"), ("patch", f"devices/{DEVICE}"),
    ("get", "alerts"), ("patch", f"alerts/{ALERT}")])
def test_user_endpoints_require_a_signed_in_user(method, path):
    response = TestClient(create_app()).request(method, f"/houses/{HOUSE}/{path}", json={})
    assert response.status_code == 401


def test_requests_respect_the_column_grants(settings, monkeypatch):
    """With the real client: token_hash is written but never asked back."""
    sent = []
    real_send = httpx.Client.send

    def send(self, request, **kwargs):
        if request.url.host != "unit-test.supabase.co":
            return real_send(self, request, **kwargs)
        sent.append(request)
        if request.method == "POST":
            return httpx.Response(201, request=request)
        if request.method == "PATCH":
            return httpx.Response(204, headers={"Content-Range": "0-0/1"}, request=request)
        return httpx.Response(200, json=[scanner_row()], request=request)

    monkeypatch.setattr(httpx.Client, "send", send)
    app = create_app()
    app.dependency_overrides[get_current_user] = lambda: CurrentUser(uuid4(), None, "jwt")
    app.dependency_overrides[get_settings] = lambda: settings
    real = TestClient(app)

    assert real.post(f"/houses/{HOUSE}/scanners", json={"name": "a"}).status_code == 201
    assert real.delete(f"/houses/{HOUSE}/scanners/{SCANNER}").status_code == 204

    insert, select, update = sent
    assert "return=minimal" in insert.headers["Prefer"]
    assert "return=minimal" in update.headers["Prefer"]
    assert "count=exact" in update.headers["Prefer"]
    assert select.url.params["select"] == "id,house_id,name,revoked_at,last_seen_at"


# --- Scan ingestion ------------------------------------------------------------------


def test_scan_is_analysed_and_submitted(client, anon_db, analysed):
    state = {"house_id": HOUSE, "devices": []}
    anon_db.queue("scanner_state", state)
    anon_db.queue("submit_scan", {"devices": 1, "alerts": 1})

    response = post_scan(client, a_scan())

    assert (response.status_code, response.json()) == (200, {"devices": 1, "alerts": 1})
    first, second = anon_db.queries
    assert (first.name, first.args) == ("scanner_state", {"p_token": TOKEN})
    assert second.name == "submit_scan"
    assert set(second.args) == {"p_token", "p_scan", "p_alerts"}
    assert second.args["p_alerts"][0]["kind"] == "new_device"
    device = second.args["p_scan"]["devices"][0]
    assert device["mac"] == "aa:bb:cc:dd:ee:ff"
    assert device["ports"] == [{"port": 80, "protocol": "tcp", "service": "http"}]
    assert analysed == [(state, second.args["p_scan"])]


def test_untrusted_text_is_cleaned_and_truncated(client, anon_db, analysed):
    ready(anon_db)
    device = a_device(hostname="a\x00b\n\x1b[31m\u202e" + "x" * 500, vendor="  ",
                      ports=[{"port": 22, "protocol": "tcp", "service": "s" * 500}])
    assert post_scan(client, a_scan(device)).status_code == 200
    sent = anon_db.queries[1].args["p_scan"]["devices"][0]
    assert sent["hostname"].startswith("ab[31mxxx")
    assert len(sent["hostname"]) == 253
    assert sent["vendor"] is None
    assert len(sent["ports"][0]["service"]) == 100


def test_optional_fields_may_be_missing(client, anon_db, analysed):
    ready(anon_db)
    device = {"mac": "aa:bb:cc:dd:ee:ff", "ip": "10.0.0.2"}
    assert post_scan(client, a_scan(device)).status_code == 200
    sent = anon_db.queries[1].args["p_scan"]["devices"][0]
    assert (sent["hostname"], sent["vendor"], sent["ports"]) == (None, None, [])


def test_repeated_macs_and_ports_are_merged(client, anon_db, analysed):
    ready(anon_db)
    ssh = {"port": 22, "protocol": "tcp", "service": "ssh"}
    scan = a_scan(a_device(ports=[ssh, ssh]),
                  a_device(mac="aa:bb:cc:dd:ee:ff", ip="192.168.1.11"))
    assert post_scan(client, scan).status_code == 200
    devices = anon_db.queries[1].args["p_scan"]["devices"]
    assert len(devices) == 1
    assert devices[0]["ip"] == "192.168.1.10"
    assert [p["port"] for p in devices[0]["ports"]] == [22, 80]


def test_an_empty_network_is_a_valid_scan(client, anon_db, analysed):
    ready(anon_db)
    assert post_scan(client, {"scanned_at": NOW, "devices": []}).status_code == 200


@pytest.mark.parametrize("scan", [
    {"devices": []},
    a_scan(scanned_at="2026-12-30T10:00:00"),
    a_scan(scanned_at=(datetime.now(UTC) + timedelta(days=1)).isoformat()),
    a_scan(house_id=HOUSE),
    a_scan(a_device(mac="not-a-mac")),
    a_scan(a_device(ip="8.8.8.8")),
    a_scan(a_device(ip="127.0.0.1")),
    a_scan(a_device(ip="172.32.0.1")),
    a_scan(a_device(ip="fe80::1")),
    a_scan(a_device(ip="192.168.1.0/24")),
    a_scan(a_device(known=True)),
    a_scan(a_device(hostname=7)),
    a_scan(a_device(ports=[{"port": 0, "protocol": "tcp"}])),
    a_scan(a_device(ports=[{"port": 65536, "protocol": "tcp"}])),
    a_scan(a_device(ports=[{"port": "80", "protocol": "tcp"}])),
    a_scan(a_device(ports=[{"port": 80, "protocol": "icmp"}])),
    a_scan(a_device(ports=[{"port": n, "protocol": "tcp"} for n in range(1, 1026)])),
    a_scan(*[a_device()] * 1025),
    a_scan(*[a_device(mac=f"aa:bb:cc:dd:00:{d:02x}",
                      ports=[{"port": n, "protocol": "tcp"} for n in range(1, 1001)])
             for d in range(9)]),
])
def test_invalid_scans_are_rejected_before_submission(client, anon_db, analysed, scan):
    ready(anon_db)
    response = post_scan(client, scan)
    assert response.status_code == 422
    assert len(response.json()["detail"]) <= 10
    assert [q.name for q in anon_db.queries] == ["scanner_state"]
    assert analysed == []


@pytest.mark.parametrize("body", [b"", b"not json", b"[" * 100_000, b"\xff\xfe"])
def test_malformed_bodies_are_rejected(client, anon_db, analysed, body):
    ready(anon_db)
    assert post_scan(client, body).status_code == 422
    assert analysed == []


def test_oversized_body_is_rejected(client, anon_db, analysed):
    ready(anon_db)
    body = b" " * (network_router.MAX_BODY_BYTES + 1)
    assert post_scan(client, body).status_code == 413
    anon_db.queue("scanner_state", {"house_id": HOUSE, "devices": []})
    chunked = client.post("/scans", content=iter([body]), headers={"X-Scanner-Token": TOKEN})
    assert chunked.status_code == 413
    assert analysed == []


@pytest.mark.parametrize("token", [None, "", "short", "x" * 201, "has a space" * 5])
def test_missing_or_malformed_token_never_reaches_the_database(client, anon_db, token):
    assert post_scan(client, a_scan(), token).status_code == 401
    assert anon_db.queries == []


@pytest.mark.parametrize("response", [api_error("28000"), None])
def test_unknown_or_revoked_token_is_401(client, anon_db, analysed, response):
    anon_db.queue("scanner_state", response)
    # The body is invalid on purpose: it must not be looked at before the token.
    result = post_scan(client, b"not json")
    assert result.status_code == 401
    assert "internal" not in result.text
    assert analysed == []


def test_token_revoked_between_the_two_calls_is_401(client, anon_db, analysed):
    anon_db.queue("scanner_state", {"house_id": HOUSE, "devices": []})
    anon_db.queue("submit_scan", api_error("28000"))
    assert post_scan(client, a_scan()).status_code == 401


@pytest.mark.parametrize("error, status", [
    (api_error("23514"), 422), (api_error("22023"), 422), (api_error("54000"), 413),
    (api_error("PGRST202"), 503),
    (api_error("42501"), 503), (httpx.ConnectError("down"), 503)])
def test_database_failures(client, anon_db, analysed, error, status):
    anon_db.queue("scanner_state", {"house_id": HOUSE, "devices": []})
    anon_db.queue("submit_scan", error)
    response = post_scan(client, a_scan())
    assert response.status_code == status
    assert "internal" not in response.text
    assert TOKEN not in response.text


def test_anon_client_carries_only_the_anon_key(settings):
    clients = network_db.get_anon_client(settings)
    anon = next(clients)
    key = settings.supabase_anon_key.get_secret_value()
    assert anon.postgrest.headers["apikey"] == key
    assert anon.postgrest.headers["Authorization"] == f"Bearer {key}"
    clients.close()


# --- Devices and alerts --------------------------------------------------------------


def test_list_devices(client, user_db):
    user_db.queue("devices", [device_row()])
    response = client.get(f"/houses/{HOUSE}/devices", params={"known": "false"})
    assert response.status_code == 200
    assert response.json()[0]["ports"][0]["port"] == 80
    query = user_db.queries[0]
    assert (("house_id", HOUSE), {}) in query.call("eq")
    assert (("known", False), {}) in query.call("eq")
    assert query.call("range") == [((0, 99), {})]


def test_list_limit_is_bounded(client, user_db):
    for path in ("devices", "alerts"):
        assert client.get(f"/houses/{HOUSE}/{path}?limit=501").status_code == 422
    assert user_db.queries == []


def test_update_device_sends_only_the_given_fields(client, user_db):
    user_db.queue("devices", [device_row()],
                  [device_row(name="TV", room_id=ROOM, known=True)])
    response = client.patch(f"/houses/{HOUSE}/devices/{DEVICE}",
                            json={"name": "TV", "room_id": ROOM, "known": True})
    assert response.status_code == 200
    assert response.json()["name"] == "TV"
    update = user_db.queries[0]
    assert update.call("update")[0][0] == ({"name": "TV", "room_id": ROOM, "known": True},)
    assert (("house_id", HOUSE), {}) in update.call("eq")

    user_db.queue("devices", [device_row()], [device_row()])
    client.patch(f"/houses/{HOUSE}/devices/{DEVICE}", json={"room_id": None})
    assert user_db.queries[2].call("update")[0][0] == ({"room_id": None},)


@pytest.mark.parametrize("body", [{}, {"known": None}, {"mac": "aa"}, {"name": "x" * 101}])
def test_bad_device_updates_are_rejected(client, user_db, body):
    assert client.patch(f"/houses/{HOUSE}/devices/{DEVICE}", json=body).status_code == 422
    assert user_db.queries == []


@pytest.mark.parametrize("path, table, body", [
    (f"devices/{DEVICE}", "devices", {"known": True}),
    (f"alerts/{ALERT}", "alerts", {"acknowledged": True})])
def test_update_of_an_invisible_row_is_404(client, user_db, path, table, body):
    user_db.queue(table, [])
    assert client.patch(f"/houses/{HOUSE}/{path}", json=body).status_code == 404


def test_room_of_another_house_is_422(client, user_db):
    user_db.queue("devices", api_error("23503"))
    response = client.patch(f"/houses/{HOUSE}/devices/{DEVICE}", json={"room_id": ROOM})
    assert response.status_code == 422
    assert "internal" not in response.text


def test_list_alerts(client, user_db):
    user_db.queue("alerts", [alert_row()], [])
    response = client.get(f"/houses/{HOUSE}/alerts", params={"acknowledged": "false"})
    assert response.status_code == 200
    assert response.json()[0]["kind"] == "new_device"
    assert user_db.queries[0].call("is_") == [(("acknowledged_at", "null"), {})]
    client.get(f"/houses/{HOUSE}/alerts", params={"acknowledged": "true"})
    assert user_db.queries[1].call("filter") == [(("acknowledged_at", "not.is", "null"), {})]


@pytest.mark.parametrize("acknowledged", [True, False])
def test_acknowledge_alert(client, user_db, acknowledged):
    user_db.queue("alerts", [alert_row(acknowledged_at=NOW if acknowledged else None)])
    response = client.patch(f"/houses/{HOUSE}/alerts/{ALERT}",
                            json={"acknowledged": acknowledged})
    assert response.status_code == 200
    ((values,), _), = user_db.queries[0].call("update")
    assert (values["acknowledged_at"] is not None) is acknowledged
