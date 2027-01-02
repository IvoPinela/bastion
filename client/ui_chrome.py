"""What surrounds every screen: background, house bar, menu, demo banner and notices."""

import flet as ft

from i18n import tr
from screens import appearance
from screens.common import S, TOUCH, empty_state, muted


def washed(content: ft.Control) -> ft.Container:
    """One soft wash of colour behind a screen, for the cards to float on."""
    return ft.Container(expand=True, alignment=ft.Alignment.TOP_LEFT, content=content, gradient=ft.LinearGradient(
        begin=ft.Alignment.TOP_LEFT, end=ft.Alignment.BOTTOM_RIGHT,
        colors=[ft.Colors.with_opacity(0.0, ft.Colors.PRIMARY),
                ft.Colors.with_opacity(0.14, ft.Colors.PRIMARY),
                ft.Colors.with_opacity(0.12, ft.Colors.TERTIARY)]))


class ChromeMixin:
    """The parts of ``BastionApp`` drawn around a screen."""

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
