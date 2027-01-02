"""Registering and revoking the scanners that send the results."""

import re

import flet as ft

from data.repository import RepositoryError
from data.security import MAX_LABEL, Scanner
from i18n import tr
from screens.common import S, TOUCH, card, heading, muted, secondary_button, status_line
from screens.security_common import _moment


# --- Scanners --------------------------------------------------------------------


def _agent_address(app) -> tuple[str, str]:
    """The address to put in the scanner's settings, and what to know about it."""
    url = getattr(app.repo, "api_url", "").rstrip("/")
    local = re.match(r"http://(localhost|127\.0\.0\.1|\[::1\])(:\d+)?(/|$)", url)
    if url.startswith("https://") or local:
        return url, ""
    return "http://127.0.0.1:8000", tr(
        "The scanner only accepts HTTPS, or plain HTTP on the same computer as the server. "
        "Use the address above if both run on one computer."
    )


def _show_token(app, scanner: Scanner, token: str) -> None:
    """The only moment the token can be seen."""
    address, note = _agent_address(app)
    settings = (
        f"BASTION_API_URL={address}\n"
        f"BASTION_SCANNER_TOKEN={token}\n"
        "BASTION_RANGES=192.168.1.0/24"
    )
    copy_button = ft.OutlinedButton(tr("Copy settings"), icon=ft.Icons.COPY, height=TOUCH)

    async def copy(e):
        await ft.Clipboard().set(settings)
        copy_button.content = tr("Copied")
        app.page.update()

    copy_button.on_click = copy
    steps = [
        tr("1. On a computer at home, install Python 3.13 and Nmap (with Npcap)."),
        tr("2. Put the lines below in the file agent/.env."),
        tr("3. Change the range to the one of your home network, shown in your router."),
        tr("4. From the agent folder, run: {0}", r"..\.venv\Scripts\python -m bastion_scanner"),
        tr("5. To scan regularly, schedule that command in the Windows Task Scheduler."),
    ]
    warnings = [
        status_line(ft.Icons.KEY, tr(
            "Copy the token now. It is shown only once; if you lose it, revoke this scanner "
            "and create another."
        )),
        muted(tr("Keep it secret. Only scan networks you own or are allowed to scan.")),
    ]
    if app.repo.is_demo:
        warnings.insert(0, status_line(
            ft.Icons.SCIENCE_OUTLINED, tr("Demo: this token does not work.")
        ))
    app.page.show_dialog(ft.AlertDialog(
        modal=True,
        title=ft.Text(tr('Set up {0}', scanner.name)),
        scrollable=True,
        content=ft.Column(
            width=420, tight=True, spacing=S,
            horizontal_alignment=ft.CrossAxisAlignment.STRETCH,
            controls=[
                *warnings,
                *[ft.Text(step) for step in steps],
                ft.Text(settings, selectable=True, font_family="monospace"),
                *([muted(note)] if note else []),
                copy_button,
            ],
        ),
        actions=[
            ft.FilledButton(tr("I have saved the token"), height=TOUCH,
                            on_click=lambda e: app.close_dialog()),
        ],
    ))


def add_scanner(app) -> None:
    house_id = app.house.id
    name = ft.TextField(
        label=tr("Name (for example the computer it runs on)"), autofocus=True,
        max_length=MAX_LABEL,
    )

    def create(e):
        if not (name.value or "").strip():
            name.error = tr("Enter a name.")
            app.page.update()
            return
        try:
            scanner, token = app.repo.create_scanner(house_id, name.value)
        except RepositoryError as error:
            app.close_dialog()
            app.attempt(lambda: _raise(error))  # signs out when the session is over
            return
        app.close_dialog()
        app.render()
        _show_token(app, scanner, token)

    app.page.show_dialog(ft.AlertDialog(
        title=ft.Text(tr("Add scanner")),
        content=ft.Column(width=360, tight=True, controls=[name]),
        actions=[
            ft.TextButton(tr("Cancel"), height=TOUCH, on_click=lambda e: app.close_dialog()),
            ft.FilledButton(tr("Create"), height=TOUCH, on_click=create),
        ],
    ))


def _raise(error: Exception):
    raise error


def revoke_scanner(app, scanner: Scanner) -> None:
    def revoke(e):
        app.close_dialog()

        def act():
            app.repo.revoke_scanner(scanner.house_id, scanner.id)
            app.render()
            app.notify(tr("Scanner revoked."))

        app.attempt(act)

    app.page.show_dialog(ft.AlertDialog(
        title=ft.Text(tr('Revoke {0}?', scanner.name)),
        content=ft.Text(tr(
            "Its token stops working and this cannot be undone. What it already found is kept."
        )),
        actions=[
            ft.TextButton(tr("Cancel"), height=TOUCH, on_click=lambda e: app.close_dialog()),
            ft.FilledButton(tr("Revoke"), height=TOUCH, on_click=revoke),
        ],
    ))


def _scanners_card(app, scanners: list[Scanner]) -> ft.Control:
    rows: list[ft.Control] = [
        heading(tr("Scanners")),
        muted(tr("A scanner is a small program on a computer at home that looks for devices.")),
    ]
    for scanner in scanners:
        if scanner.revoked_at:
            state = tr('Revoked {0}', _moment(scanner.revoked_at))
        elif scanner.last_seen_at:
            state = tr('Last scan sent {0}', _moment(scanner.last_seen_at))
        else:
            state = tr("No scan received yet")
        rows.append(ft.Row(spacing=S, controls=[
            ft.Column(expand=True, spacing=0, controls=[ft.Text(scanner.name), muted(state)]),
            *([] if scanner.revoked_at else [ft.IconButton(
                ft.Icons.BLOCK, tooltip=tr('Revoke {0}', scanner.name), width=TOUCH,
                height=TOUCH, on_click=lambda e, s=scanner: revoke_scanner(app, s),
            )]),
        ]))
    rows.append(secondary_button(tr("Add scanner"), lambda e: add_scanner(app), ft.Icons.ADD))
    return card(*rows)
