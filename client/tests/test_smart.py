"""Smart home: the demo, the screen and the HTTP repository."""

from types import SimpleNamespace
from uuid import uuid4

import flet as ft
import httpx
import pytest

import i18n
from data.demo import demo_repository
from data.http import HttpRepository
from data.memory import InMemoryRepository
from data.repository import RepositoryError
from data.smart import SmartDevice, SmartHome, SmartHttp, SmartMemory
from screens.smart import smart_view, state_text


def _with(mixin, repository):
    """``repository`` with ``mixin``, before and after it inherits it itself."""
    if issubclass(repository, mixin):
        return repository
    return type(repository.__name__, (mixin, repository), {})


def _demo():
    repo = demo_repository()
    repo.__class__ = _with(SmartMemory, type(repo))
    return repo


def _app(repo, house=None):
    log = []
    return SimpleNamespace(
        repo=repo, house=house or repo.list_houses()[0], log=log,
        render=lambda: log.append("render"), reload=lambda: log.append("reload"),
        notify=log.append, attempt=lambda action: action(),
    )


def _walk(control):
    yield control
    for name in ("content", "controls", "title"):
        child = getattr(control, name, None)
        for item in child if isinstance(child, list) else [child]:
            if isinstance(item, ft.Control):
                yield from _walk(item)


def _all(app, kind):
    return [c for root in smart_view(app) for c in _walk(root) if isinstance(c, kind)]


def _texts(app):
    return " ".join(str(t.value) for t in _all(app, ft.Text))


def test_demo_devices_can_be_switched():
    repo = _demo()
    home, cottage = repo.list_houses()
    app = _app(repo)
    switches = _all(app, ft.Switch)
    assert switches and any(s.disabled for s in switches)
    lamp = next(s for s in switches if s.tooltip == "Floor lamp")
    lamp.value = True
    lamp.on_change(SimpleNamespace(control=lamp))
    assert app.log == ["render"]
    assert next(d for d in repo.smart_home(home.id).devices if d.name == "Floor lamp").on
    assert repo.smart_home(cottage.id).status == "not_configured"


@pytest.mark.parametrize("entity", [
    "sensor.kitchen_temperature", "light.bedroom", "lock.front_door"])
def test_only_available_switches_can_be_switched(entity):
    repo = _demo()
    with pytest.raises(RepositoryError):
        repo.set_smart_device(repo.list_houses()[0].id, entity, True)


def test_setup_steps_show_the_house_id_when_not_configured():
    repo = _demo()
    cottage = repo.list_houses()[1]
    assert f"HA_HOUSE_ID={cottage.id}" in _texts(_app(repo, cottage))


@pytest.mark.parametrize("status, words", [
    ("unreachable", "not answering"), ("token_refused", "refused the token"),
    ("ok", "no lights")])
def test_problems_are_explained(status, words, monkeypatch):
    monkeypatch.setattr(i18n, "_fallback", "en")
    repo = SimpleNamespace(smart_home=lambda house_id: SmartHome(status), is_demo=False)
    assert words in _texts(_app(repo, SimpleNamespace(id=uuid4())))


def test_a_refusal_stays_on_the_screen():
    def refuse(house_id):
        raise RepositoryError("Not allowed for this house")

    repo = SimpleNamespace(smart_home=refuse, is_demo=False)
    assert "Not allowed" in _texts(_app(repo, SimpleNamespace(id=uuid4())))


def test_state_words(monkeypatch):
    monkeypatch.setattr(i18n, "_fallback", "pt")
    window = SmartDevice("binary_sensor.w", "W", "binary_sensor", "on", device_class="window")
    assert state_text(window) == "Aberta"
    assert state_text(SmartDevice("sensor.t", "T", "sensor", "21", "°C")) == "21 °C"


def test_http_reads_switches_and_forgets():
    requests = []
    house_id = uuid4()
    row = {
        "entity_id": "light.a", "name": "A", "kind": "light", "state": "off", "unit": None,
        "device_class": None, "area": "Kitchen", "available": True, "controllable": True,
    }

    def handle(request):
        requests.append((request.method, request.url.path))
        if request.method == "PUT":
            return httpx.Response(503, json={"detail": "Home Assistant is unreachable"})
        return httpx.Response(200, json={"status": "ok", "areas_known": True, "devices": [row]})

    session = SimpleNamespace(expiring=False, access_token="t")
    repo = _with(SmartHttp, HttpRepository)(
        "http://api.test", None, session, transport=httpx.MockTransport(handle))
    repo._cache["other"] = 1
    assert repo.smart_home(house_id).devices[0].area == "Kitchen"
    repo.smart_home(house_id)
    assert len(requests) == 1
    with pytest.raises(RepositoryError, match="Home Assistant"):
        repo.set_smart_device(house_id, "light.a", True)
    repo.smart_home(house_id)
    assert requests[1] == ("PUT", f"/houses/{house_id}/smart/devices/light.a")
    assert len(requests) == 3 and repo._cache["other"] == 1


def test_memory_outside_the_demo_is_not_configured():
    repo = _with(SmartMemory, InMemoryRepository)()
    house = repo.add_house("Home", 0)
    assert repo.smart_home(house.id).status == "not_configured"


def test_many_sensors_are_folded_away():
    sensors = tuple(SmartDevice(f"sensor.s{n}", f"S{n}", "sensor", "1") for n in range(7))
    repo = SimpleNamespace(smart_home=lambda house_id: SmartHome("ok", sensors), is_demo=False)
    [tile] = _all(_app(repo, SimpleNamespace(id=uuid4())), ft.ExpansionTile)
    assert len(tile.controls) == 7
