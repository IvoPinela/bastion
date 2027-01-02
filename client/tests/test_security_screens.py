"""Security data and screens, over the real backend application with a fake database."""

import ast
import asyncio
import hashlib
from datetime import UTC, datetime, timedelta
from pathlib import Path
from uuid import UUID, uuid4

import flet as ft
import flet.canvas as cv
import pytest

# test_http puts the backend on the path.
from test_http import CONFIG, Server, connect, fake_supabase
from test_shell import Page, shown, texts

import i18n
import ui
from app.network import db as network_db
from app.security_rules.rules import RULES
from data.demo import demo_repository
from data.http import HttpRepository
from data.memory import InMemoryRepository
from data.repository import RepositoryError
from data.security import Alert, Device, Port, Scanner, SecurityHttp, SecurityMemory
from screens import security
from screens import security_charts as charts
from screens.security import RISKS, assess, explain, seed_security, security_view

CLIENT = Path(__file__).resolve().parents[1]
NOW = datetime.now(UTC)


def _with(base, mixin):
    """The repository as it is once integrated."""
    return base if issubclass(base, mixin) else type(base.__name__, (base, mixin), {})


HttpRepo = _with(HttpRepository, SecurityHttp)
MemoryRepo = _with(InMemoryRepository, SecurityMemory)


# --- A fake database that also holds the monitoring tables ------------------------


class Result:
    def __init__(self, data, count=None):
        self.data, self.count = data, count


class Query(fake_supabase.Query):
    def insert(self, payload, returning="representation"):
        return super().insert(payload)

    def update(self, payload, count=None, returning="representation"):
        self.counted = count
        return super().update(payload)

    def is_(self, column, value):
        assert value == "null"
        self.filters.append(lambda row: row.get(column) is None)
        return self

    def filter(self, column, operator, value):
        assert (operator, value) == ("not.is", "null")
        self.filters.append(lambda row: row.get(column) is not None)
        return self

    def _select(self):
        rows = super()._select()
        if "device_ports(" in self.columns:
            for row in rows:
                row["ports"] = [
                    dict(p) for p in self.db.tables["device_ports"] if p["device_id"] == row["id"]
                ]
        return rows

    def _insert(self):
        if self.table == "scanners":
            if self.db.roles.get(self.payload["house_id"]) != "owner":
                raise fake_supabase.api_error("42501")
            self.db.tables["scanners"].append(
                {"revoked_at": None, "last_seen_at": None, **self.payload})
            return []
        return super()._insert()

    def execute(self):
        data = super().execute().data
        return Result(data, len(data) if getattr(self, "counted", None) else None)


class Call:
    def __init__(self, function, params):
        self.function, self.params = function, params

    def execute(self):
        return Result(self.function(**self.params))


class NetworkDb(fake_supabase.FakeSupabase):
    def __init__(self, user_id):
        super().__init__(user_id)
        for name in ("scanners", "devices", "device_ports", "alerts"):
            self.tables[name] = []

    def table(self, name):
        return Query(self, name)

    def rpc(self, name, params):
        return Call(getattr(self, name), params)

    def _scanner(self, token):
        digest = hashlib.sha256(token.encode()).hexdigest()
        found = [s for s in self.tables["scanners"]
                 if s["token_hash"] == digest and not s["revoked_at"]]
        if not found:
            raise fake_supabase.api_error("28000")
        return found[0]

    def _device(self, house_id, mac):
        return next((d for d in self.tables["devices"]
                     if d["house_id"] == house_id and d["mac"] == mac), None)

    def scanner_state(self, p_token):
        house_id = self._scanner(p_token)["house_id"]
        return {"house_id": house_id, "devices": [
            {"mac": d["mac"], "known": d["known"], "ports": [
                p for p in self.tables["device_ports"] if p["device_id"] == d["id"]]}
            for d in self.tables["devices"] if d["house_id"] == house_id]}

    def submit_scan(self, p_token, p_scan, p_alerts):
        scanner = self._scanner(p_token)
        house_id, when = scanner["house_id"], p_scan["scanned_at"]
        scanner["last_seen_at"] = datetime.now(UTC).isoformat()
        for found in p_scan["devices"]:
            device = self._device(house_id, found["mac"])
            if device is None:
                device = {"id": str(uuid4()), "house_id": house_id, "mac": found["mac"],
                          "name": None, "room_id": None, "known": False, "first_seen_at": when}
                self.tables["devices"].append(device)
            device.update(ip=found["ip"], hostname=found["hostname"], vendor=found["vendor"],
                          last_seen_at=when)
            ports = [p for p in self.tables["device_ports"] if p["device_id"] == device["id"]]
            for port in ports:
                port["open"] = False
            for seen in found["ports"]:
                port = next((p for p in ports if (p["port"], p["protocol"])
                             == (seen["port"], seen["protocol"])), None)
                if port is None:
                    port = {"house_id": house_id, "device_id": device["id"],
                            "first_seen_at": when}
                    self.tables["device_ports"].append(port)
                port.update(**seen, open=True, last_seen_at=when)
        for alert in p_alerts:
            self.tables["alerts"].append({
                "id": str(uuid4()), "house_id": house_id,
                "device_id": self._device(house_id, alert["mac"].lower())["id"],
                "kind": alert["kind"], "severity": alert["severity"], "message": alert["message"],
                "created_at": datetime.now(UTC).isoformat(), "acknowledged_at": None})
        return {"devices": len(p_scan["devices"]), "alerts": len(p_alerts)}


@pytest.fixture
def server():
    server = Server()
    server.db = NetworkDb(server.db.user_id)
    server.api.app.dependency_overrides[network_db.get_anon_client] = lambda: server.db
    return server


@pytest.fixture
def repo(server):
    plain = connect(server)
    return HttpRepo(CONFIG.api_url, plain.auth, plain.session, transport=plain._api._transport)


@pytest.fixture
def house(repo):
    return repo.add_house("Home", 0)


def send_scan(server, token, *devices):
    body = {"scanned_at": datetime.now(UTC).isoformat(), "devices": list(devices)}
    response = server.api.post("/scans", json=body, headers={"X-Scanner-Token": token})
    assert response.status_code == 200, response.text
    return response.json()


def found(last, *ports, hostname="box"):
    return {"mac": f"3c:52:82:00:00:{last:02x}", "ip": f"192.168.1.{last}", "hostname": hostname,
            "vendor": "Acme",
            "ports": [{"port": n, "protocol": "tcp", "service": s} for n, s in ports]}


def controls(control):
    """Every control below one, depth first."""
    if isinstance(control, list):
        for child in control:
            yield from controls(child)
        return
    yield control
    for name in ("content", "controls", "actions"):
        child = getattr(control, name, None)
        if isinstance(child, (list, ft.Control)):
            yield from controls(child)


def button(root, label):
    for control in controls(root):
        if label in (getattr(control, "content", None), getattr(control, "tooltip", None)):
            return control
    raise AssertionError(f"no button {label!r}")


@pytest.fixture(autouse=True)
def security_tab(monkeypatch):
    """Add the tab as the integration does, unless it is already there."""
    if security_view not in ui.VIEWS:
        monkeypatch.setattr(ui, "VIEWS", [*ui.VIEWS, security_view])
        monkeypatch.setattr(ui, "DESTINATIONS", [
            *ui.DESTINATIONS, ("Security", ft.Icons.SECURITY_OUTLINED, ft.Icons.SECURITY)])
    monkeypatch.setattr(i18n, "_fallback", "en")


class ClientPage(Page):
    def pop_dialog(self):
        pass


def open_screen(repo):
    page = ClientPage()
    app = ui.BastionApp(page, repo)
    app.tab = ui.VIEWS.index(security_view)
    app.render()
    return page, app


# --- Over the API -----------------------------------------------------------------


def test_scanner_token_is_returned_once_and_revoked(server, repo, house):
    scanner, token = repo.create_scanner(house.id, "Office PC")
    assert len(token) >= 32 and scanner.last_seen_at is None
    assert repo.list_scanners(house.id) == [scanner]
    assert token not in repr(repo.__dict__) + repr(repo.list_scanners(house.id))
    repo.revoke_scanner(house.id, scanner.id)
    assert repo.list_scanners(house.id)[0].revoked_at
    with pytest.raises(RepositoryError, match="Active scanner not found"):
        repo.revoke_scanner(house.id, scanner.id)
    body = {"scanned_at": datetime.now(UTC).isoformat(), "devices": []}
    answer = server.api.post("/scans", json=body, headers={"X-Scanner-Token": token})
    assert answer.status_code == 401


def test_only_the_owner_registers_a_scanner(server, repo, house):
    server.db.set_role(str(house.id), "editor")
    with pytest.raises(RepositoryError, match="Not allowed"):
        repo.create_scanner(house.id, "PC")


def test_scan_devices_and_alerts(server, repo, house):
    room = repo.add_room(house.id, "Office", 0)
    _, token = repo.create_scanner(house.id, "PC")
    send_scan(server, token, found(5, (23, "telnet"), (80, "http")))
    repo.refresh()
    [device] = repo.list_devices(house.id)
    [alert] = repo.list_alerts(house.id)
    assert [p.port for p in device.ports] == [23, 80]
    assert (alert.kind, alert.severity, alert.device_id) == ("risky_port", "critical", device.id)
    assert security.alert_ports(alert) == [(23, "tcp")]

    changed = repo.update_device(
        house.id, device.id, {"name": " Camera ", "room_id": room.id, "known": True})
    assert (changed.name, changed.room_id, changed.known) == ("Camera", room.id, True)
    assert repo.list_devices(house.id) == [changed]
    cleared = repo.update_device(house.id, device.id, {"name": None, "room_id": None})
    assert (cleared.name, cleared.room_id, cleared.known) == (None, None, True)

    repo.set_alert(house.id, alert.id, True)
    assert repo.list_alerts(house.id) == []
    assert [a.id for a in repo.list_alerts(house.id, acknowledged=True, limit=5)] == [alert.id]
    repo.set_alert(house.id, alert.id, False)
    assert [a.id for a in repo.list_alerts(house.id)] == [alert.id]


def test_long_lists_are_read_page_by_page(server, repo, house):
    _, token = repo.create_scanner(house.id, "PC")
    devices = [{**found(1), "mac": f"3c:52:82:00:{i // 256:02x}:{i % 256:02x}"}
               for i in range(501)]
    send_scan(server, token, *devices)
    repo.refresh()
    assert len(repo.list_devices(house.id)) == 501


def test_screen_from_empty_to_alerts_and_actions(server, repo, house):
    page, app = open_screen(repo)
    assert "Not monitored yet" in shown(page) and "Add scanner" in shown(page)

    button(page.controls, "Add scanner").on_click(None)
    form = page.dialogs[-1]
    button(form.actions, "Create").on_click(None)
    assert list(controls(form.content))[1].error == "Enter a name."
    list(controls(form.content))[1].value = "Office PC"
    button(form.actions, "Create").on_click(None)
    setup = page.dialogs[-1]
    assert setup.modal
    [settings] = [c.value for c in controls(setup.content)
                  if isinstance(c, ft.Text) and c.selectable]
    token = settings.split("BASTION_SCANNER_TOKEN=")[1].split("\n")[0]
    assert "BASTION_API_URL=http://127.0.0.1:8000" in settings
    assert "A scanner is registered but has not sent" in shown(page)

    send_scan(server, token, found(5, (23, "telnet"), (80, "http")), found(6))
    app.reload()
    text = shown(page)
    assert "Act now" in text and "Open alerts (1)" in text and "Devices (2)" in text
    assert "Turn Telnet off" in text and "No known risk: 80/tcp (http)" in text
    assert token not in text

    button(page.controls, "I have dealt with it").on_click(None)
    assert repo.list_alerts(house.id) == []
    # The port is still open, so the status does not turn green.
    assert "Act now" in shown(page) and "Recently closed alerts" in shown(page)
    page.dialogs[-1].action.on_click(None)  # Undo
    assert len(repo.list_alerts(house.id)) == 1

    button(page.controls, "Mark as known").on_click(None)
    assert sum(d.known for d in repo.list_devices(house.id)) == 1

    button(page.controls, "Edit device").on_click(None)
    dialog = page.dialogs[-1]
    name = next(c for c in controls(dialog.content) if isinstance(c, ft.TextField))
    name.value = "Hall camera"
    button(dialog.actions, "Save").on_click(None)
    assert "Hall camera" in [d.name for d in repo.list_devices(house.id)]

    send_scan(server, token, found(5, (80, "http")))
    app.reload()
    assert "Closed in the latest scan" in shown(page)

    button(page.controls, "Revoke Office PC").on_click(None)
    button(page.dialogs[-1].actions, "Revoke").on_click(None)
    assert "Revoked " in shown(page) and "not current" in shown(page)


def test_copy_button_copies_the_settings(monkeypatch, server, repo, house):
    copied = []

    class Clipboard:
        async def set(self, value):
            copied.append(value)

    monkeypatch.setattr(security.ft, "Clipboard", Clipboard)
    page, app = open_screen(repo)
    scanner, token = repo.create_scanner(house.id, "PC")
    security._show_token(app, scanner, token)
    copy = button(page.dialogs[-1].content, "Copy settings")
    asyncio.run(copy.on_click(None))
    assert token in copied[0] and copy.content == "Copied"


def test_refusal_is_explained(server, repo, house):
    _, token = repo.create_scanner(house.id, "PC")
    send_scan(server, token, found(5))
    repo.refresh()
    page, app = open_screen(repo)
    server.db.set_role(str(house.id), "viewer")
    button(page.controls, "Mark as known").on_click(None)
    assert "Device not found" in texts(page.dialogs[-1].content)


# --- Status and explanations ------------------------------------------------------


def a_device(known=True, ports=(), seen=NOW):
    return Device(uuid4(), uuid4(), "3c:52:82:00:00:01", "192.168.1.2", None, None, None, None,
                  known, seen, seen,
                  tuple(Port(n, "tcp", s, True, seen, seen) for n, s in ports))


def an_alert(kind, severity, message="x"):
    return Alert(uuid4(), uuid4(), uuid4(), kind, severity, message, NOW)


@pytest.mark.parametrize(("scanners", "devices", "alerts", "level"), [
    ([], [], [], "unknown"),
    ([NOW], [], [], "review"),
    ([NOW], [a_device()], [], "ok"),
    ([NOW], [a_device(known=False)], [], "review"),
    ([NOW], [a_device()], [an_alert("new_device", "warning")], "warning"),
    ([NOW], [a_device(ports=[(445, None)])], [], "warning"),
    ([NOW], [a_device(ports=[(8023, "telnet")])], [], "critical"),
    ([NOW - timedelta(days=8)], [a_device(seen=NOW - timedelta(days=8))], [], "stale"),
    ([], [a_device()], [], "stale"),
])
def test_status(scanners, devices, alerts, level):
    registered = [Scanner(uuid4(), uuid4(), "PC", None, when) for when in scanners]
    assert assess(registered, devices, alerts, NOW).level == level


def test_the_port_rules_match_the_backend():
    def key(rule):
        return rule.severity, rule.ports, rule.services, rule.ignore_service_on

    assert [key(r) for r in RISKS] == [key(r) for r in RULES]


def test_explanations_are_translated(monkeypatch):
    monkeypatch.setattr(i18n, "_fallback", "pt")
    alert = an_alert("risky_port", "critical", "Risky open ports on 192.168.1.2: 23/tcp, 21/tcp.")
    title, parts = explain(alert, None)
    assert title == "Porta de risco aberta: 23/tcp, 21/tcp"
    assert len(parts) == 2 and parts[0][1].startswith("Desliga o Telnet")
    unknown = an_alert("risky_port", "warning", "Server text 9999/tcp.")
    assert explain(unknown, None)[1][0][0] == unknown.message


def test_every_text_has_every_translation():
    keys = []
    for name in ("data/security.py", "screens/security.py", "screens/security_charts.py"):
        for node in ast.walk(ast.parse((CLIENT / name).read_text(encoding="utf-8"))):
            if (isinstance(node, ast.Call) and getattr(node.func, "id", "") == "tr"
                    and node.args and isinstance(node.args[0], ast.Constant)):
                keys.append(node.args[0].value)
    keys += [text for r in RISKS for text in (r.why, r.todo)]
    keys += [word for _, word, _ in security.SEVERITIES.values()]
    keys += [words for *_, words in charts.LEVELS.values()]
    keys += [text for _, what, how in security.HARDENING for text in (what, how)]
    keys += [text for text, _ in security.posture_checks(assess([], [], [], NOW), [])]
    for code, catalog in i18n.CATALOG.items():
        assert not [k for k in keys if k not in catalog], code
    lines = (CLIENT / "i18n" / "security.txt").read_text(encoding="utf-8").splitlines()
    assert all(len(line.split("|")) == 5 for line in lines if line)


# --- Pictures and checklist -------------------------------------------------------


def passed(scanners, devices, alerts):
    status = assess(scanners, devices, alerts, NOW)
    return [ok for _, ok in security.posture_checks(status, devices)]


def test_gauge_counts_only_what_the_data_shows():
    scanner = [Scanner(uuid4(), uuid4(), "PC", None, NOW)]
    assert passed(scanner, [a_device()], []) == [True] * 5
    # Nothing found is not the same as nothing wrong.
    assert passed(scanner, [], []) == [True, None, None, None, None]
    assert passed(scanner, [a_device(known=False, ports=[(23, None)])],
                  [an_alert("new_device", "warning")]) == [True, False, True, False, False]
    old = NOW - timedelta(days=8)
    assert passed([], [a_device(ports=[(445, None)], seen=old)], [])[:3] == [False, True, False]


def test_gauge_and_donut_shapes():
    def filled(shapes):
        return [s for s in shapes if s.paint.stroke_width > 4]

    assert len(charts.gauge_shapes(3, 5, "x")) == 8
    assert len(filled(charts.gauge_shapes(3, 5, "x"))) == 3
    assert filled(charts.gauge_shapes(3, 5, "x", 0)) == []
    assert filled(charts.gauge_shapes(0, 5, "x")) == []
    solid, dashed = charts.donut_shapes(2, 2)
    assert solid.sweep_angle == pytest.approx(dashed.sweep_angle)
    assert dashed.paint.stroke_dash_pattern and not solid.paint.stroke_dash_pattern
    assert len(charts.donut_shapes(3, 0)) == len(charts.donut_shapes(0, 0)) == 1


def test_router_guess_and_exposed_services():
    def at(ip, *ports):
        return Device(uuid4(), uuid4(), "3c:52:82:00:00:01", ip, None, None, None, None, True,
                      NOW, NOW, tuple(Port(n, "tcp", s, True, NOW, NOW) for n, s in ports))

    first, second = at("192.168.1.254", (80, "http")), at("192.168.1.1", (80, None), (23, None))
    assert security.find_router([first, second]) is second
    assert security.find_router([first]) is first
    assert security.find_router([at("192.168.1.11")]) is None
    assert [(name, count) for name, count, _ in security.exposed_services([first, second])] == [
        ("23/tcp", 1), ("80/tcp (http)", 2)]


def demo_screen():
    demo = demo_repository()
    demo.__class__ = MemoryRepo
    house_id = demo.list_houses()[0].id
    if not demo.list_devices(house_id):
        seed_security(demo, house_id)
    return open_screen(demo)


def node(page, tooltip_start):
    return next(c for c in controls(page.controls)
                if isinstance(c, ft.Container) and str(c.tooltip).startswith(tooltip_start))


def test_diagram_shows_addresses_and_a_tap_opens_the_device():
    page, app = demo_screen()
    camera = node(page, "Hall camera")
    assert "Critical port open" in camera.tooltip
    assert "MAC 3c:52:82:00:00:17" in shown(page)
    before = shown(page).count("3c:52:82:00:00:17")
    camera.on_click(None)
    assert shown(page).count("3c:52:82:00:00:17") == before + 1
    app.render()  # the choice survives a redraw
    assert shown(page).count("3c:52:82:00:00:17") == before + 1
    node(page, "Hall camera").on_click(None)  # a second tap closes it
    assert shown(page).count("3c:52:82:00:00:17") == before


def test_diagram_search_and_filter():
    from types import SimpleNamespace as N

    from screens.network_diagram import ip_order, matches

    device = N(ip="192.168.1.9", mac="aa:bb", known=True)
    assert matches(device, "Printer", "ok", "AA:B", "all")
    assert matches(device, "Printer", "ok", "1.9", "all")
    assert not matches(device, "Printer", "ok", "", "risk")
    assert not matches(device, "Printer", "ok", "", "new")
    assert ip_order(device) < ip_order(N(ip="192.168.1.10", mac="x"))


def test_checklist_is_kept_in_the_session():
    page, app = demo_screen()
    assert "0 of 9 done" in shown(page)
    box = next(c for c in controls(page.controls) if isinstance(c, ft.Checkbox) and c.data == "wps")
    box.value = True
    box.on_change(ft.ControlEvent(name="change", control=box))
    assert "1 of 9 done" in shown(page)
    app.render()
    assert "1 of 9 done" in shown(page)


def test_pictures_grow_once_and_end_complete(monkeypatch):
    tasks = []
    monkeypatch.setattr(charts, "FRAME_SECONDS", 0)
    def run_task(self, task):
        if task.__name__ != "reveal_screen":  # the screen transition is not a picture
            tasks.append(task)

    monkeypatch.setattr(ClientPage, "run_task", run_task, raising=False)
    monkeypatch.setattr(ui.appearance, "_remember", lambda *a: None)
    page, app = demo_screen()
    assert len(tasks) == 2  # gauge and donut

    def canvases():
        return [c for c in controls(page.controls) if isinstance(c, cv.Canvas)]

    gauge = canvases()[0]
    empty = len(gauge.shapes)
    for task in tasks:
        asyncio.run(task())  # not mounted: update() is refused, the shapes still end full
    assert len(gauge.shapes) > empty
    app.render()
    assert len(tasks) == 2


def test_never_scanned_shows_checklist_but_no_gauge(server, repo, house):
    page, app = open_screen(repo)
    text = shown(page)
    assert "Harden your router" in text and "Checks passed" not in text
    assert "Network diagram" not in text


# --- Demo -------------------------------------------------------------------------


def test_demo_data_renders_in_portuguese(monkeypatch):
    demo = demo_repository()
    demo.__class__ = MemoryRepo
    house_id = demo.list_houses()[0].id
    if not demo.list_devices(house_id):  # already there once integrated
        seed_security(demo, house_id)
    page, app = open_screen(demo)
    text = shown(page)
    assert "Act now" in text and "Open alerts (2)" in text and "Devices (3)" in text
    i18n.set_language(page, "pt")
    app.render()
    assert "Agir já" in shown(page)


def test_memory_repository_behaves_like_the_api():
    repo = MemoryRepo()
    home, other = repo.add_house("A", 0), repo.add_house("B", 0)
    room = repo.add_room(other.id, "Office", 0)
    scanner, token = repo.create_scanner(home.id, "PC")
    seed_security(repo, home.id)
    device = repo.list_devices(home.id)[0]
    with pytest.raises(RepositoryError):
        repo.update_device(home.id, device.id, {"room_id": room.id})
    with pytest.raises(RepositoryError):
        repo.update_device(other.id, device.id, {"known": True})
    repo.revoke_scanner(home.id, scanner.id)
    with pytest.raises(RepositoryError):
        repo.revoke_scanner(home.id, scanner.id)
    assert repo.list_devices(other.id) == [] and len(token) >= 32
    assert isinstance(UUID(str(device.id)), UUID)
