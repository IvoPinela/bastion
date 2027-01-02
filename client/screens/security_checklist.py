"""The hardening checklist: what the owner says was done."""

import flet as ft

from i18n import tr
from screens.common import XS, card, heading, muted


# --- Hardening checklist ---------------------------------------------------------

# (key, what to do, why and how). The scanner cannot check any of these.
HARDENING = (
    ("wpa", "Wi-Fi uses WPA3, or at least WPA2 (AES)",
     "In the router's Wi-Fi security settings. Avoid WEP, WPA and TKIP: they can be broken."),
    ("wifi_password", "The Wi-Fi password is long and is not the one on the label",
     "Use several unrelated words, at least 15 characters."),
    ("admin_password", "The router administration password was changed",
     "Open the address on the router label, often 192.168.1.1 or 192.168.1.254. If the "
     "operator locks a setting, ask their support."),
    ("wps", "WPS is off",
     "Connecting with a button or PIN is convenient, but the PIN can be guessed."),
    ("upnp", "UPnP is off",
     "It lets devices open ports to the internet without asking you. Some games may need "
     "a port opened by hand."),
    ("remote", "Remote administration and unused port forwarding are off",
     "Nobody should reach the router's settings from the internet."),
    ("guest", "Visitors and smart devices use a guest network",
     "A camera or plug that is taken over then cannot reach your computers."),
    ("updates", "Router, phones, computers and smart devices are up to date",
     "Turn on automatic updates where possible. Replace devices that no longer get them."),
    ("iot_passwords", "No camera or smart device keeps its factory password",
     "Change it in the device's app, and turn on two-step verification if offered."),
)


def _ticked(app) -> set[str]:
    """What the owner marked as done for this house, for as long as the app is open."""
    if not hasattr(app, "security_checklist"):
        app.security_checklist = {}
    return app.security_checklist.setdefault(app.house.id, set())


def _checklist_section(app) -> list[ft.Control]:
    done = _ticked(app)
    progress = ft.Text(weight=ft.FontWeight.W_500)
    bar = ft.ProgressBar(bar_height=10, border_radius=4)

    def count():
        progress.value = tr("{0} of {1} done", len(done), len(HARDENING))
        bar.value = len(done) / len(HARDENING)
        bar.semantics_label = progress.value

    def toggle(key: str, value: bool) -> None:
        done.add(key) if value else done.discard(key)
        count()
        app.page.update()

    count()
    rows: list[ft.Control] = [
        heading(tr("Harden your router and smart devices")),
        muted(tr(
            "Tick what you have checked yourself; the scanner cannot verify it. The ticks are "
            "kept only until you close or reload the app, or sign out."
        )),
        progress,
        bar,
    ]
    for key, what, how in HARDENING:
        rows.append(ft.Row(
            spacing=XS, vertical_alignment=ft.CrossAxisAlignment.START,
            controls=[
                ft.Checkbox(
                    value=key in done, data=key, semantics_label=tr(what),
                    on_change=lambda e, k=key: toggle(k, bool(e.control.value)),
                ),
                ft.Column(expand=True, spacing=0, controls=[ft.Text(tr(what)), muted(tr(how))]),
            ],
        ))
    return [card(*rows)]
