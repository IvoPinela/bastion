from decimal import Decimal

import flet as ft

from data.memory import InMemoryRepository
from screens.new_house import open_new_house


class _Page:
    def show_dialog(self, dialog):
        self.dialog = dialog

    def update(self):
        pass


class _App:
    def __init__(self):
        self.repo, self.page, self.message = InMemoryRepository(), _Page(), ""

    def close_dialog(self):
        pass

    def render(self):
        pass

    def notify(self, message):
        self.message = message


def _fill(app, **values):
    controls = app.page.dialog.content.controls
    for control in controls:
        if isinstance(control, ft.TextField) and control.label in values:
            control.value = values[control.label]
    app.page.dialog.actions[-1].on_click(None)


def test_a_new_house_keeps_its_address_and_condominium():
    app = _App()
    open_new_house(app)
    _fill(app, **{"Name": "Flat", "Postal code (1234-567)": "1000-001",
                  "Municipality": "Lisboa", "Condominium a month (optional)": "45"})
    house = app.repo.list_houses()[-1]
    saved = app.repo.property(house.id)
    assert (saved.profile.postal_code, saved.profile.municipality) == ("1000-001", "Lisboa")
    assert [(c.kind, c.amount) for c in saved.costs] == [("condominium", Decimal("45"))]


def test_a_wrong_postal_code_creates_nothing():
    app = _App()
    open_new_house(app)
    before = len(app.repo.list_houses())
    _fill(app, **{"Name": "Flat", "Postal code (1234-567)": "1000"})
    assert len(app.repo.list_houses()) == before
