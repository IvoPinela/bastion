"""Light, dark or same as the device. The choice is remembered on this device."""

import flet as ft

KEY = "theme_mode"
CHOICES = [
    (ft.ThemeMode.LIGHT, "Light"),
    (ft.ThemeMode.DARK, "Dark"),
    (ft.ThemeMode.SYSTEM, "Same as device"),
]


def _remember(page, mode: ft.ThemeMode) -> None:
    async def save() -> None:
        await ft.SharedPreferences().set(KEY, mode.value)

    run = getattr(page, "run_task", None)
    if run:
        run(save)


def restore(page) -> None:
    """Apply the saved choice, once the client can be asked for it."""

    async def load() -> None:
        saved = await ft.SharedPreferences().get(KEY)
        for mode, _ in CHOICES:
            if mode.value == saved:
                page.theme_mode = mode
                page.update()

    run = getattr(page, "run_task", None)
    if run:
        run(load)


def menu(page, icon: ft.IconData, tooltip: str, extra: list | None = None) -> ft.PopupMenuButton:
    """A menu with the three appearance choices, then any ``extra`` items."""

    def current() -> ft.ThemeMode:
        return getattr(page, "theme_mode", None) or ft.ThemeMode.SYSTEM

    def tick() -> None:
        for item, (mode, _) in zip(choices, CHOICES):
            item.checked = mode == current()

    def choose(mode: ft.ThemeMode) -> None:
        page.theme_mode = mode
        tick()
        page.update()
        _remember(page, mode)

    def opening(e) -> None:
        tick()
        page.update()

    choices = [
        ft.PopupMenuItem(content=label, on_click=lambda e, m=mode: choose(m))
        for mode, label in CHOICES
    ]
    tick()
    items = [*choices, ft.PopupMenuItem(), *extra] if extra else choices
    return ft.PopupMenuButton(icon=icon, tooltip=tooltip, items=items, on_open=opening)
