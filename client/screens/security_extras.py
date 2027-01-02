"""The action plan, the week's changes, the "something is wrong" guide and the report.

``security.py`` hands over what it already computed, so there is one source of rules.
"""

from datetime import UTC, date, datetime

import flet as ft

from data.repository import RepositoryError
from i18n import tr
from logic.formatting import date_text
from logic.export import pdf, xlsx
from logic.security_plan import (
    Action, actions, device_label, device_score, exposure, recent_changes, score_level,
)
from screens import palette
from screens.common import S, card, grid, heading, muted, pair, secondary_button, status_line

FIRST_ACTIONS = 5
_ICONS = {
    "critical": ("Critical", ft.Icons.DANGEROUS_OUTLINED),
    "warning": ("Warning", ft.Icons.WARNING_AMBER),
    "info": ("Information", ft.Icons.INFO_OUTLINE),
}
_GUIDE = (
    "1. Change the Wi-Fi password and the router administration password.",
    "2. In the router, remove the devices you do not recognise.",
    "3. Update the router and the devices, and turn off WPS and remote administration.",
    "4. Change the passwords of important accounts from a device you trust, and turn on "
    "two-step verification.",
    "5. If money or personal data is involved, contact your bank and report it to the police.",
)


def _action_row(number: int, action: Action) -> ft.Control:
    word, icon = _ICONS.get(action.severity, _ICONS["info"])
    what = f"{number}. {tr(word)}" + (f" · {action.subject}" if action.subject else "")
    return ft.Column(tight=True, spacing=2, controls=[
        status_line(icon, what, ft.Colors.ERROR if action.severity == "critical" else None),
        ft.Text(tr(action.why)),
        ft.Text(tr("What to do: {0}", tr(action.todo)), weight=ft.FontWeight.W_500),
    ])


def action_plan_card(app, devices, status, find_risk) -> ft.Control:
    found = actions(devices, status.stale, status.last_scan is not None, find_risk)
    rows: list[ft.Control] = [heading(tr("What to do first"))]
    if not found:
        rows.append(muted(tr("Nothing to do from what the last scan saw.")))
        return card(*rows)
    shown = len(found) if getattr(app, "security_all_actions", False) else FIRST_ACTIONS
    rows.append(muted(tr("The most urgent is at the top. Do them one at a time.")))
    rows += [_action_row(i, a) for i, a in enumerate(found[:shown], 1)]
    if len(found) > shown:
        def all_of_them(e):
            app.security_all_actions = True
            app.render()

        rows.append(secondary_button(
            tr("Show all {0}", len(found)), all_of_them, ft.Icons.EXPAND_MORE))
    return card(*rows)


def week_card(devices) -> ft.Control:
    new, ports = recent_changes(devices, datetime.now(UTC))
    return card(
        heading(tr("Last 7 days")),
        pair(tr("New devices"), str(new)),
        pair(tr("Ports newly open"), str(ports)),
        muted(tr("A change you did not make is worth checking.") if new or ports
              else tr("Nothing new appeared on your network.")),
    )


def guide_card() -> ft.Control:
    return card(
        heading(tr("If you think someone got in")),
        *[ft.Text(tr(step)) for step in _GUIDE],
    )


def _open_ports(device) -> str:
    return ", ".join(
        f"{p.port}/{p.protocol}" + (f" ({p.service})" if p.service else "")
        for p in device.ports if p.open
    )


def _todo_lines(devices, status, find_risk) -> list[tuple[str, str, str, str]]:
    found = actions(devices, status.stale, status.last_scan is not None, find_risk)
    return [
        (tr(_ICONS.get(a.severity, _ICONS["info"])[0]), a.subject, tr(a.why), tr(a.todo))
        for a in found
    ]


def report_pdf(house: str, devices, status, find_risk) -> bytes:
    todo = _todo_lines(devices, status, find_risk)
    listed = []
    for d in devices:
        known = tr("Known device") if d.known else tr("Not yet marked as known")
        listed.append(f"{device_label(d)[:40]}  {d.ip or '-'}  {d.mac}  {known}")
        if ports := _open_ports(d):
            listed.append(f"    {tr('Open ports')}: {ports[:90]}")
    lines = []
    for severity, subject, why, what in todo:
        lines += [f"{severity} {subject[:40]}", *_wrap(why), *_wrap(what), ""]
    return pdf(f"Bastion - {tr('Security report')} - {house}", [
        (tr("Status"), [date_text(date.today()), status.headline, *_wrap(status.detail)]),
        (tr("What to do first"),
         lines or _wrap(tr("Nothing to do from what the last scan saw."))),
        (tr("Devices ({0})", len(devices)), listed),
        ("", _wrap(tr(
            "Only common TCP ports are checked, so this is not a guarantee of security. "
            "Keep this file private: it describes your network."))),
    ])


def _wrap(text: str, width: int = 95) -> list[str]:
    """The PDF writer does not wrap lines."""
    lines, line = [], ""
    for word in text.split():
        if line and len(line) + len(word) >= width:
            lines.append(line)
            line = word
        else:
            line = f"{line} {word}".strip()
    return [*lines, line] if line else lines


def report_xlsx(devices, status, find_risk) -> bytes:
    todo = [[tr("Level"), tr("Device"), tr("Why"), tr("What to do")]]
    todo += [list(row) for row in _todo_lines(devices, status, find_risk)]
    listed = [[tr("Device"), tr("IP address"), tr("MAC address"), tr("Known device"),
               tr("Open ports")]]
    listed += [[device_label(d), d.ip or "", d.mac, tr("Yes") if d.known else tr("No"),
                _open_ports(d)] for d in devices]
    return xlsx([(tr("What to do"), todo), (tr("Devices"), listed)])


def report_card(app, devices, status, find_risk) -> ft.Control:
    def save(kind: str, build):
        def go(e):
            async def run() -> None:
                try:
                    data = build()
                    saved = await app.picker.save_file(
                        file_name=f"Bastion security {date.today().isoformat()}.{kind}",
                        file_type=ft.FilePickerFileType.CUSTOM, allowed_extensions=[kind],
                        src_bytes=data,
                    )
                except RepositoryError as error:
                    app.notify(str(error))
                    return
                # The browser downloads without returning a path.
                if saved or app.page.web:
                    app.notify(tr("File created."))

            app.page.run_task(run)
        return go

    return card(
        heading(tr("Security report")),
        muted(tr("The list of things to do and your devices, to keep or to show an installer.")),
        ft.Row(wrap=True, spacing=S, run_spacing=S, controls=[
            secondary_button(
                tr("Download PDF"),
                save("pdf", lambda: report_pdf(app.house.name, devices, status, find_risk)),
                ft.Icons.PICTURE_AS_PDF),
            secondary_button(
                tr("Download Excel"),
                save("xlsx", lambda: report_xlsx(devices, status, find_risk)),
                ft.Icons.TABLE_VIEW),
        ]),
    )


def overview(app, devices, status, find_risk) -> list[ft.Control]:
    """Shown near the top once a scan has arrived."""
    return [
        grid([score_card(devices, find_risk), exposure_card(devices)]),
        action_plan_card(app, devices, status, find_risk),
        grid([week_card(devices), report_card(app, devices, status, find_risk)]),
    ]


_LEVELS = {"good": (palette.GOOD, ft.Icons.CHECK_CIRCLE_OUTLINE, "Good"),
           "attention": (palette.ATTENTION, ft.Icons.WARNING_AMBER, "Needs attention"),
           "danger": (palette.DANGER, ft.Icons.DANGEROUS_OUTLINED, "Act now")}
_GROUPS = {"remote": ("Remote control", palette.RED, ft.Icons.SETTINGS_REMOTE, "Lets someone operate a device."),
           "files": ("File sharing", palette.ORANGE, ft.Icons.FOLDER_SHARED, "Lets others read or write files."),
           "web": ("Web pages", palette.BLUE, ft.Icons.LANGUAGE, "Settings pages of routers and devices."),
           "data": ("Databases", palette.VIOLET, ft.Icons.STORAGE, "Stored data, rarely meant to be open."),
           "smart": ("Smart devices", palette.AQUA, ft.Icons.SENSORS, "Cameras, printers and sensors."),
           "other": ("Other", palette.GREY, ft.Icons.MORE_HORIZ, "Anything else that answers.")}


def score_card(devices, find_risk) -> ft.Control:
    rows: list[ft.Control] = [heading(tr("Score of each device"))]
    if not devices:
        return card(*rows, muted(tr("Devices appear here after the first scan.")))
    scored = sorted(((device_score(d, find_risk), device_label(d)) for d in devices))
    average = round(sum(s for s, _ in scored) / len(scored))
    color, icon, word = _LEVELS[score_level(average)]
    rows.append(ft.Row(spacing=S, controls=[
        ft.Icon(icon, color=color, size=30),
        ft.Text(f"{average}/100 · {tr(word)}", size=24, weight=ft.FontWeight.W_700)]))
    for score, name in scored[:12]:
        color, icon, word = _LEVELS[score_level(score)]
        rows += [
            ft.Row(spacing=S, controls=[
                ft.Icon(icon, color=color, size=18), ft.Text(name, expand=True),
                ft.Text(f"{score} · {tr(word)}")]),
            ft.ProgressBar(value=score / 100, color=color, bar_height=8, border_radius=4),
        ]
    rows.append(muted(tr("From open ports and unknown devices only. Not a full audit.")))
    return card(*rows)


def exposure_card(devices) -> ft.Control:
    rows: list[ft.Control] = [heading(tr("What is open, by kind"))]
    found = exposure(devices)
    if not found:
        return card(*rows, muted(tr("No open port was found.")))
    total = sum(n for _, n, _ in found)
    rows.append(palette.ring([(_GROUPS[g][1], n) for g, n, _ in found], str(total)))
    for group, ports, owners in found:
        name, color, icon, about = _GROUPS[group]
        rows += [
            ft.Row(spacing=S, controls=[
                palette.badge(icon, color), ft.Text(tr(name), expand=True),
                ft.Text(tr("Ports: {0} · devices: {1}", ports, owners))]),
            muted(tr(about)),
        ]
    return card(*rows)
