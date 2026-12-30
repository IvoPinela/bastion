"""Where the system back button leads. No UI imports, so it is easy to test."""

from enum import Enum

HOME_TAB = 0


class Back(Enum):
    CLOSE_FORM = "close form"
    HOME = "home"
    EXIT = "exit"


def back_target(form_open: bool, tab: int) -> Back:
    """Undo one step: the open form first, then the tab, then leave the app.

    Dialogs are not covered: the client closes them itself.
    """
    if form_open:
        return Back.CLOSE_FORM
    if tab != HOME_TAB:
        return Back.HOME
    return Back.EXIT
