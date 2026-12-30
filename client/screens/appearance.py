"""Light, dark or same as the device. The choice is remembered on this device."""

import flet as ft

from i18n import LANGUAGES, language, set_language, tr

KEY = "theme_mode"
LANGUAGE_KEY = "language"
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


def restore(page, changed=None) -> None:
    """Apply the saved choice, once the client can be asked for it."""

    async def load() -> None:
        saved = await ft.SharedPreferences().get(KEY)
        for mode, _ in CHOICES:
            if mode.value == saved:
                page.theme_mode = mode
                page.update()
        code = await ft.SharedPreferences().get(LANGUAGE_KEY)
        if code in LANGUAGES and code != language():
            set_language(page, code)
            if changed:
                changed()

    run = getattr(page, "run_task", None)
    if run:
        run(load)


def menu(
    page, icon: ft.IconData, tooltip: str, extra: list | None = None, changed=None
) -> ft.PopupMenuButton:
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
        ft.PopupMenuItem(content=tr(label), on_click=lambda e, m=mode: choose(m))
        for mode, label in CHOICES
    ]
    tick()

    def speak(code: str) -> None:
        set_language(page, code)
        run = getattr(page, "run_task", None)
        if run:
            async def save() -> None:
                await ft.SharedPreferences().set(LANGUAGE_KEY, code)

            run(save)
        if changed:
            changed()

    tongues = [
        ft.PopupMenuItem(content=name, checked=code == language(),
                         on_click=lambda e, c=code: speak(c))
        for code, name in LANGUAGES.items()
    ]
    items = [*choices, ft.PopupMenuItem(), *tongues]
    if extra:
        items += [ft.PopupMenuItem(), *extra]
    return ft.PopupMenuButton(icon=icon, tooltip=tooltip, items=items, on_open=opening)
