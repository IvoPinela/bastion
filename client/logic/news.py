"""Euribor from the European Central Bank and headlines from RSS feeds.

Everything that arrives is data: size limited, checked, and only ever shown as text
or, for the pictures the feeds themselves give, as an image.
Nothing about the owner or the house is sent.
"""

import csv
import html
import io
import re
import urllib.request
import xml.etree.ElementTree as ET
from dataclasses import dataclass
from datetime import date, datetime
from decimal import Decimal, InvalidOperation
from email.utils import parsedate_to_datetime
from urllib.parse import quote_plus, urlsplit

LIMIT = 3 * 1024 * 1024
TIMEOUT = 20
MAX_HEADLINES = 40
IMAGE_LIMIT = 1536 * 1024
_MEDIA = "{http://search.yahoo.com/mrss/}"
_ENCODED = "{http://purl.org/rss/1.0/modules/content/}encoded"

# Newspapers whose feeds bring their own pictures.
PUBLISHERS = {
    "observador": ("Observador", "https://observador.pt/seccao/economia/habitacao/feed/"),
    "dn": ("DN / Dinheiro Vivo", "https://www.dinheirovivo.pt/feed"),
    "eco": ("ECO", "https://eco.sapo.pt/feed/"),
    "rtp": ("RTP", "https://www.rtp.pt/noticias/rss/economia"),
    "negocios": ("Jornal de Negócios", "https://www.jornaldenegocios.pt/rss"),
}

_ECB = ("https://data-api.ecb.europa.eu/service/data/FM/M.U2.EUR.RT.MM.EURIBOR{0}_.HSTA"
        "?lastNObservations=36&format=csvdata")
# Months of each Euribor, with its monthly average series.
EURIBOR_URLS = {3: _ECB.format("3MD"), 6: _ECB.format("6MD"), 12: _ECB.format("1YD")}

OFFICIAL_URL = "https://files.diariodarepublica.pt/rss/serie1.xml"
OFFICIAL_NAME = "Diário da República"
_GOOGLE = "https://news.google.com/rss/search?q={0}&hl=pt-PT&gl=PT&ceid=PT:pt-150"
RENT_URL = _GOOGLE.format(quote_plus("lei arrendamento Portugal when:60d"))
EURIBOR_NEWS_URL = _GOOGLE.format(quote_plus("Euribor when:30d"))

_HOUSING = re.compile(
    r"\b(arrendament\w*|arrendatári\w*|inquilin\w*|senhori\w*|rendas?\s+(?:de\s+casa|habita)\w*"
    r"|habitação)", re.IGNORECASE)
_EURIBOR = re.compile(r"eur[ií]bor", re.IGNORECASE)
# Headlines say just "rendas"; the gazette needs the longer forms above.
TOPICS = {"rent": re.compile(_HOUSING.pattern + r"|\brendas\b|\bdespejos?\b", re.IGNORECASE),
          "euribor": _EURIBOR}


@dataclass(frozen=True)
class Headline:
    title: str
    source: str
    day: date | None
    link: str
    image: str = ""


def safe_image(url: str) -> str:
    """The address if it is a plain https one of a named host, else empty."""
    try:
        parts = urlsplit(url or "")
        host = parts.hostname or ""
        if (parts.scheme != "https" or parts.username or len(url) > 1000
                or not re.search(r"\.[a-z]{2,}$", host)):
            return ""
    except ValueError:
        return ""
    return url


def fetch_image(url: str) -> bytes:
    """A JPEG, PNG, GIF or WebP picture. Raises OSError or ValueError."""
    if not safe_image(url):
        raise ValueError("unsafe address")
    request = urllib.request.Request(url, headers={"User-Agent": "Bastion"})
    with urllib.request.urlopen(request, timeout=TIMEOUT) as response:
        if not safe_image(response.geturl()):
            raise ValueError("unsafe redirect")
        data = response.read(IMAGE_LIMIT + 1)
    if len(data) > IMAGE_LIMIT:
        raise ValueError("picture too large")
    if not (data.startswith((b"\xff\xd8\xff", b"\x89PNG", b"GIF8"))
            or (data[:4] == b"RIFF" and data[8:12] == b"WEBP")):
        raise ValueError("not a picture")
    return data


def fetch(url: str) -> bytes:
    """Raises OSError or ValueError."""
    request = urllib.request.Request(url, headers={"User-Agent": "Bastion"})
    with urllib.request.urlopen(request, timeout=TIMEOUT) as response:
        data = response.read(LIMIT + 1)
    if len(data) > LIMIT:
        raise ValueError("answer too large")
    return data


def parse_euribor(data: bytes) -> list[tuple[str, Decimal]]:
    """(month "YYYY-MM", rate in percent), oldest first."""
    found = {}
    for row in csv.DictReader(io.StringIO(data.decode("utf-8-sig"))):
        month = row.get("TIME_PERIOD") or ""
        try:
            value = Decimal(row.get("OBS_VALUE") or "")
        except InvalidOperation:
            continue
        if re.fullmatch(r"\d{4}-(0[1-9]|1[0-2])", month) and value.is_finite() and -5 < value < 30:
            found[month] = value
    if not found:
        raise ValueError("no Euribor values")
    return sorted(found.items())


def _text(item: ET.Element, tag: str) -> str:
    return " ".join((item.findtext(tag) or "").split())


def _day(item: ET.Element, title: str) -> date | None:
    try:
        return parsedate_to_datetime(_text(item, "pubDate")).date()
    except (TypeError, ValueError):
        pass
    found = re.search(r"\d{4}-\d{2}-\d{2}", title)
    try:
        return datetime.strptime(found[0], "%Y-%m-%d").date() if found else None
    except ValueError:
        return None


def _items(data: bytes) -> list[ET.Element]:
    # No document types: they are how XML entity attacks are written.
    if len(data) > LIMIT or b"<!DOCTYPE" in data or b"<!ENTITY" in data or b"\x00" in data:
        raise ValueError("unsafe XML")
    try:
        return ET.fromstring(data).findall("./channel/item")
    except ET.ParseError as error:
        raise ValueError("not a feed") from error


def _image(item: ET.Element) -> str:
    """Only a picture the feed itself gives for this item. Small versions first."""
    found = [e.get("url") for e in item.iter(f"{_MEDIA}thumbnail")]
    for tag in (f"{_MEDIA}content", "enclosure"):
        found += [
            e.get("url") for e in item.iter(tag)
            if e.get("medium") == "image" or (e.get("type") or "").startswith("image/")
        ]
    for tag in ("description", _ENCODED):
        found += [html.unescape(src) for src in re.findall(
            r"""<img\b[^>]*?\ssrc=["']([^"']+)["']""", item.findtext(tag) or "")[:1]]
    return next((url for url in map(safe_image, found) if url), "")


def _headline(item: ET.Element, title: str, source: str) -> Headline | None:
    link = _text(item, "link")
    if not title or urlsplit(link).scheme not in ("http", "https") or not urlsplit(link).netloc:
        return None
    return Headline(title[:220], source[:60], _day(item, _text(item, "title")), link,
                    _image(item))


def parse_news(data: bytes) -> list[Headline]:
    """A Google News feed, newest first."""
    found = []
    for item in _items(data):
        title, source = _text(item, "title"), _text(item, "source")
        if source:
            title = title.removesuffix(f" - {source}")
        headline = _headline(item, title, source or "Google News")
        if headline:
            found.append(headline)
    return newest(found)


def parse_publisher(data: bytes, source: str) -> list[Headline]:
    """A newspaper's feed, only what speaks of housing, renting or the Euribor."""
    found = []
    for item in _items(data):
        title = _text(item, "title")
        if any(topic.search(title) for topic in TOPICS.values()):
            headline = _headline(item, title, source)
            if headline:
                found.append(headline)
    return newest(found)


def parse_official(data: bytes) -> list[Headline]:
    """The day's official gazette, only what speaks of housing or renting."""
    found = []
    for item in _items(data):
        name, summary = _text(item, "title"), _text(item, "description")
        if not _HOUSING.search(f"{name} {summary}"):
            continue
        # "Portaria n.º 1/2026 - Diário da República ..." and what it approves.
        short = name.split(" - ")[0].strip()
        headline = _headline(item, f"{short}: {summary}" if summary else short, OFFICIAL_NAME)
        if headline:
            found.append(headline)
    return newest(found)


def newest(headlines: list[Headline]) -> list[Headline]:
    seen, kept = set(), []
    for one in sorted(headlines, key=lambda h: h.day or date.min, reverse=True):
        if one.title.casefold() not in seen:
            seen.add(one.title.casefold())
            kept.append(one)
    return kept[:MAX_HEADLINES]
