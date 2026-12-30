"""Similar homes: filters, medians, links and the screen with demo data."""

from decimal import Decimal as D
from types import SimpleNamespace

from data.demo import demo_repository
from logic.listings import filtered, from_row, median, portal_links, rooms_of
from screens.similar import SECTIONS, similar_view


def test_filters_and_medians():
    rows = [from_row({"id": str(i), "title": "a", "price": p, "area_m2": 100, "rooms": r,
                      "url": "javascript:x"}) for i, (p, r) in enumerate(((100, 2), (300, 3)))]
    assert rows[0].url == "" and rows[1].per_m2 == D("3.00")
    assert [x.price for x in filtered(rows, rooms=3)] == [D(300)]
    assert [x.price for x in filtered(rows, high=D(200))] == [D(100)]
    assert median(x.price for x in rows) == D("200.00") and median([]) is None
    assert (rooms_of("T3+1"), rooms_of("")) == (3, None)


def test_portal_links_need_a_place():
    assert portal_links("rent", "apartment", "T2", "") == []
    assert "arrendar" in portal_links("rent", "apartment", "T2", "Lisboa")[0][1]


def test_every_section_draws_with_demo_data():
    repo = demo_repository()
    app = SimpleNamespace(repo=repo, house=repo.list_houses()[0],
                          page=SimpleNamespace(width=360))
    for name, _ in SECTIONS:
        app.similar_section = name
        assert similar_view(app)
