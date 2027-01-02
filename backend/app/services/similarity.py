"""How alike an advertised home and the owner's are, from 0 to 100."""

import re
import unicodedata

_TYPOLOGY, _AREA, _PLACE = 40, 35, 25


def plain(text: str) -> str:
    """Lower case and without accents, to compare place names."""
    split = unicodedata.normalize("NFKD", str(text).lower())
    return "".join(c for c in split if not unicodedata.combining(c))


def rooms_of(typology: str) -> int | None:
    found = re.match(r"\s*[TV](\d{1,2})", typology or "", re.IGNORECASE)
    return int(found.group(1)) if found else None


def score(
    row: dict, *, rooms: int | None, area: float, places: list[str], nearby: bool = False,
) -> int | None:
    """Only what is known about the owner's home counts. None when nothing is."""
    total = got = 0.0
    if rooms is not None:
        total += _TYPOLOGY
        # 0 rooms may be a T0 or simply not said.
        if row.get("rooms") == rooms:
            got += _TYPOLOGY
        elif row.get("rooms") and abs(row["rooms"] - rooms) == 1:
            got += _TYPOLOGY * 0.4
    if area:
        total += _AREA
        size = float(row.get("area_m2") or 0)
        if size:
            gap = abs(size - area) / area
            got += _AREA * (1 if gap <= 0.1 else 0.6 if gap <= 0.25 else 0.25 if gap <= 0.5 else 0)
    wanted = [plain(p).strip() for p in places if p and p.strip()]
    if nearby or wanted:
        total += _PLACE
        where = plain(f"{row.get('title', '')} {row.get('text', '')}")
        if nearby or any(re.search(rf"(?<!\w){re.escape(p)}(?!\w)", where) for p in wanted):
            got += _PLACE
    return round(got * 100 / total) if total else None
