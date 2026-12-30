from decimal import Decimal as D

from logic.search import is_similar, price_range, searches


def test_searches_name_the_place_and_portals():
    links = dict(searches("apartment", "T2", "Porto"))
    assert {"Google Maps", "Idealista", "RE/MAX", "ERA", "SuperCasa", "OLX"} <= set(links)
    assert "site%3Aera.pt" in links["ERA"] and "T2" in links["ERA"] and "Porto" in links["ERA"]
    assert searches("house", "T3", "") == []


def test_similar_means_close_in_price_and_area():
    assert is_similar(D(110), D(90), D(100), D(100))
    assert not is_similar(D(130), D(100), D(100), D(100))
    assert not is_similar(D(100), D(100), None, D(100))
    assert price_range(D(200000)) == (D(170000), D(230000))
