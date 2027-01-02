"""App shell: house selector, responsive navigation, dialogs and actions.

``BastionApp`` is completed by the mixins in the ``ui_*`` modules.
"""

import asyncio

import flet as ft

from config import Config, ConfigError, load_config
from data.demo import demo_repository
from data.repository import Repository, RepositoryError, SignedOutError
from i18n import tr
from screens import appearance
from screens.add_expense import AddExpenseScreen
from screens.agenda import agenda_view
from screens.back_button import bind_back_button
from screens.budget import budget_view
from screens.common import M, MAX_CONTENT_WIDTH, WIDE_BREAKPOINT, secondary_button, theme
from screens.expenses import expenses
from screens.home import home_view
from screens.overview import overview
from screens.plan import plan_view
from screens.property import property_view
from screens.rooms import rooms
from screens.security import security_view
from screens.sign_in import sign_in
from screens.similar import similar_view
from screens.smart import smart_view
from screens.timeline import timeline_view
from ui_chrome import ChromeMixin, washed
from ui_files import FilesMixin
from ui_forms import ExpenseMixin
from ui_houses import HousesMixin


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
    ("Timeline", ft.Icons.TIMELINE_OUTLINED, ft.Icons.TIMELINE),
]
TIMELINE_TAB = len(DESTINATIONS) - 1
VIEWS = [overview, rooms, expenses, property_view, plan_view, security_view, smart_view,
         budget_view, similar_view, agenda_view, timeline_view]
# Each mode shows only its own tabs, after the menu.
MODES = ((0, 1, 2, 3, 4), (5,), (6,), (7,), (8,), (9,), (10,))


class BastionApp(ChromeMixin, ExpenseMixin, FilesMixin, HousesMixin):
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
        self.statement: dict = {}
        """The screenshot being read or waiting to be checked: busy, text, token."""
        self.statement_view = None
        """Redraws it while the spending section is on screen."""
        self.invoice_picker = ft.FilePicker(on_result=self._invoice_picked)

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
        self.statement_view = None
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
