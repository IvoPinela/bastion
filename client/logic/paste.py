"""Reading a listing from text the owner copied from any portal.

Pure. Whatever is found only fills a form that the owner checks before saving.
"""

import re
from i18n import tr
from dataclasses import dataclass
from decimal import Decimal, InvalidOperation

# Copies the address, the title and the text of the page being read. It sends nothing.
_BOOKMARKLET = ("javascript:navigator.clipboard.writeText(location.href+'\\n'+document.title"
               "+'\\n'+document.body.innerText.slice(0,20000))"
               ".then(()=>alert('{0}'))")


def bookmarklet() -> str:
    said = tr("Copied. Paste it into Bastion.").replace("\\", "\\\\").replace("'", "\\'")
    return _BOOKMARKLET.replace("{0}", said)
MAX_TEXT = 20_000
_NUMBER = r"(\d{1,3}(?:[ .\u00a0\u202f]\d{3})+(?:,\d{1,2})?|\d+(?:,\d{1,2})?)"
_PRICE = re.compile(rf"(?:€\s*{_NUMBER}|{_NUMBER}\s*(?:€|EUR\b))(?!\s*/\s*m)", re.IGNORECASE)
_AREA = re.compile(rf"(?<![€\d/]){_NUMBER}\s*m(?:²|2\b)", re.IGNORECASE)
_URL = re.compile(r"https?://[^\s<>\"']+")
_TYPOLOGY = re.compile(r"\bT([0-9])(?!\d)")
_CODE = re.compile(r"\b\d{4}-\d{3}\b")


@dataclass(frozen=True)
class Pasted:
    title: str = ""
    price: Decimal | None = None
    area: Decimal | None = None
    typology: str = ""
    url: str = ""
    postal_code: str = ""

    @property
    def looks_like_rent(self) -> bool:
        return self.price is not None and self.price < 10_000


def _value(text: str) -> Decimal | None:
    try:
        return Decimal(re.sub(r"[ .\u00a0\u202f]", "", text).replace(",", "."))
    except InvalidOperation:
        return None


def read_listing(text: str) -> Pasted:
    text = text[:MAX_TEXT]
    url = _URL.search(text)
    prices = [_value(a or b) for a, b in _PRICE.findall(text)]
    # The first amount large enough to be a price or a monthly rent.
    price = next((p for p in prices if p is not None and p >= 100), None)
    areas = [_value(a) for a in _AREA.findall(text)]
    area = next((a for a in areas if a is not None and 10 <= a <= 100_000), None)
    typology = _TYPOLOGY.search(text)
    code = _CODE.search(text)
    title = next((line.strip() for line in text.splitlines()
                  if len(line.strip()) > 8 and not _URL.match(line.strip())), "")
    return Pasted(
        title[:120], price, area, f"T{typology.group(1)}" if typology else "",
        url.group(0).rstrip(".,)") if url else "", code.group(0) if code else "")
