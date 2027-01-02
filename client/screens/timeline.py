"""The timeline of the selected house: everything that happened, newest first."""

import struct
import zlib
from datetime import date, timedelta
from decimal import Decimal

import flet as ft

from attachment import Attachment, Kind
from data.loan import LoanChange
from data.repository import RepositoryError
from i18n import tr
from logic.formatting import day, money, month_text, rate
from logic.loan import VARIABLE
from logic.timeline import KINDS, Entry, build_timeline, of_kind
from screens.common import S, card, empty_state, heading, muted, title

ICONS = {
    "works": ft.Icons.HANDYMAN_OUTLINED,
    "payments": ft.Icons.PAYMENTS_OUTLINED,
    "condo": ft.Icons.APARTMENT_OUTLINED,
    "tenants": ft.Icons.PEOPLE_OUTLINE,
    "repairs": ft.Icons.PLUMBING_OUTLINED,
    "photos": ft.Icons.PHOTO_LIBRARY_OUTLINED,
}
MAX_PICTURES = 4


def _png(rgb: tuple[int, int, int], width: int = 96, height: int = 72) -> bytes:
    """A plain picture, so the demo has photos without shipping any."""
    def chunk(name: bytes, data: bytes) -> bytes:
        return (struct.pack(">I", len(data)) + name + data
                + struct.pack(">I", zlib.crc32(name + data)))

    rows = (b"\x00" + bytes(rgb) * width) * height
    return (b"\x89PNG\r\n\x1a\n"
            + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(rows)) + chunk(b"IEND", b""))


def seed_timeline(repo, house_id) -> None:
    """A loan change and before/after photos for the demo."""
    repo.add_loan_change(house_id, LoanChange(
        None, date.today() - timedelta(days=95), VARIABLE, Decimal("2.150"), Decimal("0.900"),
        Decimal("99100.00"), 339, Decimal("3.650")))
    newest, oldest = repo.tenants(house_id)[0], repo.tenants(house_id)[-1]
    for tenant, phase, colour in (
        (oldest, "before", (176, 190, 197)), (oldest, "after", (161, 136, 127)),
        (newest, "before", (128, 203, 196)),
    ):
        repo.add_tenant_file(house_id, tenant.id, phase, Attachment(
            f"living-room-{phase}.png", 200, Kind.IMAGE, data=_png(colour)))


def load(app) -> list[Entry]:
    repo, house_id = app.repo, app.house.id
    return build_timeline(
        today=date.today(),
        expenses=repo.list_expenses(house_id),
        payments=repo.property(house_id).payments,
        loan_changes=repo.loan_changes(house_id),
        condo_works=repo.condo_works(house_id),
        tenants=repo.tenants(house_id),
        events=repo.tenant_events(house_id),
        files=repo.tenant_files(house_id),
    )


def headline(entry: Entry) -> str:
    if entry.what == "loan":
        return tr("Loan conditions changed")
    if entry.what == "photos":
        text = "Photos before renting" if entry.phase == "before" else "Photos after renting"
        return tr(text)
    if entry.what == "moved_in":
        return tr("{0} moved in", entry.subject)
    if entry.what == "moved_out":
        return tr("{0} moved out", entry.subject)
    if entry.what == "rent":
        return tr("Rent from {0}", entry.subject)
    return entry.subject or tr("Payment for the house")


def when(entry: Entry) -> str:
    if entry.day_known:
        return day(entry.on)
    if entry.month_known:
        return month_text(entry.on)
    return str(entry.on.year)


def about(entry: Entry) -> str:
    parts = [when(entry)]
    if entry.what == "loan":
        parts.append(tr("Rate {0} to {1}", rate(entry.old_rate), rate(entry.new_rate)))
    elif entry.what == "photos":
        parts += [entry.subject, tr("{0} files", len(entry.files))]
    elif entry.what == "condo":
        parts.append(tr("Your share"))
    elif entry.detail:
        parts.append(entry.detail)
    if entry.planned:
        parts.append(tr("Planned"))
    if entry.open_repair:
        parts.append(tr("Not fixed yet"))
    return " · ".join(parts)


def _open(app, entry: Entry) -> None:
    """Go to the screen where the record is kept."""
    if entry.what == "expense":
        app.go(2)
        return
    if entry.what == "payment":
        app.property_section = "house"
    elif entry.what == "loan":
        app.property_section = "loan"
    elif entry.what == "condo":
        app.property_section = "outlook"
    else:
        app.property_section, app.rent_part = "value", "tenants"
        app.tenant_open = entry.tenant_id
    app.go(3)


def _pictures(app, entry: Entry) -> list[ft.Control]:
    tiles: list[ft.Control] = []
    for item in [f for f in entry.files if not f.name.lower().endswith(".pdf")][:MAX_PICTURES]:
        try:
            data = app.repo.tenant_file_data(app.house.id, item)
        except RepositoryError:
            data = None
        if data:
            tiles.append(ft.Image(src=data, width=96, height=72, fit=ft.BoxFit.COVER,
                                  border_radius=8))
    return [ft.Row(wrap=True, spacing=S, controls=tiles)] if tiles else []


def _entry_card(app, entry: Entry) -> ft.Control:
    row: list[ft.Control] = [
        ft.Icon(ICONS[entry.kind], size=28),
        ft.Column(expand=True, tight=True, spacing=2, controls=[
            ft.Text(headline(entry), weight=ft.FontWeight.W_600), muted(about(entry))]),
    ]
    if entry.amount is not None:
        row.append(ft.Text(money(entry.amount), weight=ft.FontWeight.W_500))
    pictures = _pictures(app, entry) if entry.what == "photos" else []
    return card(ft.Row(spacing=12, controls=row), *pictures,
                on_click=lambda e: _open(app, entry))


def timeline_view(app) -> list[ft.Control]:
    entries = load(app)
    chosen = getattr(app, "timeline_kind", "")

    def pick(kind):
        def go(e):
            app.timeline_kind = kind
            app.render()
        return go

    chips = [ft.Chip(label=ft.Text(tr(label)), selected=key == chosen, on_select=pick(key))
             for key, label in {"": "All", **KINDS}.items()]
    body: list[ft.Control] = [title(tr("House timeline")),
                              ft.Row(wrap=True, spacing=S, controls=chips)]
    shown = of_kind(entries, chosen)
    if not shown:
        body.append(empty_state(ft.Icons.TIMELINE, tr("Nothing here yet.")))
    year = None
    for entry in shown:
        if entry.on.year != year:
            year = entry.on.year
            body.append(heading(str(year)))
        body.append(_entry_card(app, entry))
    return body
