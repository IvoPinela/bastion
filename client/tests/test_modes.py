"""The first screen, the three modes and going inside a room."""

from types import SimpleNamespace

import flet as ft

from data.demo import demo_repository
from logic.plan import Rect, floor_at, scene
from screens.home import home_view
from screens.room_photos import room_view
from screens.smart import smart_view
from screens.plan import PlanState


def _app():
    repo = demo_repository()
    return SimpleNamespace(
        repo=repo, house=repo.list_houses()[0], page=SimpleNamespace(width=1024),
        wide=True, picker=ft.FilePicker(), photo_room=None, wall="north",
    )


def test_menu_and_smart_home_build_with_demo_data():
    app = _app()
    assert home_view(app) and smart_view(app)


def test_inside_a_room_the_photos_belong_to_it():
    app = _app()
    room = app.repo.plan(app.house.id).rooms[0]
    assert room_view(app, PlanState(app.house.id, inside=room.id), room)
    assert app.photo_room == room.id


def test_a_tap_on_a_floor_finds_the_room():
    drawn = scene([Rect(0, 0, 0.5, 1), Rect(0.5, 0, 0.5, 1)], 400, 300, 1.0)
    for room, x, y in drawn.labels:
        assert floor_at(drawn, x, y) == room
    assert floor_at(drawn, 0, 0) is None


def test_property_sections_switch_and_draw():
    from screens.property import property_view

    for chosen in ("house", "loan", "value"):
        app = _app()
        app.property_section, app.map_step, app.document_kind = "house", 0, "contract"
        app.render = lambda: None
        switch = property_view(app)[1]
        switch.selected = {chosen}  # what the client sends
        switch.on_change(SimpleNamespace(control=switch))
        assert app.property_section == chosen
        assert len(property_view(app)) > 2
