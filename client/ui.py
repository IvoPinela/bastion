"""App shell: house selector, responsive navigation, dialogs and actions."""

from datetime import date

import flet as ft

from data.demo import demo_repository
from data.repository import Repository, RepositoryError
from logic.formatting import parse_amount
from logic.forms import ExpenseForm
from logic.insights import new_form, saved_message
from screens.add_expense import AddExpenseScreen
from screens.common import M, MAX_CONTENT_WIDTH, S, TOUCH, WIDE_BREAKPOINT, muted, theme
from screens.expenses import expenses
from screens.overview import overview
from screens.rooms import rooms

# Key destinations first and last.
DESTINATIONS = [
    ("Overview", ft.Icons.DASHBOARD_OUTLINED, ft.Icons.DASHBOARD),
    ("Rooms", ft.Icons.MEETING_ROOM_OUTLINED, ft.Icons.MEETING_ROOM),
    ("Expenses", ft.Icons.RECEIPT_LONG_OUTLINED, ft.Icons.RECEIPT_LONG),
]
VIEWS = [overview, rooms, expenses]


class BastionApp:
    def __init__(self, page: ft.Page, repo: Repository):
        self.page = page
        self.repo = repo
        self.house = repo.list_houses()[0]
        self.tab = 0
        self.room_filter = None
        self.form_screen: AddExpenseScreen | None = None
        self.wide = self._is_wide(page.width)
        self.picker = ft.FilePicker(on_result=self._files_picked)

    @staticmethod
    def _is_wide(width) -> bool:
        return bool(width) and width >= WIDE_BREAKPOINT

    def resized(self, e) -> None:
        wide = self._is_wide(e.width)
        if wide != self.wide:
            self.wide = wide
            self.render()

    # Navigation

    def go(self, tab: int, room_id=None) -> None:
        self.tab, self.room_filter = tab, room_id
        self.render()

    def select_house(self, house_id: str) -> None:
        self.house = next(h for h in self.repo.list_houses() if str(h.id) == house_id)
        self.room_filter = None
        self.render()

    # Expense form

    def add_expense(self) -> None:
        self.open_form(
            new_form(
                self.house.id,
                self.repo.list_expenses(self.house.id),
                self.repo.list_rooms(self.house.id),
                date.today(),
            )
        )

    def open_form(self, form: ExpenseForm) -> None:
        # A room may have been deleted since a draft was saved.
        known = {r.id for r in self.repo.list_rooms(form.house_id)}
        for line in form.lines:
            if line.room_id not in known:
                line.room_id = None
        self.form_screen = AddExpenseScreen(self, form)
        self.render()

    def leave_form(self) -> None:
        form = self.form_screen.form
        self.form_screen = None
        if form.has_content():
            self.repo.save_draft(form)
            self.render()
            self.notify("Draft saved. Resume it from the overview.")
        else:
            self.repo.delete_draft(form.house_id, form.id)
            self.render()

    def discard(self, form: ExpenseForm) -> None:
        self.repo.delete_draft(form.house_id, form.id)
        self.render()

        def undo():
            self.repo.save_draft(form)
            self.render()

        self.notify("Draft discarded.", undo)

    def _files_picked(self, e: ft.FilePickerResultEvent) -> None:
        if self.form_screen and e.files:  # Empty when the user cancels.
            self.form_screen.add_files(e.files)

    def save(self, form: ExpenseForm, new) -> None:
        expense = self.repo.add_expense(form.house_id, new)
        self.repo.delete_draft(form.house_id, form.id)
        self.form_screen = None
        self.render()

        def undo():
            # Back to a draft, so nothing typed is lost.
            self.repo.delete_expense(expense.house_id, expense.id)
            self.repo.save_draft(form)
            self.render()
            self.notify("Expense removed and kept as a draft.")

        self.notify(saved_message(self.repo.summary(expense.house_id), expense), undo)

    def delete(self, expense) -> None:
        self.close_dialog()
        self.repo.delete_expense(expense.house_id, expense.id)
        self.render()

        def undo():
            self.repo.restore_expense(expense)
            self.render()

        self.notify("Expense deleted.", undo)

    # Messages and dialogs

    def notify(self, text: str, undo=None) -> None:
        used = False

        def on_undo(e):
            nonlocal used
            if used:
                return
            used = True
            try:
                undo()
            except RepositoryError as error:
                self.notify(str(error))

        self.page.show_dialog(
            ft.SnackBar(
                content=ft.Text(text),
                action=ft.SnackBarAction(label="Undo", on_click=on_undo) if undo else None,
                # A snack bar with an action stays forever unless told otherwise.
                persist=False,
                duration=8000 if undo else 4000,
                show_close_icon=True,
            )
        )

    def close_dialog(self) -> None:
        self.page.pop_dialog()

    def _budget_dialog(self, heading: str, name: str, budget, save, delete=None) -> None:
        name_field = ft.TextField(label="Name", value=name, autofocus=not name)
        budget_field = ft.TextField(
            label="Budget, VAT included (optional)",
            value=f"{budget:.2f}" if budget else "",
            prefix="€ ",
            keyboard_type=ft.KeyboardType.NUMBER,
        )

        def submit(e):
            name_field.error = budget_field.error = None
            text = budget_field.value.strip()
            amount = parse_amount(text or "0")
            if not name_field.value.strip():
                name_field.error = "Enter a name."
            if amount is None:
                budget_field.error = "Enter an amount, for example 2500."
            if name_field.error or budget_field.error:
                return
            try:
                save(name_field.value, amount)
            except RepositoryError as error:
                name_field.error = str(error)
                return
            self.close_dialog()
            self.render()
            self.notify("Saved.")

        actions: list[ft.Control] = [
            ft.TextButton("Cancel", height=TOUCH, on_click=lambda e: self.close_dialog()),
            ft.FilledButton("Save", height=TOUCH, on_click=submit),
        ]
        if delete:
            actions.insert(0, ft.TextButton("Delete", height=TOUCH, on_click=lambda e: delete()))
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

        self._budget_dialog("New house", "", 0, save)

    def edit_house(self, house) -> None:
        def save(name, budget):
            self.house = self.repo.update_house(house.id, name, budget)

        self._budget_dialog("Edit house", house.name, house.budget, save)

    def edit_room(self, room) -> None:
        house_id = self.house.id
        if room is None:
            self._budget_dialog(
                "New room", "", 0, lambda n, b: self.repo.add_room(house_id, n, b)
            )
            return

        def delete():
            self.close_dialog()
            try:
                self.repo.delete_room(house_id, room.id)
            except RepositoryError as error:
                self.page.show_dialog(
                    ft.AlertDialog(
                        title=ft.Text("Room not deleted"),
                        content=ft.Text(str(error)),
                        actions=[
                            ft.FilledButton(
                                "OK", height=TOUCH, on_click=lambda e: self.close_dialog()
                            )
                        ],
                    )
                )
                return
            self.render()

            def undo():
                self.repo.add_room(house_id, room.name, room.budget)
                self.render()

            self.notify(f"{room.name} deleted.", undo)

        self._budget_dialog(
            "Edit room", room.name, room.budget,
            lambda n, b: self.repo.update_room(house_id, room.id, n, b),
            delete,
        )

    # Rendering

    def _house_bar(self) -> ft.Control:
        return ft.Row(
            spacing=S,
            controls=[
                ft.Dropdown(
                    label="House",
                    value=str(self.house.id),
                    expand=True,
                    options=[
                        ft.DropdownOption(key=str(h.id), text=h.name)
                        for h in self.repo.list_houses()
                    ],
                    on_select=lambda e: self.select_house(e.control.value),
                ),
                ft.IconButton(
                    ft.Icons.ADD_HOME_OUTLINED, tooltip="New house", width=TOUCH, height=TOUCH,
                    on_click=lambda e: self.new_house(),
                ),
            ],
        )

    def _demo_banner(self) -> ft.Control:
        return ft.Container(
            bgcolor=ft.Colors.SURFACE_CONTAINER,
            border_radius=8,
            padding=S,
            content=ft.Row(
                spacing=S,
                controls=[
                    ft.Icon(ft.Icons.SCIENCE_OUTLINED, size=18),
                    ft.Container(
                        expand=True,
                        content=muted("Demo data. Changes are lost when the page reloads."),
                    ),
                ],
            ),
        )

    def render(self) -> None:
        page = self.page
        screen = self.form_screen
        body = screen.build() if screen else [self._house_bar(), *VIEWS[self.tab](self)]
        banner = [self._demo_banner()] if self.repo.is_demo else []
        body = [*banner, *body]
        column = ft.Column(
            tight=True, spacing=M,
            horizontal_alignment=ft.CrossAxisAlignment.STRETCH,
            controls=body,
        )
        if screen:
            screen.body, screen.header = column, banner

        width = 640 if screen or self.tab == 2 else MAX_CONTENT_WIDTH
        content: ft.Control = ft.Column(
            expand=True,
            scroll=ft.ScrollMode.AUTO,
            horizontal_alignment=ft.CrossAxisAlignment.CENTER,
            controls=[
                ft.Container(
                    width=min(width, page.width - (96 if self.wide else 0)) if page.width else None,
                    # Room below the last card for the floating button.
                    padding=ft.Padding.only(left=M, top=M, right=M, bottom=96),
                    content=column,
                )
            ],
        )
        if screen:
            content = ft.Column(expand=True, spacing=0, controls=[content, screen.footer()],
                                horizontal_alignment=ft.CrossAxisAlignment.STRETCH)

        page.navigation_bar = None
        page.floating_action_button = None
        if screen:
            layout = content
        elif self.wide:
            layout = ft.Row(
                expand=True,
                spacing=0,
                controls=[
                    ft.NavigationRail(
                        selected_index=self.tab,
                        label_type=ft.NavigationRailLabelType.ALL,
                        min_width=96,
                        destinations=[
                            ft.NavigationRailDestination(icon=i, selected_icon=s, label=n)
                            for n, i, s in DESTINATIONS
                        ],
                        on_change=lambda e: self.go(e.control.selected_index),
                    ),
                    ft.VerticalDivider(width=1),
                    content,
                ],
            )
        else:
            layout = content
            page.navigation_bar = ft.NavigationBar(
                selected_index=self.tab,
                destinations=[
                    ft.NavigationBarDestination(icon=i, selected_icon=s, label=n)
                    for n, i, s in DESTINATIONS
                ],
                on_change=lambda e: self.go(e.control.selected_index),
            )
        if not screen:
            # The label makes the one highlighted action explicit on every screen.
            page.floating_action_button = ft.FloatingActionButton(
                content="Add expense", icon=ft.Icons.ADD,
                on_click=lambda e: self.add_expense(),
            )

        page.controls = [ft.SafeArea(expand=True, content=layout)]
        page.update()


def build_page(page: ft.Page) -> None:
    page.title = "Bastion"
    page.theme = theme()
    page.dark_theme = theme()
    page.theme_mode = ft.ThemeMode.SYSTEM
    page.padding = 0
    # One repository per session: each browser tab has its own demo data.
    app = BastionApp(page, demo_repository())
    page.on_resize = app.resized
    app.render()
