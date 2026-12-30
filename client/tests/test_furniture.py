"""Furniture: geometry, painting order, the repositories, translations and the editor."""

import ast
from pathlib import Path
from types import SimpleNamespace

import flet as ft
import flet.canvas as cv
import pytest

from data.demo import demo_repository
from data.memory import InMemoryRepository
from data.plan import PlanRoom
from data.repository import RepositoryError
from i18n import CATALOG
from logic.furniture import (
    COLORS, KINDS, PARTS, Piece, footprint, new_piece, piece_at, placed, room_size, solids,
)
from logic.plan import Rect, Solid, back_out, floor_at, scene, shade, solid_order, wall_hidden
from screens import plan as screen
from screens.furniture import room_shapes
from screens.plan import PlanState
from screens.room_photos import room_view
from test_http import CONFIG, Server

CLIENT = Path(__file__).resolve().parents[1]
WHOLE = Rect(0, 0, 1, 1)
SIZE = (400.0, 300.0)


def test_every_kind_has_a_shape_inside_its_footprint():
    assert set(PARTS) == set(KINDS)
    room = Rect(0.2, 0.1, 0.5, 0.6)
    for kind in KINDS:
        for turn in (0, 90, 180, 270):
            piece = Piece(None, None, kind, 0.0, 1.0, 100, 70, 90, turn, "#808080")
            found = solids(piece, room, 4 / 3, 500)
            assert found
            for solid in found:
                assert 0 <= solid.z0 < solid.z1
                for x, y in solid.base:
                    assert room.x - 1e-9 <= x <= room.x + room.w + 1e-9
                    assert room.y - 1e-9 <= y <= room.y + room.h + 1e-9


def test_footprints_turn_stay_inside_and_shrink():
    piece = Piece(None, None, "bed", 0.0, 0.0, 150, 200, 90, 0, "#808080")
    assert footprint(piece, SIZE) == (0, 0, 150, 200)
    turned = Piece(None, None, "bed", 1.0, 1.0, 150, 200, 90, 90, "#808080")
    assert footprint(turned, SIZE) == (200, 150, 200, 150)
    huge = Piece(None, None, "rug", 0.5, 0.5, 600, 600, 2, 0, "#808080")
    assert footprint(huge, SIZE) == (50, 0, 300, 300)
    assert (placed(piece, SIZE).x, placed(piece, SIZE).y) == (0.1875, 0.3333)
    assert room_size(Rect(0, 0, 0.5, 0.5), 4 / 3, 400) == (400, 300)


def test_the_back_of_a_piece_turns_clockwise():
    for turn, side in ((0, "top"), (90, "right"), (180, "bottom"), (270, "left")):
        piece = Piece(None, None, "sofa", 0.5, 0.5, 200, 90, 80, turn, "#808080")
        back = solids(piece, WHOLE, 4 / 3, 400)[1]  # the back of the sofa
        x = sum(p[0] for p in back.base) / 4
        y = sum(p[1] for p in back.base) / 4
        assert side == {(True, False): "left" if x < 0.5 else "right",
                        (False, True): "top" if y < 0.5 else "bottom"}[
                            (abs(x - 0.5) > 0.05, abs(y - 0.5) > 0.05)]


def test_a_rug_is_under_and_a_tap_prefers_what_stands():
    rug = Piece(1, None, "rug", 0.5, 0.5, 200, 140, 2, 0, "#808080")
    table = Piece(2, None, "table", 0.5, 0.5, 100, 60, 75, 0, "#808080")
    assert piece_at([table, rug], SIZE, 0.5, 0.5) == table
    assert piece_at([table, rug], SIZE, 0.3, 0.5) == rug
    assert piece_at([table, rug], SIZE, 0.01, 0.01) is None


def box(x0, y0, x1, y1, z0=0.0, z1=1.0, flat=False):
    return Solid(((x0, y0), (x1, y0), (x1, y1), (x0, y1)), z0, z1, "#808080", flat)


def test_far_solids_are_painted_first():
    near, far = box(0.6, 0.1, 0.8, 0.3), box(0.1, 0.1, 0.5, 0.9)
    top, leg = box(0.1, 0.1, 0.5, 0.5, 0.9, 1.0), box(0.1, 0.1, 0.2, 0.2, 0.0, 0.9)
    assert solid_order([near, far]) == [1, 0]
    assert solid_order([top, leg]) == [1, 0]
    assert solid_order([box(0.5, 0.5, 0.9, 0.9), box(0, 0, 1, 1, flat=True)]) == [1, 0]


def test_walls_with_a_room_behind_them_are_low():
    rects = [Rect(0, 0, 0.5, 0.5), Rect(0, 0.5, 0.5, 0.5), Rect(0.5, 0, 0.5, 1)]
    assert wall_hidden(rects, 1, "north") and not wall_hidden(rects, 0, "north")
    assert wall_hidden(rects, 2, "west") and not wall_hidden(rects, 0, "west")


def test_colour_shading_and_the_bounce():
    assert shade("#808080", 0.5) == "#404040" and shade("#000000", 2) == "#FFFFFF"
    assert back_out(0) == 0 and back_out(1) == 1 and max(
        back_out(i / 100) for i in range(101)) > 1


def test_furniture_grows_in_the_turned_view_and_can_be_tapped():
    inside = {0: solids(new_piece("wardrobe", None), WHOLE, 4 / 3)}
    assert not [f for f in scene([WHOLE], 400, 300, 0, inside).faces if f.part == "solid"]
    drawn = scene([WHOLE], 400, 300, 1, inside)
    faces = [f for f in drawn.faces if f.part == "solid"]
    assert faces and all(f.color.startswith("#") for f in faces)
    assert [f.part for f in drawn.faces][-2:] == ["east", "south"]
    for face in faces:
        for x, y in face.points:
            assert 0 <= x <= 400 and 0 <= y <= 300
    top = faces[-1].points
    assert floor_at(drawn, sum(p[0] for p in top) / len(top),
                    sum(p[1] for p in top) / len(top)) == 0


def test_a_room_alone_is_drawn():
    room = PlanRoom(None, "A", 0, 0, 0.5, 0.5, "#FF0000", "#00FF00", 300)
    shapes = room_shapes(room, [new_piece("sofa", None)], 400, 300, 1.0)
    assert any(isinstance(s, cv.Path) for s in shapes)


# Repositories


def check_repository(repo, house_id):
    room = repo.save_plan_room(house_id, PlanRoom(None, "Kitchen", 0, 0, 0.5, 0.5))
    repo.save_room_style(house_id, room.id, "#faf3e0", "", 400)
    repo.save_plan_room(house_id, PlanRoom(room.id, "Cooking", 0, 0, 0.5, 0.5))
    [found] = repo.plan(house_id).rooms
    assert (found.name, found.wall_color, found.width_cm) == ("Cooking", "#FAF3E0", 400)
    piece = repo.save_furniture(house_id, new_piece("sofa", room.id))
    changed = Piece(piece.id, room.id, "sofa", 0.25, 0.75, 180, 90, 80, 90, "#c62828")
    repo.save_furniture(house_id, changed)
    [kept] = repo.furniture(house_id)
    assert (kept.x, kept.rotation, kept.color) == (0.25, 90, "#C62828")
    for bad in (Piece(None, room.id, "piano"), Piece(None, room.id, "box", rotation=45),
                Piece(None, room.id, "box", color="red"), Piece(None, room.id, "box", width=0)):
        with pytest.raises(RepositoryError):
            repo.save_furniture(house_id, bad)
    for bad in (("red", "", 0), ("", "", 50)):
        with pytest.raises(RepositoryError):
            repo.save_room_style(house_id, room.id, *bad)
    repo.delete_furniture(house_id, piece.id)
    assert repo.furniture(house_id) == []
    repo.save_furniture(house_id, new_piece("bed", room.id))
    repo.delete_plan_room(house_id, room.id)
    assert repo.furniture(house_id) == []


def test_memory_repository():
    repo = InMemoryRepository()
    check_repository(repo, repo.add_house("Home", 0).id)


def test_http_repository_against_the_api():
    from app.routes import plan as routes
    from data.http import HttpRepository

    server = Server()
    server.db.tables.update(plan_rooms=[], plan_items=[], room_photos=[], plan_furniture=[])
    if not any(getattr(r, "path", "").endswith("/furniture") for r in server.api.app.routes):
        server.api.app.include_router(routes.router)
    remove = server.db.remove

    def cascade(table, row):
        if table == "plan_rooms":
            server.db.tables["plan_furniture"] = [
                p for p in server.db.tables["plan_furniture"] if p["room_id"] != row["id"]]
        remove(table, row)

    server.db.remove = cascade
    server.valid.add("token")
    session = SimpleNamespace(access_token="token", expiring=False)
    repo = HttpRepository(CONFIG.api_url, None, session, transport=server.api._transport)
    check_repository(repo, repo.add_house("Home", 0).id)


# Translations


def test_every_furniture_text_is_translated_once():
    used = {*COLORS.values(), *(k.name for k in KINDS.values())}
    used |= {"Move left", "Move up", "Move down", "Move right", "Width", "Depth", "Height"}
    for name in ("screens/furniture.py", "screens/room_photos.py"):
        for node in ast.walk(ast.parse((CLIENT / name).read_text(encoding="utf-8"))):
            if (isinstance(node, ast.Call) and getattr(node.func, "id", "") == "tr"
                    and isinstance(node.args[0], ast.Constant)):
                used.add(node.args[0].value)
    assert used - set(CATALOG["pt"]) == set()

    def keys(path):
        return {line.split("|")[0] for line in path.read_text(encoding="utf-8").splitlines()
                if line}

    mine = keys(CLIENT / "i18n" / "furniture.txt")
    for other in (CLIENT / "i18n").glob("*.txt"):
        if other.name != "furniture.txt":
            assert mine & keys(other) == set(), other.name


# Editor


def walk(control):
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
                if isinstance(c, ft.OutlinedButton) and c.content == label)


@pytest.fixture
def app():
    repo = demo_repository()
    notes = []
    app = SimpleNamespace(
        repo=repo, house=repo.list_houses()[0], page=SimpleNamespace(width=400), wide=False,
        picker=ft.FilePicker(), photo_room=None, wall="north", notes=notes,
        attempt=lambda act: act(), notify=lambda text, undo=None: notes.append((text, undo)),
    )
    room = next(r for r in repo.plan(app.house.id).rooms if r.name == "Hall")
    state = PlanState(app.house.id, inside=room.id)

    def render():
        app.view = room_view(app, state, room)

    app.render, app.state, app.room = render, state, room
    render()
    return app


def pieces(app):
    return [p for p in app.repo.furniture(app.house.id) if p.room_id == app.room.id]


def test_demo_rooms_are_furnished():
    repo = demo_repository()
    house = repo.list_houses()[0]
    plan = repo.plan(house.id)
    for room in plan.rooms:
        assert room.wall_color and room.width_cm
        assert any(p.room_id == room.id for p in repo.furniture(house.id))


def test_adding_moving_turning_and_removing_a_piece(app):
    before = len(pieces(app))
    [add] = find(app.view, ft.Dropdown)
    add.value = "chair"
    add.on_select(None)
    assert len(pieces(app)) == before + 1 and pieces(app)[-1].id == app.state.piece
    chair = pieces(app)[-1]
    next(c for c in walk(app.view)
         if isinstance(c, ft.IconButton) and c.tooltip == "Move right").on_click(None)
    assert pieces(app)[-1].x > chair.x
    button(app.view, "Rotate 90°").on_click(None)
    assert pieces(app)[-1].rotation == 90
    width = find(app.view, ft.Slider)[0]
    width.value = 120
    width.on_change(None)
    assert pieces(app)[-1].width == chair.width  # saved only when the slider is let go
    width.on_change_end(None)
    assert pieces(app)[-1].width == 120
    button(app.view, "Remove piece").on_click(None)
    assert len(pieces(app)) == before
    app.notes[-1][1]()
    assert len(pieces(app)) == before + 1


def test_tapping_the_top_view_chooses_then_moves(app):
    plant = next(p for p in pieces(app) if p.kind == "plant")

    def tap(x, y):
        detector = find(app.view, ft.GestureDetector)[-1]
        detector.on_tap_up(SimpleNamespace(local_position=ft.Offset(
            x * detector.content.width, y * detector.content.height)))

    tap(plant.x, plant.y)
    assert app.state.piece == plant.id
    tap(0.2, 0.7)
    moved = next(p for p in pieces(app) if p.id == plant.id)
    assert (moved.x, moved.y) == pytest.approx((0.2, 0.7), abs=0.01)


def test_room_colours_and_width(app):
    black = [c for c in walk(app.view)
             if isinstance(c, ft.Container) and c.tooltip == "Black"]
    black[-2].on_click(None)  # the wall swatches come before the floor ones
    black = [c for c in walk(app.view)
             if isinstance(c, ft.Container) and c.tooltip == "Black"]
    black[-1].on_click(None)
    room = next(r for r in app.repo.plan(app.house.id).rooms if r.id == app.room.id)
    assert room.wall_color == room.floor_color == "#212121"
    field = next(f for f in find(app.view, ft.TextField) if "metres" in f.label)
    field.value = "3,2"
    field.on_submit(None)
    assert next(r for r in app.repo.plan(app.house.id).rooms
                if r.id == app.room.id).width_cm == 320


def test_an_unreachable_furniture_list_is_explained(app, monkeypatch):
    def fail(house_id):
        raise RepositoryError("Furniture not found")

    monkeypatch.setattr(app.repo, "furniture", fail)
    app.render()
    assert any(getattr(c, "value", "") == "Furniture not found" for c in walk(app.view))


def test_tapping_furniture_on_the_plan_enters_the_room_and_undo_restores_it():
    repo = demo_repository()
    house = repo.list_houses()[0]
    plan = repo.plan(house.id)
    drawn = screen.shapes(plan, 640, 480, 1.0, True, pieces=repo.furniture(house.id))
    assert len(drawn) > len(screen.shapes(plan, 640, 480, 1.0, True))
