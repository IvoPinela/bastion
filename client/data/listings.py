"""Similar homes on sale or to rent, for both repositories."""

from uuid import UUID

# Invented homes for the demo: name, sale price, monthly rent, m², rooms, offset.
_DEMO = (
    ("Example flat A", 198000, 950, 92, 3, (0.004, 0.003)),
    ("Example flat B", 215000, 1050, 104, 3, (-0.003, 0.006)),
    ("Example flat C", 176000, 850, 81, 2, (0.006, -0.005)),
    ("Example flat D", 232000, 1150, 110, 3, (-0.005, -0.004)),
)


class ListingsMemory:
    instant_listings = True
    """Nothing to wait for."""

    def similar(self, house_id: UUID, operation: str, force: bool = False) -> dict:
        code = self.property(house_id).profile.postal_code
        place = self.places.get(code)
        rows = [
            {
                "id": f"demo-{operation}-{i}", "title": name,
                "price": sale if operation == "sale" else rent, "area_m2": area, "rooms": rooms,
                "match": (100, 90, 60, 45)[i], "source": "Example portal",
                "latitude": place[0] + dy if place else None,
                "longitude": place[1] + dx if place else None,
            }
            for i, (name, sale, rent, area, rooms, (dy, dx)) in enumerate(_DEMO)
        ]
        return {"status": "demo", "listings": rows, "fetched": "", "used": 0, "limit": 0,
                "sources": [], "mailbox": ""}

    def price_reference(self, house_id: UUID) -> dict:
        profile = self.property(house_id).profile
        return {"status": "demo", "value": 2150, "period": "",
                "municipality": profile.municipality or profile.city}


class ListingsHttp:
    def similar(self, house_id: UUID, operation: str, force: bool = False) -> dict:
        # Not kept here: the backend caches and counts the requests.
        return self._send(
            "GET", f"/houses/{house_id}/similar/{operation}",
            params={"force": str(force).lower()}, timeout=60,
        ).json()

    def price_reference(self, house_id: UUID) -> dict:
        return self._send("GET", f"/houses/{house_id}/similar/reference", timeout=40).json()
