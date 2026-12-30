"""Sign-in with email and password. Accounts are not created here."""

import asyncio
from collections.abc import Callable

import flet as ft

from config import Config, ConfigError, check_api_url
from data.auth import SupabaseAuth
from data.http import HttpRepository
from data.repository import RepositoryError
from screens import appearance
from screens.common import M, S, TOUCH, muted, status_line, title
from i18n import tr

NOT_CONFIGURED = (
    "Sign-in is not set up: SUPABASE_URL and SUPABASE_ANON_KEY are missing. "
    "See the client README."
)


def connect(config: Config, api_url: str, email: str, password: str, transport=None):
    """Sign in and check that the API answers, so problems show on this screen."""
    auth = SupabaseAuth(config, transport=transport)
    session = auth.sign_in(email, password)
    repo = HttpRepository(api_url, auth, session, transport=transport)
    repo.list_houses()
    return repo


def sign_in(
    page: ft.Page,
    config: Config,
    message: str,
    on_signed_in: Callable,
    on_demo: Callable,
    on_language: Callable | None = None,
) -> ft.Control:
    email = ft.TextField(
        label=tr("Email"),
        keyboard_type=ft.KeyboardType.EMAIL,
        autofill_hints=[ft.AutofillHint.EMAIL],
        autofocus=True,
    )
    password = ft.TextField(
        label=tr("Password"),
        password=True,
        can_reveal_password=True,
        autofill_hints=[ft.AutofillHint.PASSWORD],
    )
    # In a browser the address is used by the computer serving the page, so
    # visitors do not get to choose it.
    server = None if page.web else ft.TextField(label=tr("Server address"), value=config.api_url)
    error = status_line(ft.Icons.ERROR_OUTLINE, message, ft.Colors.ERROR)
    error.visible = bool(message)
    busy = ft.ProgressBar(visible=False)

    def show(text: str) -> None:
        error.controls[1].value = text
        error.visible = bool(text)

    async def submit(e) -> None:
        if button.disabled:
            return
        address = config.api_url
        try:
            if not email.value.strip() or not password.value:
                raise ConfigError(tr("Enter your email and password."))
            if server:
                address = check_api_url(server.value)
        except ConfigError as problem:
            show(str(problem))
            page.update()
            return
        show("")
        button.disabled, busy.visible = True, True
        page.update()
        try:
            repo = await asyncio.to_thread(
                connect, config, address, email.value.strip(), password.value
            )
        except RepositoryError as problem:
            show(str(problem))
            button.disabled, busy.visible = False, False
            page.update()
            return
        password.value = ""
        on_signed_in(repo)

    password.on_submit = submit
    button = ft.FilledButton(tr("Sign in"), height=TOUCH, on_click=submit)
    if not config.can_sign_in:
        show(message or tr(NOT_CONFIGURED))
        button.disabled = True

    header = ft.Row(
        alignment=ft.MainAxisAlignment.SPACE_BETWEEN,
        controls=[
            title("Bastion"),
            appearance.menu(page, ft.Icons.BRIGHTNESS_6_OUTLINED, tr("Appearance"), changed=on_language),
        ],
    )
    controls: list[ft.Control] = [header, muted(tr("Sign in to see your houses."))]
    controls += [email, password, *([server] if server else []), error, busy, button]
    controls.append(
        ft.TextButton(tr("Try the demo"), height=TOUCH, on_click=lambda e: on_demo())
    )
    scrolling = ft.Column(
        tight=True,
        scroll=ft.ScrollMode.AUTO,
        horizontal_alignment=ft.CrossAxisAlignment.CENTER,
        controls=[
            ft.Container(
                width=min(400, page.width) if page.width else 400,
                padding=M,
                content=ft.Column(
                    tight=True, spacing=S + S,
                    horizontal_alignment=ft.CrossAxisAlignment.STRETCH,
                    controls=controls,
                ),
            )
        ],
    )
    return ft.Container(expand=True, alignment=ft.Alignment.TOP_CENTER, content=scrolling)
