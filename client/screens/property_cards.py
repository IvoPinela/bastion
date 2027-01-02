"""Cards and rows of the property screen, and the overview's purchase widget."""

from datetime import date
from decimal import Decimal
from urllib.parse import urlencode

import flet as ft

from data.models import CONDITIONS, PROPERTY_TYPES
from i18n import tr
from logic.formatting import day, money
from logic.search import map_url, price_range, searches
from screens.common import (
    S, TOUCH, card, heading, muted, pair, secondary_button, status_line,
)
from screens.property_forms import edit_profile


def _or_unknown(value: Decimal | None) -> str:
    return "-" if value is None else money(value)


def certificate_notice(profile) -> ft.Control | None:
    """A warning when the energy certificate has run out or runs out this year or next."""
    until = profile.certificate_until()
    if until is None or until > date.today().year + 1:
        return None
    text = (
        tr("Energy certificate expired in {0}", until) if until < date.today().year
        else tr("Energy certificate expires in {0}", until)
    )
    return status_line(ft.Icons.WARNING_AMBER, text, ft.Colors.ERROR)


def _profile_card(app, profile) -> ft.Control:
    kind = " ".join(
        filter(None, [tr(PROPERTY_TYPES.get(profile.property_type, "")), profile.typology])
    )
    age = profile.age(date.today())
    place = ", ".join(filter(None, [
        profile.address,
        " ".join(filter(None, [profile.postal_code, profile.city])),
    ]))
    energy = profile.energy_class or "-"
    if profile.certificate_until():
        energy += tr(' (valid until {0})', profile.certificate_until())
    rows: list[ft.Control] = [
        heading(tr("About the house")),
        pair(tr("Type"), kind or "-"),
        pair(tr("Year built"), str(profile.build_year or "-")),
        pair(tr("Age"), "-" if age is None else tr("1 year") if age == 1 else tr("{0} years", age)),
        pair(tr("Condition"), tr(CONDITIONS.get(profile.condition, "-"))),
        pair(tr("Energy class"), energy),
        muted(tr("Address")),
        ft.Text(place or "-"),
        pair(tr("Municipality"), profile.municipality or "-"),
        pair(tr("District"), profile.district or "-"),
    ]
    if profile.appraisal_value:
        when = f" ({day(profile.appraisal_date)})" if profile.appraisal_date else ""
        rows.append(pair(tr("Last appraisal"), money(profile.appraisal_value) + when))
    notice = certificate_notice(profile)
    if notice:
        rows.append(notice)
    if place:
        query = urlencode({"query": f"{place}, {profile.municipality}".strip(", ")})
        rows.append(secondary_button(
            tr("Show on map"), None, ft.Icons.MAP_OUTLINED,
            url=f"https://www.openstreetmap.org/search?{query}",
        ))
    rows.append(
        secondary_button(tr("Edit details"), lambda e: edit_profile(app), ft.Icons.EDIT_OUTLINED)
    )
    return card(*rows)


def _removable(app, text: str, detail: str, remove, restore=None, extra=()) -> ft.Control:
    def delete(e):
        def act():
            remove()
            app.render()

            def undo():
                restore()
                app.render()

            app.notify(tr('{0} deleted.', text), undo if restore else None)

        app.attempt(act)

    return ft.Row(
        controls=[
            ft.Column(expand=True, spacing=0, controls=[ft.Text(text), muted(detail)]),
            *extra,
            ft.IconButton(
                ft.Icons.DELETE_OUTLINE, tooltip=tr('Delete {0}', text), width=TOUCH, height=TOUCH,
                on_click=delete,
            ),
        ]
    )


def _paid_bar(price: Decimal, paid: Decimal) -> list[ft.Control]:
    if not price:
        return []
    return [ft.ProgressBar(value=float(min(paid / price, 1)), bar_height=8, border_radius=4)]


def _comparable_links(c) -> list[ft.Control]:
    buttons = []
    if c.location:
        buttons.append(ft.IconButton(
            ft.Icons.MAP_OUTLINED, tooltip=tr('Show {0} on map', c.description),
            width=TOUCH, height=TOUCH, url=map_url(c.location),
        ))
    if c.link.startswith("https://"):
        buttons.append(ft.IconButton(
            ft.Icons.OPEN_IN_NEW, tooltip=tr('Open {0}', c.description),
            width=TOUCH, height=TOUCH, url=c.link,
        ))
    return buttons


def _search_card(profile, value: Decimal | None) -> ft.Control:
    place = profile.municipality or profile.city
    links = searches(profile.property_type, profile.typology, place)
    rows: list[ft.Control] = [heading(tr("Similar houses for sale"))]
    if value:
        low, high = price_range(value)
        rows.append(pair(tr("Price range to look for"), f"{money(low)} - {money(high)}"))
    if not links:
        rows.append(muted(tr("Add the town or municipality in the house details first.")))
    else:
        rows.append(muted(tr("Opens a search in your browser. Add the ones you find above.")))
        rows.append(ft.Row(
            wrap=True, spacing=S, run_spacing=S,
            controls=[secondary_button(label, None, url=url) for label, url in links],
        ))
    return card(*rows)


def purchase_card(app, works: Decimal) -> ft.Control:
    """The overview's widget: paid, still to pay, value and profit."""
    found = app.repo.property(app.house.id)
    result = found.valuation(works)
    price = found.finance.purchase_price
    return card(
        heading(tr("Purchase and value")),
        *_paid_bar(price, result.paid),
        pair(tr("Paid"), money(result.paid)),
        pair(tr("Still to pay"), money(result.remaining) if price else tr("Set the price")),
        pair(tr("Estimated value"), _or_unknown(result.value)),
        pair(tr("Estimated profit"), _or_unknown(result.profit)),
        pair(tr("Fixed costs per month"), money(found.monthly_costs())),
        *filter(None, [certificate_notice(found.profile)]),
        secondary_button(tr("See property"), lambda e: app.go(3), ft.Icons.REAL_ESTATE_AGENT_OUTLINED),
    )
