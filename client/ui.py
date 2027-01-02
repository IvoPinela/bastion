"""App shell: house selector, responsive navigation, dialogs and actions."""

import asyncio
from datetime import date

import flet as ft

from attachment import AttachmentError, make_attachment
from config import Config, ConfigError, load_config
from data.demo import demo_repository
from data.repository import Repository, RepositoryError, SignedOutError
from logic.formatting import parse_amount
from logic.forms import ExpenseForm
from logic.insights import new_form, saved_message
from screens import appearance
from screens.home import home_view
from screens.plan import plan_view
from screens.smart import smart_view
from screens.security import security_view
from screens.add_expense import AddExpenseScreen
from screens.budget import budget_view
from screens.similar import similar_view
from screens.agenda import agenda_view
from screens.back_button import bind_back_button
from screens.common import (
    DECIMAL_KEYBOARD, M, MAX_CONTENT_WIDTH, S, TOUCH, WIDE_BREAKPOINT, empty_state, muted,
    secondary_button, theme,
)
from screens.expenses import expenses
from screens.overview import overview
from screens.property import property_view
from screens.rooms import rooms
from screens.sign_in import sign_in
from i18n import tr

# Key destinations first and last.
DESTINATIONS = [
    ("Overview", ft.Icons.DASHBOARD_OUTLINED, ft.Icons.DASHBOARD),
    ("Rooms", ft.Icons.MEETING_ROOM_OUTLINED, ft.Icons.MEETING_ROOM),
    ("Expenses", ft.Icons.RECEIPT_LONG_OUTLINED, ft.Icons.RECEIPT_LONG),
    ("Property", ft.Icons.REAL_ESTATE_AGENT_OUTLINED, ft.Icons.REAL_ESTATE_AGENT),
    ("Floor plan", ft.Icons.ARCHITECTURE_OUTLINED, ft.Icons.ARCHITECTURE),
    ("Security", ft.Icons.SECURITY_OUTLINED, ft.Icons.SECURITY),
    ("Smart home", ft.Icons.LIGHTBULB_OUTLINE, ft.Icons.LIGHTBULB),
    ("My money", ft.Icons.SAVINGS_OUTLINED, ft.Icons.SAVINGS),
    ("Similar houses", ft.Icons.TRAVEL_EXPLORE_OUTLINED, ft.Icons.TRAVEL_EXPLORE),
    ("Deadlines", ft.Icons.NOTIFICATIONS_ACTIVE_OUTLINED, ft.Icons.NOTIFICATIONS_ACTIVE),
]
VIEWS = [overview, rooms, expenses, property_view, plan_view, security_view, smart_view,
         budget_view, similar_view, agenda_view]
# Each mode shows only its own tabs, after the menu.
MODES = ((0, 1, 2, 3, 4), (5,), (6,), (7,), (8,), (9,))


def washed(content: ft.Control) -> ft.Container:
    """One soft wash of colour behind a screen, for the cards to float on."""
    return ft.Container(expand=True, alignment=ft.Alignment.TOP_LEFT, content=content, gradient=ft.LinearGradient(
        begin=ft.Alignment.TOP_LEFT, end=ft.Alignment.BOTTOM_RIGHT,
        colors=[ft.Colors.with_opacity(0.0, ft.Colors.PRIMARY),
                ft.Colors.with_opacity(0.14, ft.Colors.PRIMARY),
                ft.Colors.with_opacity(0.12, ft.Colors.TERTIARY)]))


class BastionApp:
    def __init__(self, page: ft.Page, repo: Repository, on_exit=None):
        self.page = page
        self.repo = repo
        self.on_exit = on_exit
        """Called with a message to go back to the sign-in screen."""
        self.house = None  # chosen when rendering
        self.tab = 0
        self.property_section = "house"
        self._shown = None
        """The screen last drawn, to animate only when it changes."""
        self.hub = False
        """True on the first screen, where a mode is chosen."""
        self.has_hub = False
        self.photo_room = None
        self.wall = "north"
        """Room and wall that picked photos belong to, while inside a room."""
        self.room_filter = None
        self.tenant_target = None
        """Tenant and kind that picked files belong to, while a tenant is open."""
        self.form_screen: AddExpenseScreen | None = None
        self.document_kind = "contract"
        self.map_step = 0
        """Zoom steps the user added to the property map."""
        self.wide = self._is_wide(page.width)
        self.picker = ft.FilePicker(on_result=self._files_picked)
        self.statement_picker = ft.FilePicker(on_result=self._statement_picked)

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
        self.tab, self.room_filter, self.hub = tab, room_id, False
        self.render()

    def show_hub(self) -> None:
        self.hub = True
        self.render()

    def select_house(self, house_id: str) -> None:
        def select():
            self.house = next(h for h in self.repo.list_houses() if str(h.id) == house_id)
            self.room_filter = None
            self.render()

        self.attempt(select)

    # Problems and session

    def attempt(self, action) -> None:
        """Run something that reaches the data, and explain a failure."""
        try:
            action()
        except SignedOutError as error:
            self.exit(str(error))
        except RepositoryError as error:
            self.notify(str(error))

    def exit(self, message: str = "") -> None:
        if self.on_exit:
            self.on_exit(message)

    def sign_out(self) -> None:
        self.repo.sign_out()
        self.exit()

    def reload(self) -> None:
        self.repo.refresh()
        self.render()

    # Expense form

    def add_expense(self) -> None:
        self.attempt(
            lambda: self.open_form(
                new_form(
                    self.house.id,
                    self.repo.list_expenses(self.house.id),
                    self.repo.list_rooms(self.house.id),
                    date.today(),
                )
            )
        )

    def open_form(self, form: ExpenseForm) -> None:
        self.attempt(lambda: self._open_form(form))

    def _open_form(self, form: ExpenseForm) -> None:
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
            self.notify(tr("Draft saved. Resume it from the overview."))
        else:
            self.repo.delete_draft(form.house_id, form.id)
            self.render()

    def discard(self, form: ExpenseForm) -> None:
        self.repo.delete_draft(form.house_id, form.id)
        self.render()

        def undo():
            self.repo.save_draft(form)
            self.render()

        self.notify(tr("Draft discarded."), undo)

    def _statement_picked(self, e) -> None:
        if not e.files or not e.files[0].bytes:
            return
        reading, done = self.statement_reading
        image = e.files[0].bytes

        def work():
            reading(True)
            try:
                done(self.repo.read_statement_image(image))
            except RepositoryError as error:
                reading(False)
                self.notify(str(error))

        run = getattr(self.page, "run_thread", None)
        run(work) if run else work()

    def _files_picked(self, e: ft.FilePickerResultEvent) -> None:
        if self.form_screen and e.files:  # Empty when the user cancels.
            self.form_screen.add_files(e.files)
        elif e.files and self.tenant_target:
            self.attempt(lambda: self.add_tenant_files(e.files))
        elif e.files and self.photo_room:
            self.attempt(lambda: self.add_photos(e.files))
        elif e.files:
            self.attempt(lambda: self.add_documents(e.files))

    def add_photos(self, files) -> None:
        for picked in files:
            try:
                file = make_attachment(picked.name, picked.size, picked.bytes)
            except AttachmentError as error:
                self.notify(str(error))
                return
            self.repo.add_photo(self.house.id, self.photo_room, self.wall, file)
        self.render()
        self.notify(tr("Photo saved."))

    def add_tenant_files(self, files) -> None:
        tenant_id, phase = self.tenant_target
        for picked in files:
            try:
                file = make_attachment(picked.name, picked.size, picked.bytes)
            except AttachmentError as error:
                self.notify(str(error))
                return
            self.repo.add_tenant_file(self.house.id, tenant_id, phase, file)
        self.render()
        self.notify(tr("Photo saved."))

    def add_documents(self, files) -> None:
        for picked in files:
            try:
                file = make_attachment(picked.name, picked.size, picked.bytes)
            except AttachmentError as error:
                self.notify(str(error))
                return
            self.repo.add_document(self.house.id, self.document_kind, file)
        self.render()
        self.notify(tr("Document saved."))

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
            self.notify(tr("Expense removed and kept as a draft."))

        try:
            message = saved_message(self.repo.summary(expense.house_id), expense)
        except RepositoryError:
            message = tr("Expense saved.")
        self.notify(message, undo)

    def delete(self, expense) -> None:
        self.close_dialog()

        def remove():
            removed = self.repo.delete_expense(expense.house_id, expense.id)
            self.render()

            def undo():
                self.repo.restore_expense(removed)
                self.render()

            self.notify(tr("Expense deleted."), undo)

        self.attempt(remove)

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
                action=ft.SnackBarAction(label=tr("Undo"), on_click=on_undo) if undo else None,
                # A snack bar with an action stays forever unless told otherwise.
                persist=False,
                duration=8000 if undo else 4000,
                show_close_icon=True,
            )
        )

    def close_dialog(self) -> None:
        self.page.pop_dialog()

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

    # Rendering

    def _house_bar(self) -> ft.Control:
        return ft.Row(
            spacing=S,
            controls=[
                ft.Dropdown(
                    label=tr("House"),
                    value=str(self.house.id),
                    expand=True,
                    options=[
                        ft.DropdownOption(key=str(h.id), text=h.name)
                        for h in self.repo.list_houses()
                    ],
                    on_select=lambda e: self.select_house(e.control.value),
                ),
                ft.IconButton(
                    ft.Icons.ADD_HOME_OUTLINED, tooltip=tr("New house"), width=TOUCH, height=TOUCH,
                    on_click=lambda e: self.new_house(),
                ),
                self._menu(),
            ],
        )

    def _menu(self) -> ft.Control:
        """Appearance and, when signed in, the account actions."""
        account = [] if self.repo.is_demo else [
            ft.PopupMenuItem(
                content=tr("Reload"), icon=ft.Icons.REFRESH, on_click=lambda e: self.reload()
            ),
            ft.PopupMenuItem(
                content=tr("Sign out"), icon=ft.Icons.LOGOUT, on_click=lambda e: self.sign_out()
            ),
        ]
        return appearance.menu(self.page, ft.Icons.MORE_VERT, tr("Menu"), account, self.render)

    def _account_buttons(self) -> list[ft.Control]:
        if self.repo.is_demo:
            return []
        return [
            ft.IconButton(
                ft.Icons.REFRESH, tooltip=tr("Reload"), width=TOUCH, height=TOUCH,
                on_click=lambda e: self.reload(),
            ),
            ft.IconButton(
                ft.Icons.LOGOUT, tooltip=tr("Sign out"), width=TOUCH, height=TOUCH,
                on_click=lambda e: self.sign_out(),
            ),
        ]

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
                        content=muted(tr("Demo data. Changes are lost when the page reloads.")),
                    ),
                    *(
                        [ft.TextButton(tr("Exit demo"), on_click=lambda e: self.exit())]
                        if self.on_exit else []
                    ),
                ],
            ),
        )

    def _show_alone(self, control: ft.Control) -> None:
        """A screen without navigation."""
        self.page.navigation_bar = None
        self.page.floating_action_button = None
        self.page.controls = [ft.SafeArea(expand=True, content=washed(control))]
        self.page.update()

    def _render_notice(self, icon, text: str, *buttons: ft.Control) -> None:
        self._show_alone(
            empty_state(icon, text, ft.Row(
                wrap=True, spacing=S, alignment=ft.MainAxisAlignment.CENTER,
                controls=[*buttons, *self._account_buttons()],
            ))
        )

    def render(self) -> None:
        try:
            self._render()
        except SignedOutError as error:
            self.exit(str(error))
        except RepositoryError as error:
            self._render_notice(
                ft.Icons.CLOUD_OFF_OUTLINED, str(error),
                secondary_button(tr("Try again"), lambda e: self.reload(), ft.Icons.REFRESH),
            )

    def _render(self) -> None:
        page = self.page
        if not self.form_screen:
            houses = self.repo.list_houses()
            current = self.house.id if self.house else None
            self.house = next(
                (h for h in houses if h.id == current), houses[0] if houses else None
            )
            if self.house is None:
                self._render_notice(
                    ft.Icons.HOME_OUTLINED, tr("No houses yet. Create the first one."),
                    secondary_button(
                        tr("New house"), lambda e: self.new_house(), ft.Icons.ADD_HOME_OUTLINED
                    ),
                )
                return
        screen = self.form_screen
        self.photo_room = None
        self.tenant_target = None
        view = home_view if self.hub else VIEWS[self.tab]
        body = screen.build() if screen else [self._house_bar(), *view(self)]
        banner = [self._demo_banner()] if self.repo.is_demo else []
        body = [*banner, *body]
        # Fade and slide in when the screen changes, not on every redraw.
        shown = (self.hub, self.tab, self.property_section, screen is not None)
        enter = shown != self._shown and callable(getattr(page, "run_task", None))
        self._shown = shown
        column = ft.Column(
            tight=True, spacing=M,
            opacity=0 if enter else 1,
            offset=ft.Offset(0, 0.03 if enter else 0),
            animate_opacity=ft.Animation(280, ft.AnimationCurve.EASE_OUT),
            animate_offset=ft.Animation(280, ft.AnimationCurve.EASE_OUT),
            horizontal_alignment=ft.CrossAxisAlignment.STRETCH,
            controls=body,
        )
        if screen:
            screen.body, screen.header = column, banner

        width = 640 if screen or (self.tab == 2 and not self.hub) else MAX_CONTENT_WIDTH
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
        # The menu first, then the tabs of the current mode.
        tabs = next(m for m in MODES if self.tab in m)
        items = [(tr("Menu"), ft.Icons.APPS_OUTLINED, ft.Icons.APPS)] + [
            (tr(DESTINATIONS[i][0]), *DESTINATIONS[i][1:]) for i in tabs
        ]
        selected = tabs.index(self.tab) + 1

        def chosen(e):
            index = e.control.selected_index
            if index:
                self.go(tabs[index - 1])
            else:
                self.show_hub()

        if screen or self.hub:
            layout = content
        elif self.wide:
            layout = ft.Row(
                expand=True,
                spacing=0,
                controls=[
                    ft.NavigationRail(
                        selected_index=selected,
                        label_type=ft.NavigationRailLabelType.ALL,
                        min_width=96,
                        destinations=[
                            ft.NavigationRailDestination(icon=i, selected_icon=s, label=n)
                            for n, i, s in items
                        ],
                        on_change=chosen,
                    ),
                    ft.VerticalDivider(width=1),
                    content,
                ],
            )
        else:
            layout = content
            page.navigation_bar = ft.NavigationBar(
                selected_index=selected,
                destinations=[
                    ft.NavigationBarDestination(icon=i, selected_icon=s, label=n)
                    for n, i, s in items
                ],
                on_change=chosen,
            )
        if not screen and not self.hub and self.tab in MODES[0]:
            # The label makes the one highlighted action explicit on every screen.
            page.floating_action_button = ft.FloatingActionButton(
                content=tr("Add expense"), icon=ft.Icons.ADD,
                on_click=lambda e: self.add_expense(),
            )

        page.controls = [ft.SafeArea(expand=True, content=washed(layout))]
        page.update()
        if enter:
            async def reveal_screen() -> None:
                await asyncio.sleep(0.05)
                column.opacity, column.offset = 1, ft.Offset(0, 0)
                try:
                    column.update()
                except RuntimeError:  # already replaced by another screen
                    pass

            page.run_task(reveal_screen)


def build_page(page: ft.Page) -> None:
    page.title = "Bastion"
    page.theme = theme()
    page.dark_theme = theme()
    page.theme_mode = ft.ThemeMode.SYSTEM
    page.padding = 0
    # One app and repository per session: tabs do not share data or sign-ins.
    current: BastionApp | None = None

    def open_app(repo: Repository) -> None:
        nonlocal current
        current = BastionApp(page, repo, on_exit=show_sign_in)
        current.hub = current.has_hub = True
        current.render()

    def show_sign_in(message: str = "") -> None:
        nonlocal current
        current = None
        try:
            config = load_config()
        except ConfigError as error:
            config, message = Config(), str(error)
        page.navigation_bar = None
        page.floating_action_button = None
        view = sign_in(
            page, config, message, open_app, lambda: open_app(demo_repository()),
            lambda: show_sign_in(),
        )
        page.controls = [ft.SafeArea(expand=True, content=washed(view))]
        page.update()

    page.on_resize = lambda e: current.resized(e) if current else None
    bind_back_button(page, lambda: current)
    show_sign_in()
    appearance.restore(page, lambda: current.render() if current else show_sign_in())
