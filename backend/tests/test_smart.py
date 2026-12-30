"""Home Assistant routes, against an invented Home Assistant in memory."""

import json
import logging
from types import SimpleNamespace
from uuid import uuid4

import httpx
import pytest
from pydantic import SecretStr

from app.config import get_settings
from app.main import create_app
from app.routes import smart
from app.services.home_assistant import HomeAssistant
from tests.test_api import api, base, db, house, ok  # noqa: F401

TOKEN = "ha-long-lived-secret-token"


def state(entity_id, value="off", **attributes):
    return {"entity_id": entity_id, "state": value, "attributes": attributes}


class FakeHa:
    def __init__(self):
        self.states = {
            s["entity_id"]: s for s in (
                state("light.kitchen", "on", friendly_name="Ceiling"),
                state("switch.coffee"),
                state("sensor.temperature", "21", unit_of_measurement="°C"),
                state("fan.attic", "unavailable"),
                state("lock.front_door", "locked"),
                state("cover.garage", "closed"),
                state("alarm_control_panel.home", "armed_away"),
                state("script.open_all"),
            )
        }
        self.requests = []
        self.admin = True
        self.fail = None  # status code or exception for every request

    def handle(self, request: httpx.Request) -> httpx.Response:
        self.requests.append(request)
        assert request.url.host == "ha.test"
        assert request.headers["Authorization"] == f"Bearer {TOKEN}"
        if isinstance(self.fail, Exception):
            raise self.fail
        if self.fail:
            return httpx.Response(
                self.fail, text=f"secret {TOKEN}", headers={"Location": "http://evil.test/"})
        path = request.url.path.removeprefix("/api/")
        if path == "states":
            return httpx.Response(200, json=list(self.states.values()))
        if path.startswith("states/"):
            found = self.states.get(path.removeprefix("states/"))
            return httpx.Response(200, json=found) if found else httpx.Response(404)
        if path == "template":
            if not self.admin:
                return httpx.Response(401)
            return httpx.Response(
                200, text=json.dumps([["Kitchen", ["light.kitchen", "switch.coffee"]]]))
        _, domain, service = path.split("/")
        entity = self.states[json.loads(request.content)["entity_id"]]
        assert entity["entity_id"].startswith(f"{domain}.")
        entity["state"] = {"turn_on": "on", "turn_off": "off"}[service]
        return httpx.Response(200, json=[entity])


@pytest.fixture
def ha():
    return FakeHa()


@pytest.fixture
def config(house):
    return SimpleNamespace(
        ha_url="http://ha.test:8123", ha_token=SecretStr(TOKEN), ha_house_id=house["id"])


@pytest.fixture
def url(api, base, ha, config):
    # Works before and after main.py includes the router.
    if "/houses/{house_id}/smart" not in create_app().openapi()["paths"]:
        api.app.include_router(smart.router)
    api.app.dependency_overrides[get_settings] = lambda: config
    api.app.dependency_overrides[smart.ha_transport] = lambda: httpx.MockTransport(ha.handle)
    return f"{base}/smart"


def switch(api, url, entity, on=True):
    return api.put(f"{url}/devices/{entity}", json={"on": on})


def test_lists_only_allowed_domains_by_area(api, url):
    home = ok(api.get(url))
    assert home["status"] == "ok" and home["areas_known"]
    found = {d["entity_id"]: d for d in home["devices"]}
    assert set(found) == {"light.kitchen", "switch.coffee", "sensor.temperature", "fan.attic"}
    assert found["light.kitchen"]["area"] == "Kitchen"
    assert not found["sensor.temperature"]["controllable"]
    assert not found["fan.attic"]["available"]


def test_without_an_admin_token_there_are_no_areas(api, url, ha):
    ha.admin = False
    home = ok(api.get(url))
    assert home["status"] == "ok" and not home["areas_known"]
    assert {d["area"] for d in home["devices"]} == {None}


def test_switching_calls_the_service(api, url, ha):
    assert ok(switch(api, url, "switch.coffee"))["state"] == "on"
    assert ha.requests[-1].url.path == "/api/services/switch/turn_on"
    assert ok(switch(api, url, "switch.coffee", on=False))["state"] == "off"
    ok(switch(api, url, "switch.missing"), 404)


@pytest.mark.parametrize("entity", [
    "lock.front_door", "cover.garage", "alarm_control_panel.home", "script.open_all",
    "sensor.temperature", "light.Kitchen", "light.a%2F..%2Fb", "homeassistant.restart",
])
def test_nothing_else_can_be_named(api, url, ha, entity):
    assert switch(api, url, entity).status_code in (404, 422)
    assert ha.requests == []


@pytest.mark.parametrize("body", [{}, {"on": "yes"}, {"on": True, "entity_id": "lock.x"}])
def test_bad_bodies_are_refused(api, url, ha, body):
    ok(api.put(f"{url}/devices/switch.coffee", json=body), 422)
    assert ha.requests == []


def test_editors_may_and_viewers_may_not(api, db, house, url, ha):
    db.set_role(house["id"], "editor")
    ok(switch(api, url, "switch.coffee"))
    db.set_role(house["id"], "viewer")
    ha.requests.clear()
    ok(api.get(url), 403)
    ok(switch(api, url, "switch.coffee"), 403)
    assert ha.requests == []


def test_another_house_sees_not_configured(api, url, ha):
    other = ok(api.post("/houses", json={"name": "Other", "budget": "1"}), 201)
    path = f"/houses/{other['id']}/smart"
    assert ok(api.get(path)) == {"status": "not_configured", "areas_known": False, "devices": []}
    ok(switch(api, path, "switch.coffee"), 404)
    assert ha.requests == []


def test_a_house_of_someone_else_is_not_found(api, url, ha):
    ok(api.get(f"/houses/{uuid4()}/smart"), 404)
    ok(switch(api, f"/houses/{uuid4()}/smart", "switch.coffee"), 404)
    del api.headers["Authorization"]
    ok(api.get(url), 401)
    assert ha.requests == []


@pytest.mark.parametrize("field, value", [
    ("ha_url", ""), ("ha_url", "file:///etc/passwd"), ("ha_url", "ftp://ha.test"),
    ("ha_url", "http://user:pass@ha.test"), ("ha_url", "http://ha.test?x=1"),
    ("ha_token", SecretStr("")), ("ha_token", SecretStr("two\nlines")),
    ("ha_token", SecretStr("nãoascii")), ("ha_house_id", ""), ("ha_house_id", "home"),
])
def test_unusable_settings_are_not_configured(api, url, ha, config, field, value):
    setattr(config, field, value)
    assert ok(api.get(url))["status"] == "not_configured"
    assert ha.requests == []


@pytest.mark.parametrize("fail, status, code", [
    (401, "token_refused", 502), (403, "token_refused", 502), (500, "unreachable", 503),
    (302, "unreachable", 503), (httpx.ConnectError(TOKEN), "unreachable", 503),
    (httpx.ReadTimeout(TOKEN), "unreachable", 503),
])
def test_failures_never_show_the_token(api, url, ha, caplog, fail, status, code):
    caplog.set_level(logging.DEBUG)
    ha.fail = fail
    read = api.get(url)
    assert ok(read)["status"] == status
    written = switch(api, url, "switch.coffee")
    ok(written, code)
    assert TOKEN not in read.text + written.text + caplog.text
    # One request each: the redirect was not followed.
    assert len(ha.requests) == 2


def test_the_token_is_not_printed():
    assert TOKEN not in repr(HomeAssistant.configure("https://ha.test", TOKEN))
