"""Similar homes: on sale, to rent, the ones the owner kept, and all of them on a map."""

import asyncio
from dataclasses import replace
from datetime import date, datetime
from decimal import Decimal

import flet as ft

from data.models import Comparable
from data.repository import RepositoryError
from i18n import tr
from logic.formatting import date_text, date_time_text, figure, money, parse_amount
from logic.geo import project, tiles, view
from logic.paste import Pasted, bookmarklet, read_listing
from logic.listings import (
    RENT, SALE, filtered, from_row, median, portal_links, rooms_of, safe_url,
)
from screens.common import (
    DECIMAL_KEYBOARD, M, S, TOUCH, card, grid, heading, muted, pair, secondary_button, title,
)
from screens.house_map import HEIGHT, marker, places

SECTIONS = (("sale", "For sale"), ("rent", "For rent"), ("saved", "Saved"), ("map", "Map"))
MAX_MARKERS = 25
_PROBLEMS = {
    "not_configured": "Automatic search needs the Bastion Gmail mailbox or an Idealista "
                      "key in the .env file of the computer.",
    "no_place": "Add the postal code of the house to search around it.",
    "quota": "This month's Idealista searches are used up. Use the search links below.",
}


def _results(app, operation: str, force: bool = False) -> dict | None:
    """The answer for one operation, or None while it is being fetched."""
    house_id = app.house.id
    kept = app.__dict__.setdefault("similar_data", {})
    key = (house_id, operation)
    if force:
        kept.pop(key, None)

    def ask() -> dict:
        try:
            return app.repo.similar(house_id, operation, force)
        except RepositoryError as error:
            return {"status": "error", "message": str(error), "listings": []}

    run = getattr(app.page, "run_task", None)
    if key not in kept:
        if getattr(app.repo, "instant_listings", False) or run is None:
            kept[key] = ask()
        else:
            kept[key] = None

            async def fetch() -> None:
                # In a thread: the portal can be slow and the screen must stay alive.
                kept[key] = await asyncio.to_thread(ask)
                app.render()

            run(fetch)
    return kept[key]


def _price(value: Decimal, operation: str) -> str:
    return tr("{0} a month", money(value)) if operation == RENT else money(value)


def _keep(app, listing):
    def go(e):
        house_id = app.house.id

        def action():
            code = app.repo.property(house_id).profile.postal_code
            app.repo.add_comparable(house_id, Comparable(
                None, listing.title[:120], listing.price, listing.area_m2, False,
                date.today(), listing.url, code))
            app.render()
            app.notify(tr("Saved."))

        app.attempt(action)
    return go


def _listing_card(app, listing, operation: str, saved_links: set,
                  mine: list) -> ft.Control:
    facts = " · ".join(filter(None, [
        f"{figure(listing.area_m2)} m²" if listing.area_m2 else "",
        f"T{listing.rooms}" if listing.rooms else "",
        listing.source,
        tr("{0} per m²", money(listing.per_m2)) if listing.per_m2 else "",
    ]))
    buttons: list[ft.Control] = []
    if listing.url:
        buttons.append(ft.TextButton(
            tr("Open listing"), icon=ft.Icons.OPEN_IN_NEW, height=TOUCH, url=listing.url))
    # Only sales become comparables: a rent would spoil the value of the house.
    if operation == SALE and listing.area_m2 and not (listing.url and listing.url in saved_links):
        buttons.append(ft.TextButton(
            tr("Keep"), icon=ft.Icons.BOOKMARK_ADD_OUTLINED, height=TOUCH,
            on_click=_keep(app, listing)))
    return card(
        ft.Text(listing.title, weight=ft.FontWeight.W_600),
        ft.Text(_price(listing.price, operation), size=22, weight=ft.FontWeight.W_700),
        *([ft.Text(tr("{0}% like yours", listing.match), color=ft.Colors.PRIMARY,
                   weight=ft.FontWeight.W_600)] if listing.match is not None else []),
        muted(facts),
        *([muted(_against(asked, mine[0][1]))]
          if mine and (asked := listing.price if operation == RENT else listing.per_m2)
          else []),
        ft.Row(wrap=True, controls=buttons),
    )


def _use_median(app, value: Decimal, count: int):
    def go(e):
        def action():
            house_id = app.house.id
            source = tr("Idealista asking prices, {0} listings, {1}", count,
                        date_text(date.today()))
            app.repo.save_factors(house_id, replace(
                app.repo.factors(house_id), median_price_m2=value, median_source=source[:200]))
            app.render()
            app.notify(tr("Saved."))

        app.attempt(action)
    return go


def _links_card(app, operation: str, profile) -> ft.Control:
    place = " ".join(filter(None, [profile.postal_code, profile.city or profile.municipality]))
    links = portal_links(operation, profile.property_type, profile.typology, place)
    rows: list[ft.Control] = [heading(tr("Search on the portals"))]
    if not links:
        rows.append(muted(tr("Add the postal code or city of the house first.")))
        return card(*rows)
    rows += [
        muted(tr("These open a search already filled in. Keep a listing you like in Saved.")),
        ft.Row(wrap=True, spacing=S, controls=[
            ft.OutlinedButton(label, height=TOUCH, url=url) for label, url in links
        ]),
    ]
    return card(*rows)


def _against(value: Decimal, mine: Decimal) -> str:
    """How a figure of the listings stands next to the owner's, in words."""
    change = round((value - mine) / mine * 100)
    if not change:
        return tr("The same as yours")
    return (tr("{0}% above yours", change) if change > 0
            else tr("{0}% below yours", -change))


def _mine(app, found, operation: str) -> list[tuple[str, Decimal]]:
    """The owner's own figures that the listings can be compared with."""
    house_id = app.house.id
    if operation == RENT:
        rental = app.repo.invest(house_id)
        return [(tr("Your rent"), rental.rent)] if rental and rental.rent else []
    area, paid = found.finance.area_m2, found.finance.purchase_price
    if not area:
        return []
    value = found.valuation(app.repo.summary(house_id).house.spent.total).value
    return [(label, (figure / area).quantize(Decimal("0.01")))
            for label, figure in ((tr("Your estimate per m²"), value),
                                  (tr("What you paid per m²"), paid)) if figure]


def _compare_card(app, found, operation: str, middle: Decimal | None) -> ft.Control:
    rows: list[ft.Control] = [heading(tr("Compared with your home"))]
    mine = _mine(app, found, operation)
    if not mine:
        rows.append(muted(tr("Add your rent in Renting to compare." if operation == RENT
                             else "Add the area and the price of your home to compare.")))
    elif not middle:
        rows.append(muted(tr("No listing matches. Change the filters.")))
    else:
        rows.append(pair(tr("Middle price" if operation == RENT else "Middle price per m²"),
                         money(middle)))
        for label, own in mine:
            rows += [pair(label, money(own)),
                     ft.Text(tr("Listings are {0}", _against(middle, own).lower()),
                             weight=ft.FontWeight.W_600)]
    return card(*rows)


def _reference(app) -> dict | None:
    """INE's figure for the municipality, or None while it is being fetched."""
    house_id = app.house.id
    kept = app.__dict__.setdefault("similar_reference", {})

    def ask() -> dict:
        try:
            return app.repo.price_reference(house_id)
        except RepositoryError:
            return {"status": "unavailable"}

    run = getattr(app.page, "run_task", None)
    if house_id not in kept:
        if getattr(app.repo, "instant_listings", False) or run is None:
            kept[house_id] = ask()
        else:
            kept[house_id] = None

            async def fetch() -> None:
                kept[house_id] = await asyncio.to_thread(ask)
                app.render()

            run(fetch)
    return kept[house_id]


def _reference_card(app, found) -> ft.Control:
    rows: list[ft.Control] = [heading(tr("Median sale price in your municipality"))]
    answer = _reference(app)
    if answer is None:
        return card(*rows, ft.ProgressBar())
    status = answer["status"]
    if status not in ("ok", "demo"):
        rows.append(muted(tr({
            "no_place": "Add the municipality or city of the house first.",
            "not_found": "INE publishes no figure for this municipality.",
        }.get(status, "INE is not answering right now."))))
        if status == "unavailable":
            def again(e):
                app.similar_reference.pop(app.house.id, None)
                app.render()

            rows.append(secondary_button(tr("Try again"), again, ft.Icons.REFRESH))
        return card(*rows)
    value = Decimal(str(answer["value"]))
    rows.append(pair(tr("{0} per m²", answer["municipality"]), money(value)))
    if status == "demo":
        rows.append(muted(tr("Invented example for the demo.")))
        return card(*rows)
    rows.append(muted(tr("INE, homes actually sold, {0} (CC BY 4.0).", answer["period"])))
    if found.finance.area_m2:
        rows.append(pair(tr("For your area"), money(value * found.finance.area_m2)))

    def use(e):
        def action():
            house_id = app.house.id
            source = f"INE, {answer['municipality']}, {answer['period']}"
            app.repo.save_factors(house_id, replace(
                app.repo.factors(house_id), median_price_m2=value, median_source=source[:200]))
            app.render()
            app.notify(tr("Saved."))

        app.attempt(action)

    rows.append(secondary_button(
        tr("Use this price per m² in the estimate"), use, ft.Icons.TUNE))
    return card(*rows)


def _alerts_card(mailbox: str, empty: bool) -> ft.Control:
    rows: list[ft.Control] = [heading(tr("E-mail alerts of the portals"))]
    if empty:
        rows.append(ft.Text(tr("No alert has arrived yet.")))
    rows.append(muted(tr("On each portal, save a search like your home and have the alerts "
                         "e-mailed to {0}.", mailbox)))
    return card(*rows)


def _search_section(app, operation: str) -> list[ft.Control]:
    found = app.repo.property(app.house.id)
    profile = found.profile
    links = _links_card(app, operation, profile)
    answer = _results(app, operation)
    if answer is None:
        return [ft.ProgressBar(), muted(tr("Searching for similar homes…")), links]

    status = answer["status"]
    if status == "error":
        return [card(ft.Text(answer["message"]), secondary_button(
            tr("Try again"), lambda e: (_results(app, operation, True), app.render()),
            ft.Icons.REFRESH)), links]
    if status in _PROBLEMS:
        reference = [_reference_card(app, found)] if operation == SALE else []
        return [card(ft.Text(tr(_PROBLEMS[status]))), *reference, links]

    listings = [from_row(r) for r in answer["listings"]]
    mine = rooms_of(profile.typology)
    same = getattr(app, "similar_same_rooms", False)
    low, high = getattr(app, "similar_range", {}).get(operation, (None, None))
    shown = filtered(listings, mine if same else None, low, high)

    def toggle(e):
        app.similar_same_rooms = e.control.value
        app.render()

    low_field = ft.TextField(label=tr("Price from"), value=str(low or ""), expand=True,
                             keyboard_type=DECIMAL_KEYBOARD)
    high_field = ft.TextField(label=tr("Price to"), value=str(high or ""), expand=True,
                              keyboard_type=DECIMAL_KEYBOARD)

    def apply(e):
        values = [parse_amount((f.value or "").strip()) if (f.value or "").strip() else None
                  for f in (low_field, high_field)]
        app.__dict__.setdefault("similar_range", {})[operation] = tuple(values)
        app.render()

    low_field.on_submit = high_field.on_submit = apply
    summary: list[ft.Control] = [heading(tr("Around your home"))]
    if status == "demo":
        summary.append(ft.Text(tr("Invented examples for the demo, not real listings."),
                               color=ft.Colors.ERROR, weight=ft.FontWeight.W_600))
    else:
        when = date_time_text(datetime.fromisoformat(answer["fetched"]).astimezone())
        if "alerts" in answer.get("sources", []):
            summary.append(muted(tr("From the e-mail alerts of the portals, the most alike "
                                    "first. Updated {0}.", when)))
        if "idealista" in answer.get("sources", []):
            summary.append(muted(tr("From Idealista, within 2 km, similar area. Updated {0}. "
                                    "Searches used this month: {1} of {2}.",
                                    when, answer["used"], answer["limit"])))
        if answer.get("problem"):
            summary.append(ft.Text(tr(answer["problem"]), color=ft.Colors.ERROR))
    middle = median(x.price for x in shown)
    per_m2 = median(x.per_m2 for x in shown)
    summary.append(pair(tr("Listings shown"), f"{len(shown)} / {len(listings)}"))
    if middle:
        summary.append(pair(tr("Middle price"), _price(middle, operation)))
    if per_m2:
        summary.append(pair(tr("Middle price per m²"), money(per_m2)))
    if mine is not None:
        summary.append(ft.Switch(label=tr("Only T{0}, like yours", mine), value=same,
                                 on_change=toggle))
    summary += [
        ft.Row(spacing=S, controls=[low_field, high_field]),
        secondary_button(tr("Filter"), apply, ft.Icons.FILTER_LIST),
    ]
    if operation == SALE and per_m2 and status == "ok":
        count = sum(1 for x in shown if x.per_m2)
        summary += [
            muted(tr("Asking prices are usually above what homes sell for.")),
            secondary_button(tr("Use this price per m² in the estimate"),
                             _use_median(app, per_m2, count), ft.Icons.TUNE),
        ]
    if status == "ok":
        summary.append(ft.TextButton(
            tr("Search again"), icon=ft.Icons.REFRESH, height=TOUCH,
            on_click=lambda e: (_results(app, operation, True), app.render())))

    extra = [_reference_card(app, found)] if operation == SALE else []
    if status == "ok" and answer.get("mailbox"):
        extra.append(_alerts_card(answer["mailbox"], not listings))
    saved_links = {c.link for c in found.comparables if c.link}
    mine_figures = _mine(app, found, operation)
    rows: list[ft.Control] = [grid([
        card(*summary),
        _compare_card(app, found, operation, middle if operation == RENT else per_m2),
        *extra,
    ])]
    if shown:
        rows.append(grid([_listing_card(app, x, operation, saved_links, mine_figures) for x in shown]))
    else:
        rows.append(muted(tr("No listing matches. Change the filters.")))
    return [*rows, links]


def _paste_card(app) -> ft.Control:
    text = ft.TextField(label=tr("Paste the text or the link of a listing"), multiline=True,
                        min_lines=3, max_lines=6)

    def read(e):
        found = read_listing(text.value or "")
        if found.price is None and not found.url:
            text.error = tr("No price or link found. Copy the whole page of the listing.")
            app.page.update()
            return
        app.similar_draft = found
        app.render()

    draft = getattr(app, "similar_draft", None)
    rows: list[ft.Control] = [
        heading(tr("Paste a listing from any site")), text,
        secondary_button(tr("Read the listing"), read, ft.Icons.CONTENT_PASTE),
    ]
    if draft:
        rows.append(muted(tr("Check the figures below and save.")))
        if draft.looks_like_rent:
            rows.append(ft.Text(tr("This looks like a monthly rent. Saved listings are for "
                                   "homes on sale."), color=ft.Colors.ERROR))
    return card(*rows)


def _button_card(app) -> ft.Control:
    def copy(e):
        async def run() -> None:
            await ft.Clipboard().set(bookmarklet())
            app.notify(tr("Copied."))

        app.page.run_task(run)

    return card(
        heading(tr("A button in your browser")),
        muted(tr("Create a bookmark and put this code as its address. On a listing, open the "
                 "bookmark: it copies the page. Then paste it here.")),
        ft.TextField(value=bookmarklet(), read_only=True, multiline=True, max_lines=3,
                     text_size=11),
        ft.OutlinedButton(tr("Copy the code"), icon=ft.Icons.COPY, height=TOUCH, on_click=copy),
        muted(tr("On the phone, copy the text of the listing and paste it. A link alone fills only the link.")),
    )


def _add_form(app) -> ft.Control:
    draft = getattr(app, "similar_draft", None) or Pasted()
    link = ft.TextField(label=tr("Link of the listing"), hint_text="https://", value=draft.url)
    name = ft.TextField(label=tr("Short name"), value=draft.title)
    price = ft.TextField(label=tr("Price, €"), keyboard_type=DECIMAL_KEYBOARD,
                         value=f"{draft.price:f}" if draft.price is not None else "")
    area = ft.TextField(label=tr("Area, m²"), keyboard_type=DECIMAL_KEYBOARD,
                        value=f"{draft.area:f}" if draft.area is not None else "")
    code = ft.TextField(label=tr("Postal code, to show it on the map"), hint_text="0000-000",
                        value=draft.postal_code)

    def add(e):
        values = [parse_amount((f.value or "").strip()) for f in (price, area)]
        address = (link.value or "").strip()
        price.error, area.error = (
            None if v is not None and v > 0 else tr("Enter a number.") for v in values)
        link.error = None if not address or safe_url(address) else tr("Start with https://")
        name.error = None if (name.value or "").strip() else tr("Enter a name.")
        if any(f.error for f in (link, name, price, area)):
            app.page.update()
            return

        def action():
            app.repo.add_comparable(app.house.id, Comparable(
                None, name.value.strip()[:120], values[0], values[1], False, date.today(),
                address, (code.value or "").strip()))
            app.similar_draft = None
            app.render()
            app.notify(tr("Saved."))

        app.attempt(action)

    return card(
        heading(tr("Keep a listing by its link")), name, link, price, area, code,
        secondary_button(tr("Keep"), add, ft.Icons.BOOKMARK_ADD_OUTLINED),
    )


def _saved_section(app) -> list[ft.Control]:
    house_id = app.house.id
    kept = app.repo.property(house_id).comparables

    def delete(item):
        def go(e):
            def action():
                app.repo.delete_comparable(house_id, item.id)
                app.render()
            app.attempt(action)
        return go

    cards = []
    for c in kept:
        buttons: list[ft.Control] = []
        if safe_url(c.link):
            buttons.append(ft.TextButton(
                tr("Open listing"), icon=ft.Icons.OPEN_IN_NEW, height=TOUCH, url=c.link))
        buttons.append(ft.IconButton(
            ft.Icons.DELETE_OUTLINE, tooltip=tr("Delete"), width=TOUCH, height=TOUCH,
            on_click=delete(c)))
        cards.append(card(
            ft.Text(c.description, weight=ft.FontWeight.W_600),
            ft.Text(money(c.price), size=22, weight=ft.FontWeight.W_700),
            muted(f"{figure(c.area_m2)} m² · {date_text(c.seen_on)}"),
            ft.Row(wrap=True, controls=buttons),
        ))
    empty = [] if kept else [muted(tr("Nothing kept yet. Keep a listing to compare it."))]
    return [grid([_paste_card(app), _add_form(app), _button_card(app)]), *empty, grid(cards)]


def _map_section(app) -> list[ft.Control]:
    found = app.repo.property(app.house.id)
    points = [(name, position, mine, "") for name, position, mine in places(app, found)]
    answer = _results(app, SALE)
    loading = answer is None
    for row in [] if loading else answer["listings"]:
        x = from_row(row)
        if x.latitude is not None and x.longitude is not None:
            points.append((money(x.price), (x.latitude, x.longitude), False, x.url))
    rows: list[ft.Control] = [heading(tr("Map"))]
    if loading:
        rows.append(ft.ProgressBar())
    if not points:
        rows.append(muted(tr("Add a postal code to the house or to a comparable house.")))
        return [card(*rows)]
    if not loading and answer["status"] == "demo":
        rows.append(ft.Text(tr("Invented examples for the demo, not real listings."),
                            color=ft.Colors.ERROR))
    # The house first: zooming in stays on it.
    points = sorted(points, key=lambda p: not p[2])[:MAX_MARKERS]
    page_width = app.page.width or 360
    width = int(max(240, min(720, page_width - (169 if page_width >= 700 else 72))))
    step = getattr(app, "similar_step", 0)
    zoom, left, top = view([p[1] for p in points], width, HEIGHT, step)
    layers: list[ft.Control] = [
        ft.Image(src=url, left=x, top=y, width=256, height=256)
        for url, x, y in tiles(zoom, left, top, width, HEIGHT)
    ]
    for name, position, mine, url in reversed(points):
        x, y = project(*position, zoom)
        pin = marker(x - left, y - top, name, mine)
        if url:
            pin.url = url
        layers.append(pin)

    def change(delta: int) -> None:
        app.similar_step = max(-6, min(3, step + delta))
        app.render()

    rows += [
        ft.Row(alignment=ft.MainAxisAlignment.CENTER, controls=[ft.Container(
            width=width, height=HEIGHT, border_radius=8,
            clip_behavior=ft.ClipBehavior.HARD_EDGE,
            content=ft.Stack(width=width, height=HEIGHT, controls=layers))]),
        ft.Row(spacing=S, controls=[
            ft.Container(expand=True, content=muted("© OpenStreetMap contributors")),
            ft.IconButton(ft.Icons.REMOVE, tooltip=tr("Zoom out"), width=TOUCH, height=TOUCH,
                          on_click=lambda e: change(-1)),
            ft.IconButton(ft.Icons.ADD, tooltip=tr("Zoom in"), width=TOUCH, height=TOUCH,
                          on_click=lambda e: change(1)),
        ]),
        muted(tr("Red is your home. Touch a price to open its listing.")),
    ]
    return [card(*rows)]


def similar_view(app) -> list[ft.Control]:
    section = getattr(app, "similar_section", "sale")

    def choose(e):
        app.similar_section = next(iter(e.control.selected))
        app.render()

    if section == "saved":
        body = _saved_section(app)
    elif section == "map":
        body = _map_section(app)
    else:
        body = _search_section(app, section)
    return [
        title(tr("Similar houses")),
        ft.SegmentedButton(
            selected=[section], show_selected_icon=False, on_change=choose,
            segments=[ft.Segment(value=k, label=ft.Text(tr(name), size=12))
                      for k, name in SECTIONS],
        ),
        ft.Column(spacing=M, horizontal_alignment=ft.CrossAxisAlignment.STRETCH,
                  controls=body),
    ]
