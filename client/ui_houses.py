"""Creating and editing houses and their rooms."""

import flet as ft

from data.repository import RepositoryError
from i18n import tr
from logic.formatting import parse_amount
from screens.common import DECIMAL_KEYBOARD, M, TOUCH


class HousesMixin:
    """The house and room dialogs of ``BastionApp``."""

    def _budget_dialog(self, heading: str, name: str, budget, save, delete=None) -> None:
        name_field = ft.TextField(label=tr("Name"), value=name, autofocus=not name)
        budget_field = ft.TextField(
            label=tr("Budget, VAT included (optional)"),
            value=f"{budget:.2f}" if budget else "",
            prefix="€ ",
            keyboard_type=DECIMAL_KEYBOARD,
        )

        def submit(e):
            name_field.error = budget_field.error = None
            text = budget_field.value.strip()
            amount = parse_amount(text or "0")
            if not name_field.value.strip():
                name_field.error = tr("Enter a name.")
            if amount is None:
                budget_field.error = tr("Enter an amount, for example 2500.")
            if name_field.error or budget_field.error:
                return
            try:
                save(name_field.value, amount)
            except RepositoryError as error:
                name_field.error = str(error)
                return
            self.close_dialog()
            self.render()
            self.notify(tr("Saved."))

        actions: list[ft.Control] = [
            ft.TextButton(tr("Cancel"), height=TOUCH, on_click=lambda e: self.close_dialog()),
            ft.FilledButton(tr("Save"), height=TOUCH, on_click=submit),
        ]
        if delete:
            actions.insert(0, ft.TextButton(tr("Delete"), height=TOUCH, on_click=lambda e: delete()))
        self.page.show_dialog(
            ft.AlertDialog(
                title=ft.Text(heading),
                scrollable=True,
                content=ft.Column(
                    width=360, tight=True, spacing=M, controls=[name_field, budget_field],
                    horizontal_alignment=ft.CrossAxisAlignment.STRETCH,
                ),
                actions=actions,
            )
        )

    def new_house(self) -> None:
        def save(name, budget):
            self.house = self.repo.add_house(name, budget)
            self.tab, self.room_filter = 0, None

        self._budget_dialog(tr("New house"), "", 0, save)

    def edit_house(self, house) -> None:
        def save(name, budget):
            self.house = self.repo.update_house(house.id, name, budget)

        self._budget_dialog(tr("Edit house"), house.name, house.budget, save)

    def edit_room(self, room) -> None:
        house_id = self.house.id
        if room is None:
            self._budget_dialog(
                tr("New room"), "", 0, lambda n, b: self.repo.add_room(house_id, n, b)
            )
            return

        def delete():
            self.close_dialog()
            try:
                self.repo.delete_room(house_id, room.id)
            except RepositoryError as error:
                self.page.show_dialog(
                    ft.AlertDialog(
                        title=ft.Text(tr("Room not deleted")),
                        content=ft.Text(str(error)),
                        actions=[
                            ft.FilledButton(
                                tr("OK"), height=TOUCH, on_click=lambda e: self.close_dialog()
                            )
                        ],
                    )
                )
                return
            self.render()

            def undo():
                self.repo.add_room(house_id, room.name, room.budget)
                self.render()

            self.notify(tr('{0} deleted.', room.name), undo)

        self._budget_dialog(
            tr("Edit room"), room.name, room.budget,
            lambda n, b: self.repo.update_room(house_id, room.id, n, b),
            delete,
        )
