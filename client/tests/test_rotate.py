"""Turning the 3D house and rooms."""

import math
from types import SimpleNamespace

import flet as ft
import pytest

from data.demo import demo_repository
from logic.plan import Rect, draw_order, floor_at, scene, solid_at, wall_hidden
from screens import plan as screen
from screens.furniture import Editor, room_scene, turn_buttons
from test_plan import find
from test_shell import Page

ROOMS = [Rect(0, 0, 0.5, 0.5), Rect(0.5, 0, 0.5, 0.5), Rect(0, 0.5, 0.5, 0.5),
         Rect(0.5, 0.5, 0.5, 0.5)]
ANGLES = [math.radians(a) for a in range(-180, 181, 15)]


def height_of(face):
    (_, y0), _, _, (_, y3) = face.points
    return abs(y0 - y3)


@pytest.mark.parametrize("yaw", ANGLES)
def test_every_angle_fits_and_keeps_near_walls_low(yaw):
    drawn = scene(ROOMS, 400, 300, 1.0, yaw=yaw)
    assert all(-1 <= x <= 401 and -1 <= y <= 301 for f in drawn.faces for x, y in f.points)
    assert len(drawn.faces) == 4 * 5 and len(drawn.labels) == 4
    one = scene([Rect(0, 0, 1, 1)], 400, 300, 1.0, yaw=yaw).faces
    walls = {f.part: height_of(f) for f in one if f.part != "floor"}
    order = [f.part for f in one]
    tall = [part for part, h in walls.items() if h > min(walls.values()) * 1.5]
    assert len(walls) == 4 and len(tall) in (1, 2)
    # Tall walls are painted first, behind the low ones near the eye.
    assert max(map(order.index, tall)) <= 2


def test_the_farthest_room_follows_the_eye():
    assert draw_order(ROOMS)[0] == 0 and draw_order(ROOMS)[-1] == 3
    turned = draw_order(ROOMS, (-1.0, -1.0))
    assert turned[0] == 3 and turned[-1] == 0
    assert wall_hidden(ROOMS, 0, "east") and wall_hidden(ROOMS, 0, "south")
    assert not wall_hidden(ROOMS, 0, "west")


@pytest.mark.parametrize("yaw", ANGLES)
def test_a_tap_finds_the_room_and_the_flat_plan_ignores_the_turn(yaw):
    drawn = scene(ROOMS, 400, 300, 1.0, yaw=yaw)
    for face in (f for f in drawn.faces if f.part == "floor"):
        x = sum(p[0] for p in face.points) / 4
        y = sum(p[1] for p in face.points) / 4
        assert floor_at(drawn, x, y) == face.room
    assert scene(ROOMS, 400, 300, 0.0, yaw=yaw) == scene(ROOMS, 400, 300, 0.0)


def test_pieces_can_be_picked_on_the_turned_room_and_buttons_turn_it():
    repo = demo_repository()
    house = repo.list_houses()[0]
    found = repo.plan(house.id)
    pieces = repo.furniture(house.id)
    room = next(r for r in found.rooms if any(p.room_id == r.id for p in pieces))
    state = screen.PlanState(house.id)
    app = SimpleNamespace(repo=repo, page=Page(), house=house)
    editor = Editor(app, state, room, 4 / 3, 400)
    editor.controls()
    before = editor.preview.shapes
    left, reset, right = turn_buttons(editor.turn).controls
    for yaw in (0.0, math.pi / 2, math.pi, -math.pi / 2):
        state.room_yaw = yaw
        w, h = editor.preview.width, editor.preview.height
        drawn = room_scene(room, editor.pieces, w, h, 1.0, yaw)
        face = [f for f in drawn.faces if f.part == "solid"][-1]
        x = sum(p[0] for p in face.points) / len(face.points)
        y = sum(p[1] for p in face.points) / len(face.points)
        editor.pick_at(x, y)
        assert state.piece == editor.pieces[solid_at(drawn, x, y)].id
    reset.on_click(None)
    assert state.room_yaw == 0 and len(editor.preview.shapes) == len(before)
    right.on_click(None)
    assert state.room_yaw > 0
    assert find(editor.body, ft.GestureDetector)
