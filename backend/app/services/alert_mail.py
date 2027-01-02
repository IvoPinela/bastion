"""Homes announced by the portals' own e-mail alerts, read from the Bastion mailbox.

The owner creates a saved search on each portal and has it e-mail the dedicated
mailbox. Messages are only read, never changed, and their content is data: only
figures and links to the portals themselves are taken from them.
"""

import hashlib
import imaplib
import re
import ssl
import time
from datetime import UTC, date, datetime, timedelta
from email import message_from_bytes, policy
from html.parser import HTMLParser
from threading import Lock
from urllib.parse import urlsplit

HOST = "imap.gmail.com"
PORTALS = {
    "idealista.pt": "Idealista", "idealista.com": "Idealista", "imovirtual.com": "Imovirtual",
    "supercasa.pt": "SuperCasa", "casa.sapo.pt": "Casa SAPO", "remax.pt": "RE/MAX",
    "era.pt": "ERA", "olx.pt": "OLX", "custojusto.pt": "CustoJusto",
}
DAYS = 60
MESSAGES = 40
KEEP_SECONDS = 600
MAX_HTML = 500_000
RENT_BELOW = 10_000
"""An asking price under this is a monthly rent."""

_NUMBER = r"(\d{1,3}(?:[ .\u00a0\u202f]\d{3})+(?:,\d{1,2})?|\d+(?:,\d{1,2})?)"
_PRICE = re.compile(
    rf"(?:€\s*{_NUMBER}|{_NUMBER}\s*(?:€|EUR\b))(?!\s*/\s*m[²2])", re.IGNORECASE)
_AREA = re.compile(rf"(?<![€\d/]){_NUMBER}\s*m(?:²|2\b)", re.IGNORECASE)
_TYPOLOGY = re.compile(r"\bT([0-9])(?!\d)")
_DROP = re.compile(r"(?:baix|desc|poup|reduz)\w*\D{0,12}$", re.IGNORECASE)
_VOID = {"br", "img", "meta", "link", "hr", "input", "area", "base", "col", "source", "wbr"}
_lock = Lock()
_kept: dict[str, tuple[float, list[dict]]] = {}


class AlertsError(Exception):
    """The mailbox could not be read. The message carries no credentials."""


def portal_of(address: str) -> str:
    """The portal an https address belongs to, or "" for anything else."""
    try:
        parts = urlsplit(address)
        host = (parts.hostname or "").lower()
    except ValueError:
        return ""
    if parts.scheme != "https" or parts.username:
        return ""
    return next((name for domain, name in PORTALS.items()
                 if host == domain or host.endswith("." + domain)), "")


class _Node:
    def __init__(self, parent=None, href: str = ""):
        self.parent, self.href, self.parts = parent, href, []

    def walk(self):
        yield self
        for part in self.parts:
            if isinstance(part, _Node):
                yield from part.walk()

    def text(self) -> str:
        return " ".join(
            part.text() if isinstance(part, _Node) else part for part in self.parts)

    def links(self) -> list[str]:
        return [n.href for n in self.walk() if n.href and portal_of(n.href)]


class _Tree(HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.root = self.now = _Node()
        self.tags: list[str] = []
        self.hidden = 0

    def handle_starttag(self, tag, attrs):
        if tag in _VOID:
            return
        if tag in ("style", "script"):
            self.hidden += 1
        node = _Node(self.now, (dict(attrs).get("href") or "") if tag == "a" else "")
        self.now.parts.append(node)
        self.now = node
        self.tags.append(tag)

    def handle_endtag(self, tag):
        if tag not in self.tags:
            return
        while self.tags:
            closed = self.tags.pop()
            self.now = self.now.parent
            if closed in ("style", "script"):
                self.hidden -= 1
            if closed == tag:
                return

    def handle_data(self, data):
        if not self.hidden and data.strip():
            self.now.parts.append(" ".join(data.split()))


def _value(text: str) -> float:
    return float(re.sub(r"[ .\u00a0\u202f]", "", text).replace(",", "."))


def _prices(text: str) -> list[float]:
    found = []
    for match in _PRICE.finditer(text):
        value = _value(match.group(1) or match.group(2))
        if value >= 100 and not _DROP.search(text[:match.start()]):
            found.append(value)
    return found


def _paths(node: _Node) -> set[str]:
    return {urlsplit(link).path for link in node.links()}


def _card(node: _Node) -> _Node:
    """The largest block around a price that still speaks of a single home."""
    while node.parent is not None:
        above = node.parent
        described = _AREA.search(node.text()) and node.links()
        if len(_paths(above)) > 1 or (described and len(_prices(above.text())) > 1):
            break
        node = above
    return node


def parse(html: str) -> list[dict]:
    """The homes in one alert: those with a price, an area and a link or a typology."""
    tree = _Tree()
    tree.feed(html[:MAX_HTML])
    tree.close()
    found: dict[str, dict] = {}
    for node in tree.root.walk():
        if not any(isinstance(p, str) and _prices(p) for p in node.parts):
            continue
        card = _card(node)
        text = card.text()
        prices, area = _prices(text), _AREA.search(text)
        typology = _TYPOLOGY.search(text)
        inside = card.links()
        outer = card
        while not inside and outer.parent is not None and not outer.href:
            outer = outer.parent
        url = inside[0] if inside else (outer.href if portal_of(outer.href) else "")
        if not prices or not area or not (url or typology):
            continue
        titles = [" ".join(n.text().split()) for n in card.walk() if n.href]
        title = max((t for t in titles if not _PRICE.search(t)), key=len, default="")
        if len(title) < 8:
            title = " ".join(text.split())
        key = urlsplit(url).path if url else f"{prices[0]}-{area.group(1)}"
        found.setdefault(key, {
            "id": "alert-" + hashlib.sha256(key.encode()).hexdigest()[:16],
            "title": title[:120], "url": url, "price": prices[0],
            "area_m2": _value(area.group(1)),
            "rooms": int(typology.group(1)) if typology else 0,
            "latitude": None, "longitude": None,
            "source": portal_of(url), "text": " ".join(text.split())[:400],
        })
    return list(found.values())


def _ok(reply: tuple) -> list:
    status, data = reply
    if status != "OK":
        raise imaplib.IMAP4.error("command refused")
    return data


def _read(address: str, password: str, connect) -> list[dict]:
    since = (date.today() - timedelta(days=DAYS)).strftime("%d-%b-%Y")
    rows: dict[str, dict] = {}
    try:
        box = connect(HOST, ssl_context=ssl.create_default_context(), timeout=30)
        try:
            box.login(address, password)
            _ok(box.select("INBOX", readonly=True))
            wanted: set[bytes] = set()
            for domain in PORTALS:
                data = _ok(box.uid("SEARCH", "SINCE", since, "FROM", f'"{domain}"'))
                wanted.update(data[0].split() if data and data[0] else [])
            # Newest first: the latest price of a home wins.
            for uid in sorted(wanted, key=int, reverse=True)[:MESSAGES]:
                message = message_from_bytes(
                    _ok(box.uid("FETCH", uid, "(BODY.PEEK[])"))[0][1], policy=policy.default)
                body = message.get_body(preferencelist=("html",))
                if body is None:
                    continue
                for row in parse(body.get_content()):
                    rows.setdefault(row["id"], row)
        finally:
            box.logout()
    except (imaplib.IMAP4.error, OSError, UnicodeError, LookupError, ValueError):
        raise AlertsError("The mailbox with the alerts did not answer.") from None
    return list(rows.values())


def search(
    address: str, password: str, operation: str, force: bool = False,
    connect=imaplib.IMAP4_SSL,
) -> dict:
    with _lock:
        now = time.time()
        kept = _kept.get(address)
        if force or kept is None or now - kept[0] >= KEEP_SECONDS:
            kept = (now, _read(address, password, connect))
            _kept[address] = kept
    rent = operation == "rent"
    return {
        "listings": [r for r in kept[1] if (r["price"] < RENT_BELOW) == rent],
        "fetched": datetime.fromtimestamp(kept[0], UTC).isoformat(),
    }
