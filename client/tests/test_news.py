"""Euribor and headlines, with invented answers: no network."""

import asyncio
from datetime import datetime, timedelta
from decimal import Decimal as D
from types import SimpleNamespace

import pytest

from data.news import KEYS, MAX_AGE, Store
from logic import news
from screens import news as screen

CSV = b"KEY,TIME_PERIOD,OBS_VALUE\na,2026-11,2.787\na,2026-10,2.6\na,bad,1\na,2026-12,NaN\n"
FEED = """<?xml version="1.0" encoding="UTF-8"?><rss version="2.0"><channel>
<item><title>Nova lei das rendas - ECO</title><source url="x">ECO</source>
<link>https://example.pt/a</link><pubDate>Wed, 30 Dec 2026 13:36:26 GMT</pubDate></item>
<item><title>Mau</title><link>javascript:alert(1)</link></item>
<item><title>Portaria n.º 1/2026  -  Diário da República de 2026-12-29</title>
<description>Aprova o regime do arrendamento apoiado.</description>
<link>https://example.pt/b.pdf</link></item>
</channel></rss>""".encode()


@pytest.fixture(autouse=True)
def _no_network(monkeypatch, tmp_path):
    def refuse(url):
        raise OSError("no network in tests")

    monkeypatch.setattr(screen, "_store", Store(tmp_path / "n.json", fetch=refuse))


def test_euribor_keeps_only_real_values_oldest_first():
    assert news.parse_euribor(CSV) == [("2026-10", D("2.6")), ("2026-11", D("2.787"))]
    with pytest.raises(ValueError):
        news.parse_euribor(b"<html>")


def test_headlines_drop_unsafe_links_and_filter_the_gazette():
    assert [h.title for h in news.parse_news(FEED)][0] == "Nova lei das rendas"
    assert all(h.link.startswith("https://") for h in news.parse_news(FEED))
    [law] = news.parse_official(FEED)
    assert law.title == "Portaria n.º 1/2026: Aprova o regime do arrendamento apoiado."
    assert str(law.day) == "2026-12-29"


def test_document_types_are_refused():
    with pytest.raises(ValueError):
        news.parse_news(b'<!DOCTYPE x [<!ENTITY a "aaaa">]><rss/>')


def test_last_good_value_survives_a_failure_and_a_restart(tmp_path):
    path = tmp_path / "kept.json"
    store = Store(path, fetch=lambda url: CSV)
    store.refresh("euribor3")
    assert not store.stale("euribor3")
    assert store.stale("euribor3", datetime.now() + MAX_AGE + timedelta(seconds=1))

    def refuse(url):
        raise OSError

    again = Store(path, fetch=refuse)
    again.refresh("euribor3")
    assert again.value("euribor3")[-1] == ("2026-11", D("2.787"))
    assert "euribor3" in again.failed and again.fetched("euribor3")


def test_cards_draw_without_fetching():
    assert len(screen.news_cards(SimpleNamespace(page=SimpleNamespace()))) == 3
    assert screen.latest_euribor() == {}


PICTURES = b"""<?xml version="1.0"?><rss version="2.0"
 xmlns:media="http://search.yahoo.com/mrss/"><channel>
<item><title>Rendas sobem</title><link>https://example.pt/1</link>
<media:content url="https://example.pt/big.jpg" medium="image"/>
<media:thumbnail url="https://example.pt/small.jpg"/></item>
<item><title>Euribor desce</title><link>https://example.pt/2</link>
<description>&lt;img src="https://example.pt/d.jpg?w=1&amp;amp;q=2"/&gt; x</description></item>
<item><title>Arrendamento</title><link>https://example.pt/3</link>
<enclosure url="http://example.pt/plain.jpg" type="image/jpeg"/></item>
<item><title>Futebol</title><link>https://example.pt/4</link></item>
</channel></rss>"""


def test_pictures_come_only_from_the_item_and_only_over_https():
    found = {h.title: h.image for h in news.parse_publisher(PICTURES, "P")}
    assert found == {
        "Rendas sobem": "https://example.pt/small.jpg",
        "Euribor desce": "https://example.pt/d.jpg?w=1&q=2",
        "Arrendamento": "",
    }
    for bad in ("https://127.0.0.1/a.jpg", "https://localhost/a.jpg",
                "https://u:p@example.pt/a.jpg", "file:///c:/a.jpg"):
        assert news.safe_image(bad) == ""


def test_large_or_false_pictures_are_refused(monkeypatch):
    class Answer:
        def __init__(self, data):
            self.data = data

        def __enter__(self):
            return self

        def __exit__(self, *exc):
            return False

        def geturl(self):
            return "https://example.pt/a.jpg"

        def read(self, size):
            return self.data[:size]

    for data in (b"<html>", b"\xff\xd8\xff" + b"0" * news.IMAGE_LIMIT):
        monkeypatch.setattr(news.urllib.request, "urlopen", lambda *a, d=data, **k: Answer(d))
        with pytest.raises(ValueError):
            news.fetch_image("https://example.pt/a.jpg")


def test_refresh_goes_on_while_open_and_stops_when_left(monkeypatch, tmp_path):
    asked, tasks = [], []

    def answer(url):
        asked.append(url)
        raise OSError

    store = Store(tmp_path / "loop.json", fetch=answer)
    monkeypatch.setattr(screen, "_store", store)
    monkeypatch.setattr(screen, "TICK", 0)
    app = SimpleNamespace(page=SimpleNamespace(run_task=tasks.append, controls=[]),
                          property_section="outlook")
    screen.news_cards(app)
    monkeypatch.setattr(screen.ft.Column, "update", lambda self: None)
    ticks = []

    async def sleep(seconds):
        ticks.append(seconds)
        store._tried.clear()  # as if the retry pause had passed
        if len(ticks) == 3:
            app.property_section = "house"

    monkeypatch.setattr(screen.asyncio, "sleep", sleep)
    asyncio.run(tasks[0]())
    assert len(ticks) == 3 and len(asked) == 3 * len(KEYS)
