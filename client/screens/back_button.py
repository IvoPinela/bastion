"""Android system back button."""

from collections.abc import Callable

import flet as ft

from logic.navigation import HOME_TAB, Back, back_target


def bind_back_button(page: ft.Page, current_app: Callable[[], object | None]) -> None:
    """Handle back on the root view instead of closing the app at once.

    current_app returns the signed-in app shell, or None when there is none.
    """

    async def on_back(e) -> None:
        app = current_app()
        target = back_target(app.form_screen is not None, app.tab) if app else Back.EXIT
        # From the first tab, back returns to the menu before leaving the app.
        if target is Back.EXIT and app and getattr(app, "has_hub", False) and not app.hub:
            app.show_hub()
            target = Back.HOME
        elif target is Back.CLOSE_FORM:
            app.leave_form()  # Keeps what was typed as a draft.
        elif target is Back.HOME:
            app.go(HOME_TAB)
        # Always answer: the client waits for this before it pops.
        await e.control.confirm_pop(target is Back.EXIT)

    root = page.views[0]
    root.can_pop = False
    root.on_confirm_pop = on_back
