"""Reading copied listings and the year calendar."""

from datetime import date
from decimal import Decimal as D

from logic.paste import read_listing
from logic.tenants import Tenant, gaps, tenant_on

PAGE = """https://www.example.pt/imovel/123
Apartamento T3 em Arroios, Lisboa
285 000 €
3 000 €/m²
95 m²
1000-100 Lisboa
"""


def test_reads_a_copied_page():
    found = read_listing(PAGE)
    assert (found.price, found.area, found.typology, found.postal_code) == (
        D("285000"), D("95"), "T3", "1000-100")
    assert found.url == "https://www.example.pt/imovel/123"
    assert found.title.startswith("Apartamento T3") and not found.looks_like_rent


def test_rent_and_text_without_figures():
    assert read_listing("Renda €950 por mês, 60m2").looks_like_rent
    assert read_listing("nada aqui").price is None


def test_days_rented_and_breaks():
    tenants = [Tenant(None, "A", date(2025, 1, 1), date(2025, 3, 31)),
               Tenant(None, "B", date(2025, 4, 11), date(2025, 6, 30))]
    today = date(2025, 7, 5)
    assert gaps(tenants, today) == [(date(2025, 4, 1), date(2025, 4, 10)),
                                    (date(2025, 7, 1), today)]
    assert tenant_on(tenants, date(2025, 4, 11), today).name == "B"
    assert tenant_on(tenants, date(2025, 4, 1), today) is None
