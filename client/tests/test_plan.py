"""Floor plan: geometry, the two repositories, translations and the screen."""

import ast
import re
from pathlib import Path
from types import SimpleNamespace

import flet as ft
import flet.canvas as cv
import pytest

import ui
from attachment import Attachment, Kind
from data.demo import demo_repository
from data.http import HttpRepository
from data.memory import InMemoryRepository
from data.models import Document
from data.plan import ALL_KINDS, STATUSES, PlanHttp, PlanItem, PlanMemory, PlanRoom
from data.repository import RepositoryError
from i18n import CATALOG
from logic.plan import (
    Rect, clamp_rect, demo_plan_png, draw_order, frame_size, image_size, rect_from_taps,
    room_at, scene,
)
from screens import plan as screen
from screens import plan_viewer
from test_http import CONFIG, Server
from test_shell import Page, texts

CLIENT = Path(__file__).resolve().parents[1]


# Both orders work before and after the repositories inherit the mixins.
class Memory(InMemoryRepository, PlanMemory):
    pass


class Http(HttpRepository, PlanHttp):
    pass


# Geometry


def test_two_taps_in_any_order_make_a_room_inside_the_plan():
    assert rect_from_taps((300, 150), (100, 50), 400, 200) == Rect(0.25, 0.25, 0.5, 0.5)
    assert rect_from_taps((-10, -10), (500, 500), 400, 200) == Rect(0, 0, 1, 1)
    assert rect_from_taps((100, 50), (102, 150), 400, 200) is None
    assert rect_from_taps((0, 0), (1, 1), 0, 0) is None


def test_clamped_rooms_never_leave_the_plan():
    for values in ((0.9, 0.9, 0.5, 0.5), (-1, 2, 0, 9), (0.33335, 0.66665, 0.66666, 0.33333)):
        r = clamp_rect(*values)
        assert r.x >= 0 and r.y >= 0 and r.w > 0 and r.h > 0
        assert round(r.x + r.w, 4) <= 1 and round(r.y + r.h, 4) <= 1


def test_the_smallest_room_under_a_point_wins():
    rects = [Rect(0, 0, 1, 1), Rect(0.4, 0.4, 0.2, 0.2)]
    assert (room_at(rects, 0.5, 0.5), room_at(rects, 0.1, 0.1)) == (1, 0)
    assert room_at(rects[1:], 0.1, 0.1) is None


def test_rooms_are_painted_from_far_to_near():
    # A wide room behind two small ones: its centre alone would sort it wrongly.
    rects = [Rect(0.5, 0.5, 0.2, 0.2), Rect(0, 0, 1, 0.5), Rect(0, 0.5, 0.2, 0.2)]
    order = draw_order(rects)
    assert order[0] == 1 and sorted(order) == [0, 1, 2]


def test_flat_view_matches_the_image_exactly():
    flat = scene([Rect(0.25, 0.5, 0.5, 0.25)], 400, 200, 0)
    [floor] = flat.faces
    assert floor.part == "floor"
    assert floor.points == ((100, 100), (300, 100), (300, 150), (100, 150))
    assert flat.labels == ((0, 200, 125),)


@pytest.mark.parametrize("t", [0.3, 0.5, 1.0])
def test_turned_view_has_walls_and_stays_in_the_frame(t):
    rects = [Rect(0, 0, 0.5, 1), Rect(0.5, 0, 0.5, 1)]
    faces = scene(rects, 400, 300, t).faces
    assert len(faces) == 10
    if t == 1:
        for face in faces:
            for x, y in face.points:
                assert 0 <= x <= 400 and 0 <= y <= 300


def test_frame_keeps_the_proportions():
    assert frame_size(2, 600, 500) == (600, 300)
    assert frame_size(0.5, 600, 500) == (250, 500)


def test_image_sizes():
    assert image_size(demo_plan_png([Rect(0, 0, 1, 1)], 40, 30)) == (40, 30)
    jpeg = b"\xff\xd8\xff\xc0\x00\x0b\x08\x00\x1e\x00\x28\x01\x01\x11\x00"
    assert image_size(jpeg) == (40, 30)
    exif = (b"Exif\x00\x00MM\x00\x2a\x00\x00\x00\x08\x00\x01"
            b"\x01\x12\x00\x03\x00\x00\x00\x01\x00\x06\x00\x00")
    turned = b"\xff\xd8\xff\xe1" + (len(exif) + 2).to_bytes(2, "big") + exif + jpeg[2:]
    assert image_size(turned) == (30, 40)
    assert image_size(b"%PDF") is None and image_size(b"\xff\xd8") is None


# Repositories


def check_repository(repo, house_id):
    room = repo.save_plan_room(house_id, PlanRoom(None, " Kitchen ", 0, 0, 0.5, 0.5))
    assert room.name == "Kitchen"
    repo.save_plan_room(house_id, PlanRoom(room.id, "Kitchen", 0.1, 0, 0.5, 0.5))
    item = repo.save_plan_item(house_id, PlanItem(None, "paint", room.id, "White", 2023))
    repo.save_plan_item(house_id, PlanItem(item.id, "paint", room.id, "Grey", 2024, "done"))
    repo.save_plan_item(house_id, PlanItem(None, "attic"))
    found = repo.plan(house_id)
    assert found.rooms[0].x == 0.1
    assert [(i.detail, i.status) for i in found.in_room(room.id)] == [("Grey", "done")]
    assert [i.kind for i in found.of_kinds({"attic"})] == ["attic"]
    for bad in (PlanRoom(None, "", 0, 0, 1, 1), PlanRoom(None, "A", 0.6, 0, 0.5, 1)):
        with pytest.raises(RepositoryError):
            repo.save_plan_room(house_id, bad)
    for bad in (PlanItem(None, "pool"), PlanItem(None, "roof", year=3)):
        with pytest.raises(RepositoryError):
            repo.save_plan_item(house_id, bad)
    repo.delete_plan_room(house_id, room.id)
    assert repo.plan(house_id).rooms == () and len(repo.plan(house_id).items) == 1
    repo.delete_plan_item(house_id, repo.plan(house_id).items[0].id)
    assert repo.plan(house_id).items == ()


def test_memory_repository():
    repo = Memory()
    house = repo.add_house("Home", 0)
    check_repository(repo, house.id)
    data = demo_plan_png([Rect(0, 0, 1, 1)], 20, 10)
    file = Attachment("p.png", len(data), Kind.IMAGE, data=data)
    repo.add_document(house.id, "floor_plan", file)
    repo.keep_plan_image(house.id, "floor_plan", file)
    [document] = repo.property(house.id).documents
    assert repo.plan_image(house.id, document) == data


def test_http_repository_against_the_api():
    from app.routes import plan as routes

    server = Server()
    server.db.tables.update(plan_rooms=[], plan_items=[], room_photos=[])
    if not any(getattr(r, "path", "").endswith("/plan") for r in server.api.app.routes):
        server.api.app.include_router(routes.router)
    remove = server.db.remove

    def cascade(table, row):
        if table == "plan_rooms":
            server.db.tables["plan_items"] = [
                i for i in server.db.tables["plan_items"] if i.get("room_id") != row["id"]]
        remove(table, row)

    server.db.remove = cascade
    token = "token"
    server.valid.add(token)
    session = SimpleNamespace(access_token=token, expiring=False)
    repo = Http(CONFIG.api_url, None, session, transport=server.api._transport)
    house = repo.add_house("Home", 0)
    check_repository(repo, house.id)


def test_downloaded_plan_is_kept():
    calls = []

    class Files:
        def get(self, url):
            calls.append(url)
            return SimpleNamespace(content=b"png", raise_for_status=lambda: None)

    repo = Http.__new__(Http)
    repo._files = Files()
    repo.document_url = lambda house_id, document: "https://x/plan"
    document = Document(1, "floor_plan", "p.png")
    assert repo.plan_image(None, document) == repo.plan_image(None, document) == b"png"
    assert len(calls) == 1


# Translations


def test_every_plan_text_is_translated():
    lines = (CLIENT / "i18n" / "plan.txt").read_text(encoding="utf-8").splitlines()
    known = set(CATALOG["pt"])
    for line in filter(None, lines):
        english, *others = line.split("|")
        assert len(others) == 4 and all(others), english
        for text in others:
            assert sorted(re.findall(r"\{\d\}", text)) == sorted(
                re.findall(r"\{\d\}", english)), english
        known.add(english)
    used = {*ALL_KINDS.values(), *STATUSES.values()}
    for path in (CLIENT / "data" / "plan.py", *(CLIENT / "screens").glob("plan*.py")):
        for node in ast.walk(ast.parse(path.read_text(encoding="utf-8"))):
            if (isinstance(node, ast.Call) and getattr(node.func, "id", "") == "tr"
                    and isinstance(node.args[0], ast.Constant)):
                used.add(node.args[0].value)
    assert used - known == set()


# Screen


def walk(control):
    """A control and everything inside it."""
    if isinstance(control, list):
        for child in control:
            yield from walk(child)
    elif isinstance(control, ft.Control):
        yield control
        for name in ("content", "controls"):
            yield from walk(getattr(control, name, None))


def find(view, kind):
    return [c for c in walk(view) if isinstance(c, kind)]


def button(view, label):
    return next(c for c in walk(view)
                if isinstance(c, (ft.OutlinedButton, ft.TextButton, ft.FilledButton))
                and c.content == label)


@pytest.fixture
def app():
    repo = demo_repository()
    repo.__class__ = type("Demo", (type(repo), PlanMemory), {})
    page = Page()
    app = ui.BastionApp(page, repo)
    app.house = repo.list_houses()[0]
    page.pop_dialog = lambda: None
    screen.seed_plan(repo, app.house.id)
    # The screen is not in the navigation yet, so rendering means building it again.
    app.render = lambda: setattr(app, "view", screen.plan_view(app))
    app.render()
    return app


def tap(app, x, y):
    [detector] = find(app.view, ft.GestureDetector)
    detector.on_tap_up(SimpleNamespace(local_position=ft.Offset(
        x * detector.content.width, y * detector.content.height)))


def test_demo_plan_is_shown(app):
    shown = " | ".join(texts(app.view))
    for expected in ("Floor plan", "Kitchen", "Whole house", "Attic", "External insulation"):
        assert expected in shown
    [image] = find(app.view, ft.Image)
    assert image.opacity == 1 and image_size(image.src) == (600, 450)
    assert image.width / image.height == pytest.approx(4 / 3, abs=0.01)


def test_two_taps_and_save_add_a_room(app):
    button(app.view, "Mark a room").on_click(None)
    tap(app, 0.1, 0.1)
    assert "Now tap the opposite corner." in texts(app.view)
    assert find(app.view, cv.Canvas)[0].shapes[-1].__class__ is cv.Circle
    tap(app, 0.3, 0.4)
    dialog = app.page.dialogs[-1]
    find(dialog.content, ft.TextField)[0].value = "Office"
    dialog.actions[-1].on_click(None)
    room = next(r for r in app.repo.plan(app.house.id).rooms if r.name == "Office")
    assert (room.x, room.y, room.w, room.h) == pytest.approx((0.1, 0.1, 0.2, 0.3), abs=0.005)


def test_tapping_a_room_edits_it(app):
    tap(app, 0.7, 0.2)
    assert find(app.page.dialogs[-1].content, ft.TextField)[0].value == "Kitchen"


def test_switching_to_3d_and_back(app):
    [canvas], [image] = find(app.view, cv.Canvas), find(app.view, ft.Image)
    flat = len(canvas.shapes)
    button(app.view, "Show in 3D").on_click(None)
    assert app.plan_state.t == 1 and image.opacity == 0 and len(canvas.shapes) > flat
    button(app.view, "Show flat plan").on_click(None)
    assert app.plan_state.t == 0 and image.opacity == 1 and len(canvas.shapes) == flat


def test_the_animation_ends_where_it_should(app, monkeypatch):
    async def no_wait(seconds):
        pass

    monkeypatch.setattr(plan_viewer.asyncio, "sleep", no_wait)
    tasks = []
    app.page.run_task = lambda handler, *args: tasks.append(handler(*args))
    button(app.view, "Show in 3D").on_click(None)
    with pytest.raises(StopIteration):  # the canvas is not on a real page, so it stops
        tasks[0].send(None)
    assert app.plan_state.t == 1


def test_item_delete_and_room_delete_can_be_undone(app):
    before = app.repo.plan(app.house.id)
    delete = next(c for c in walk(app.view)
                  if isinstance(c, ft.IconButton) and c.tooltip == "Delete Paint")
    delete.on_click(None)
    assert len(app.repo.plan(app.house.id).items) == len(before.items) - 1
    app.page.dialogs[-1].action.on_click(None)
    tap(app, 0.7, 0.2)
    app.page.dialogs[-1].actions[0].on_click(None)
    assert len(app.repo.plan(app.house.id).rooms) == len(before.rooms) - 1
    app.page.dialogs[-1].action.on_click(None)
    after = app.repo.plan(app.house.id)
    assert (len(after.rooms), len(after.items)) == (len(before.rooms), len(before.items))


@pytest.mark.parametrize("name, message", [
    (None, "No floor plan yet"), ("plan.pdf", "PDF or another format"),
])
def test_without_an_image_the_screen_says_why(name, message):
    repo = Memory()
    house = repo.add_house("Home", 0)
    if name:
        repo.add_document(house.id, "floor_plan", Attachment(name, 4, Kind.PDF, data=b"%PDF"))
    app = SimpleNamespace(repo=repo, house=house, page=Page())
    view = screen.plan_view(app)
    assert message in " ".join(texts(view))
    assert not find(view, ft.GestureDetector)
    assert button(view, "Add room with sliders")


def test_devices_and_equipment_are_listed_in_their_room():
    from types import SimpleNamespace

    from data.demo import demo_repository
    from screens.plan import room_marks

    repo = demo_repository()
    house = repo.list_houses()[0]
    plan = repo.plan(house.id)
    marks = room_marks(SimpleNamespace(repo=repo, house=house), plan)
    living = next(r.id for r in plan.rooms if r.name == "Living room")
    assert "Hall camera" in [text for text, _ in marks[living]]
    assert len(marks[living]) == 3  # the camera, paint and window
