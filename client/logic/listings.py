"""Similar homes: what a search result is, filters, medians and portal links. Pure."""

import re
from dataclasses import dataclass, fields
from decimal import ROUND_HALF_UP, Decimal
from urllib.parse import urlencode

from logic.search import PORTALS, searches

SALE, RENT = "sale", "rent"


@dataclass(frozen=True)
class Listing:
    id: str
    title: str
    price: Decimal
    area_m2: Decimal
    rooms: int
    url: str = ""
    latitude: float | None = None
    longitude: float | None = None
    match: int | None = None
    source: str = ""

    @property
    def per_m2(self) -> Decimal | None:
        if not self.area_m2 or not self.price:
            return None
        return (self.price / self.area_m2).quantize(Decimal("0.01"), ROUND_HALF_UP)


def from_row(row: dict) -> Listing:
    known = {f.name for f in fields(Listing)}
    values = {k: v for k, v in row.items() if k in known}
    values["price"] = Decimal(str(values.get("price") or 0))
    values["area_m2"] = Decimal(str(values.get("area_m2") or 0))
    if not safe_url(values.get("url", "")):
        values["url"] = ""
    return Listing(**values)


def safe_url(url: str) -> bool:
    return str(url).lower().startswith(("https://", "http://"))


def rooms_of(typology: str) -> int | None:
    """Bedrooms of a Portuguese typology: "T3" or "T3+1" is 3."""
    found = re.match(r"\s*[TV](\d+)", typology or "", re.IGNORECASE)
    return int(found.group(1)) if found else None


def filtered(listings, rooms=None, low=None, high=None) -> list[Listing]:
    return [
        x for x in listings
        if (rooms is None or x.rooms == rooms)
        and (low is None or x.price >= low) and (high is None or x.price <= high)
    ]


def median(values) -> Decimal | None:
    ordered = sorted(v for v in values if v)
    if not ordered:
        return None
    middle = len(ordered) // 2
    pair = ordered[middle - 1:middle + 1] if len(ordered) % 2 == 0 else [ordered[middle]]
    return (sum(pair) / len(pair)).quantize(Decimal("0.01"), ROUND_HALF_UP)


def portal_links(operation: str, property_type: str, typology: str, place: str):
    """(label, address) of ready searches, for the portals that give no automatic access."""
    if operation == SALE:
        return searches(property_type, typology, place)
    if not place:
        return []
    kind = {"apartment": "apartamento", "house": "moradia"}.get(property_type, "casa")
    what = " ".join(filter(None, [kind, typology]))
    return [
        (label, "https://www.google.com/search?" + urlencode(
            {"q": f"site:{domain} arrendar {what} {place}"}))
        for label, domain in PORTALS
    ]
