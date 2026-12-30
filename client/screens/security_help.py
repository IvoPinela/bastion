"""Plain explanations and how to scan the home network from a computer."""

import flet as ft

from i18n import tr
from screens.common import card, grid, heading, muted

_TERMS = (
    ("Device", "Anything connected to your network: phone, camera, TV, printer."),
    ("Port", "A numbered door on a device where a service waits for connections."),
    ("Open port", "The door answers. Normal for some services, risky for others."),
    ("Telnet (23)", "Old remote control without encryption. Turn it off."),
    ("Web page (80, 443)", "Settings page of a device. 80 is not encrypted, 443 is."),
    ("Alert", "Something changed or looks risky. It tells you what to do."),
)

_STEPS = (
    "1. On a computer at home, install Python 3.13 and Nmap (nmap.org), with Npcap.",
    "2. In Scanners below, create a scanner and copy its token. It is shown once.",
    "3. Copy agent/.env.example to agent/.env and put the token and your range there.",
    "4. Try it first without sending anything:",
)
_COMMANDS = (
    "cd agent\n"
    "..\\.venv\\Scripts\\python -m bastion_scanner --dry-run\n"
    "..\\.venv\\Scripts\\python -m bastion_scanner"
)


def security_help() -> list[ft.Control]:
    return [grid([
        card(
            heading(tr("How to scan from your computer")),
            *[ft.Text(tr(step)) for step in _STEPS],
            ft.Container(
                bgcolor=ft.Colors.SURFACE_CONTAINER_HIGHEST, border_radius=8, padding=12,
                content=ft.Text(_COMMANDS, font_family="monospace", size=12, selectable=True),
            ),
            ft.Text(tr("5. Come back here and reload to see the devices and alerts.")),
            muted(tr("Only scan your own network. The scanner looks for devices and open ports; "
                     "it never tries passwords or attacks.")),
        ),
        card(
            heading(tr("What the words mean")),
            *[
                ft.Column(tight=True, spacing=0, controls=[
                    ft.Text(tr(term), weight=ft.FontWeight.W_600), muted(tr(meaning)),
                ])
                for term, meaning in _TERMS
            ],
        ),
    ])]
