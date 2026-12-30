"""Links that search for similar houses. Nothing is sent until the user opens one.

Portals are searched through Google (``site:``), so the links do not depend on each
portal's own address format, and their pages are never read by this program.
"""

from decimal import Decimal
from urllib.parse import urlencode

PORTALS = (
    ("Idealista", "idealista.pt"),
    ("RE/MAX", "remax.pt"),
    ("ERA", "era.pt"),
    ("Imovirtual", "imovirtual.com"),
    ("SuperCasa", "supercasa.pt"),
    ("Casa SAPO", "casa.sapo.pt"),
    ("OLX", "olx.pt"),
    ("CustoJusto", "custojusto.pt"),
)
_TYPES = {"apartment": "apartamento", "house": "moradia", "land": "terreno"}
MARGIN = Decimal("0.15")
SIMILAR = Decimal("0.20")


def map_url(place: str) -> str:
    return "https://www.google.com/maps/search/?" + urlencode({"api": 1, "query": place})


def price_range(value: Decimal) -> tuple[Decimal, Decimal]:
    return (value * (1 - MARGIN)).quantize(Decimal(1)), (value * (1 + MARGIN)).quantize(Decimal(1))


def searches(property_type: str, typology: str, place: str) -> list[tuple[str, str]]:
    """(label, address) for the map and each portal. Empty without a place."""
    if not place:
        return []
    what = " ".join(filter(None, [_TYPES.get(property_type, "casa"), typology]))
    found = [("Google Maps", map_url(f"{what} à venda {place}"))]
    for label, domain in PORTALS:
        query = urlencode({"q": f"site:{domain} comprar {what} {place}"})
        found.append((label, f"https://www.google.com/search?{query}"))
    return found


def is_similar(price: Decimal, area: Decimal, value: Decimal | None, own_area: Decimal) -> bool:
    """Price and area both within 20% of this house's."""
    if not value or not own_area:
        return False
    return abs(price - value) <= value * SIMILAR and abs(area - own_area) <= own_area * SIMILAR
