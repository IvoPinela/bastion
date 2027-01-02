"""E-mail alerts, similarity and the INE figure, without touching any service."""

from email.message import EmailMessage

import pytest
from pydantic import SecretStr

from app.services import alert_mail, ine, similarity
from tests.test_api import api, base, db, house, ok  # noqa: F401

CARD = """<table><tr><td><a href="https://www.imovirtual.com/pt/anuncio/{n}?utm=a"><img></a></td>
<td><a href="https://www.imovirtual.com/pt/anuncio/{n}?utm=b">Apartamento T{rooms} em Lisboa</a>
<p>{price} €</p><p>{area} m² · 2.500 €/m²</p></td></tr></table>"""
ALERT = ("<html><style>.a{}</style><body><h1>Casas até 300 000 € em Lisboa</h1>"
         + CARD.format(n=1, rooms=3, price="250 000", area=95)
         + CARD.format(n=2, rooms=2, price="950", area=60)
         + '<div><a href="https://evil.example/x">T3</a> 100 000 € 80 m² </div></body></html>')


def test_parse():
    rows = alert_mail.parse(ALERT)
    assert [(r["price"], r["area_m2"], r["rooms"]) for r in rows if r["url"]] == [
        (250000, 95, 3), (950, 60, 2)]
    assert rows[0]["title"] == "Apartamento T3 em Lisboa" and rows[0]["source"] == "Imovirtual"
    assert not any("evil" in r["url"] for r in rows)


def test_portal_links_only():
    assert alert_mail.portal_of("https://click.idealista.pt/a") == "Idealista"
    for bad in ("http://idealista.pt", "https://idealista.pt.evil.com", "javascript:x",
                "https://a@idealista.pt/"):
        assert alert_mail.portal_of(bad) == ""


class Box:
    def __init__(self, *args, **more):
        message = EmailMessage()
        message.set_content("text")
        message.add_alternative(ALERT, subtype="html")
        self.raw = message.as_bytes()

    def login(self, *a): pass
    def logout(self): pass

    def select(self, name, readonly):
        assert readonly
        return "OK", []

    def uid(self, command, *args):
        return "OK", [b"7"] if command == "SEARCH" else [(b"", self.raw)]


def test_search_splits_sale_and_rent():
    sale = alert_mail.search("a@b", "p", "sale", force=True, connect=Box)
    rent = alert_mail.search("a@b", "p", "rent", connect=Box)
    assert [r["price"] for r in sale["listings"]][0] == 250000
    assert [r["price"] for r in rent["listings"]] == [950]


def test_score():
    row = {"rooms": 3, "area_m2": 95, "title": "T3 em Évora"}
    assert similarity.score(row, rooms=3, area=90, places=["Evora"]) == 100
    assert similarity.score(row, rooms=2, area=200, places=["Porto"]) == 16
    assert similarity.score(row, rooms=None, area=0, places=[""]) is None


def test_ine_pick():
    rows = [
        {"geocod": "1A0", "geodsg": "Lisboa", "dim_3_t": "Total", "valor": "3000"},
        {"geocod": "1A01106", "geodsg": "Lisboa", "dim_3_t": "Total", "valor": "5000"},
        {"geocod": "1A01106", "geodsg": "Lisboa", "dim_3_t": "Novos", "valor": "7000"},
    ]
    answer = [{"Dados": {"2.º Trimestre de 2026": rows}}]
    assert ine.pick(answer, "lisboa")["value"] == 5000
    assert ine.pick(answer, "Porto") is None
    with pytest.raises(ine.ReferenceError_):
        ine.pick({"x": 1}, "Lisboa")


def test_routes(api, db, settings, house, base, monkeypatch):
    db.tables.update(house_profile=[{"house_id": house["id"], "typology": "T3",
                                     "municipality": "Lisboa"}], house_finance=[])
    settings.idealista_api_key = settings.idealista_api_secret = SecretStr("")
    settings.gmail_address, settings.gmail_app_password = "a@b", SecretStr("p")
    monkeypatch.setattr(alert_mail, "search", lambda *a, **k: {
        "listings": [r for r in alert_mail.parse(ALERT) if r["url"]], "fetched": "now"})
    found = ok(api.get(f"{base}/similar/sale"))
    assert found["status"] == "ok" and found["sources"] == ["alerts"]
    assert found["listings"][0]["match"] == 100 and "text" not in found["listings"][0]
    monkeypatch.setattr(ine, "reference", lambda m: {
        "value": 5000.0, "period": "x", "municipality": m})
    assert ok(api.get(f"{base}/similar/reference"))["value"] == 5000
    db.set_role(house["id"], "viewer")
    ok(api.get(f"{base}/similar/sale"), 403)
    ok(api.get(f"{base}/similar/reference"), 403)
