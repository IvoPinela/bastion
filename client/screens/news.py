"""Euribor today and headlines about renting and Euribor, refreshed on their own."""

import asyncio

import flet as ft

from data.news import KEYS, Store
from i18n import tr
from logic import news
from logic.formatting import date_text, date_time_text, month_text, number
from screens.common import card, heading, muted, pair

_SHOWN = 6
_PICTURED = 4
TICK = 60
"""Seconds between looks for old data while the screen is open."""
_MAX_PICTURES = 60
_pictures: dict[str, bytes | None] = {}
_store: Store | None = None


def _kept() -> Store:
    global _store
    if _store is None:
        _store = Store()
    return _store


def latest_euribor() -> dict[int, tuple]:
    """{3: (month "YYYY-MM", Decimal percent), 6: ..., 12: ...} of what was last
    fetched, without touching the network. A missing term is left out."""
    store = _kept()
    return {m: store.value(f"euribor{m}")[-1] for m in (3, 6, 12) if store.value(f"euribor{m}")}


def euribor_history(months: int) -> list[tuple]:
    """Monthly averages of one term (3, 6 or 12), oldest first; may be empty."""
    return list(_kept().value(f"euribor{months}"))


async def load_euribor() -> dict[int, tuple]:
    """Fetch what is old, off the screen's thread, then ``latest_euribor``."""
    store = _kept()
    for key in ("euribor3", "euribor6", "euribor12"):
        if store.stale(key):
            await asyncio.to_thread(store.refresh, key)
    return latest_euribor()


def _status(store: Store, keys: tuple, strict: bool = True) -> list[ft.Control]:
    """``strict``: one failed source is worth saying; otherwise only all of them."""
    failed = (any if strict else all)(k in store.failed for k in keys)
    dates = [store.fetched(k) for k in keys if store.fetched(k)]
    shown = date_time_text((min if strict else max)(dates)) if dates else ""
    if failed and dates:
        return [muted(tr("Could not update. Showing what was fetched on {0}.", shown))]
    if failed:
        return [muted(tr("Could not update. Nothing fetched yet."))]
    if dates:
        return [muted(tr("Updated on {0}.", shown))]
    return [muted(tr("Fetching..."))]


def _euribor_card(store: Store) -> list[ft.Control]:
    keys = ("euribor3", "euribor6", "euribor12")
    rows: list[ft.Control] = [heading(tr("Euribor now"))]
    for months, (month, rate) in latest_euribor().items():
        history = euribor_history(months)
        change = number(rate - history[-2][1], 3, signed=True) if len(history) > 1 else ""
        rows.append(pair(tr("Euribor {0} months", months), f"{number(rate, 3)}%  {change}".strip()))
    recent = {m: dict(euribor_history(m)) for m in (3, 6, 12)}
    months_shown = sorted(set().union(*recent.values()))[-6:]
    if months_shown:
        rows.append(muted(tr("Last months: 3, 6 and 12 month Euribor.")))
        rows += [
            pair(month_text(month), " · ".join(
                f"{number(recent[m][month])}%" if month in recent[m] else "-" for m in (3, 6, 12)))
            for month in reversed(months_shown)
        ]
    rows.append(muted(tr("Monthly averages published by the European Central Bank. "
                         "Your bank uses the average of the month before each review.")))
    return rows + _status(store, keys)


def _chosen(store: Store, topic: str, keys: tuple) -> list:
    """The newest of a topic, leaving room for some that come with a picture."""
    found = news.newest([
        h for key in keys for h in store.value(key)
        if key not in news.PUBLISHERS or news.TOPICS[topic].search(h.title)
    ])
    pictured = [h for h in found if h.image][:_PICTURED]
    others = [h for h in found if h not in pictured][:_SHOWN - len(pictured)]
    return [h for h in found if h in pictured or h in others]


def _item(one) -> ft.Control:
    """The whole row is the link."""
    when = f" · {date_text(one.day)}" if one.day else ""
    words = ft.Column(expand=True, spacing=2, tight=True, controls=[
        ft.Text(one.title, max_lines=3, overflow=ft.TextOverflow.ELLIPSIS,
                color=ft.Colors.PRIMARY),
        muted(f"{one.source}{when}"),
    ])
    data = _pictures.get(one.image)
    picture = [ft.Image(src=data, width=88, height=66, fit=ft.BoxFit.COVER,
                        border_radius=8, error_content=ft.Container())] if data else []
    return ft.Container(
        content=ft.Row([*picture, words], spacing=12,
                       vertical_alignment=ft.CrossAxisAlignment.START),
        url=one.link, ink=True, border_radius=8, padding=6, tooltip=one.link[:80],
    )


def _headlines_card(store: Store, title: str, topic: str, keys: tuple) -> list[ft.Control]:
    rows: list[ft.Control] = [heading(title)]
    found = _chosen(store, topic, keys)
    rows += [_item(one) for one in found]
    if not found and any(store.fetched(k) for k in keys):
        rows.append(muted(tr("No headlines right now.")))
    return rows + _status(store, keys, strict=False)


_RENT = ("official", "rent", *news.PUBLISHERS)
_EURIBOR_KEYS = ("euribor_news", *news.PUBLISHERS)


def _missing_pictures(store: Store) -> list[str]:
    shown = _chosen(store, "rent", _RENT) + _chosen(store, "euribor", _EURIBOR_KEYS)
    return [h.image for h in shown if h.image and h.image not in _pictures]


def _fetch_picture(url: str) -> None:
    try:
        data = news.fetch_image(url)
    except Exception:  # any trouble outside: the item goes without a picture
        data = None
    while len(_pictures) >= _MAX_PICTURES:
        _pictures.pop(next(iter(_pictures)))
    _pictures[url] = data


def _place(app) -> tuple:
    return tuple(getattr(app, name, None)
                 for name in ("hub", "tab", "property_section", "form_screen", "house"))


def news_cards(app) -> list[ft.Control]:
    """Three cards: Euribor, renting law and Euribor news. They fill themselves in
    the background and stay up to date until the screen is left."""
    store = _kept()

    def contents() -> list[list[ft.Control]]:
        return [
            _euribor_card(store),
            _headlines_card(store, tr("Renting and housing law"), "rent", _RENT)
            + [muted(tr("Headlines can be wrong or old. Confirm a law in the official "
                        "gazette."))],
            _headlines_card(store, tr("Euribor news"), "euribor", _EURIBOR_KEYS),
        ]

    columns = [ft.Column(rows, tight=True, spacing=8) for rows in contents()]
    place = _place(app)
    page = app.page
    mine = app.news_run = getattr(app, "news_run", 0) + 1

    def redraw() -> bool:
        for column, rows in zip(columns, contents()):
            column.controls = rows
            try:
                column.update()
            except RuntimeError:  # the screen was left
                return False
        return True

    async def keep_fresh() -> None:
        root = None
        while True:
            changed = False
            for key in KEYS:
                if store.stale(key):
                    await asyncio.to_thread(store.refresh, key)
                    changed = True
            if changed and not redraw():
                return
            for url in _missing_pictures(store):
                await asyncio.to_thread(_fetch_picture, url)
                changed = True
            if changed and not redraw():
                return
            await asyncio.sleep(TICK)
            # Stop once another screen is shown, or this one was drawn again.
            if app.news_run != mine or _place(app) != place:
                return
            now = list(getattr(page, "controls", None) or ())
            if root is None:
                root = now
            elif len(now) != len(root) or any(a is not b for a, b in zip(now, root)):
                return  # for example, signed out

    run = getattr(page, "run_task", None)
    if run:
        run(keep_fresh)
    return [card(column) for column in columns]
