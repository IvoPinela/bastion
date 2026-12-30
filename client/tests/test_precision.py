"""Fees, sale tax, cautious defaults and the new areas and condominium data."""

from decimal import Decimal as D

from logic.invest import Rental, sale_costs, todays_money, updated_rent
from logic.loan import compare
from logic.outlook import estimate, my_part


def test_commission_carries_stamp_duty():
    assert compare(D("98500"), D("3.05"), 336, D("10000"), D("0.5")).fee == D("52.00")


def test_cautious_defaults():
    r = Rental()
    assert (r.appreciation_low, r.appreciation_base, r.appreciation_high) == (0, 2, D("10.2"))


def test_sale_tax_with_coefficient_and_reinvestment():
    sale = (D("200000"), D("0"), D("100000"), D("0"), D("0"), D("40"))
    assert sale_costs(*sale)[1] == D("20000.00")
    assert sale_costs(*sale, D("1.10"))[1] == D("18000.00")
    assert sale_costs(*sale, reinvested=D("75000"), loan_repaid=D("50000"))[1] == D("10000.00")
    assert sale_costs(*sale, reinvested=D("999999"))[1] == 0


def test_rent_update_and_todays_money():
    assert updated_rent(D("650")) == D("666.64")
    assert todays_money(D("121"), D("10"), 2) == D("100.00")


def test_attic_outdoor_and_my_part():
    assert estimate(D("100"), D("2000"), D("0"), D("0"), D("0"), D("20"), D("500"),
                    D("30"), D("100")) == (D("210000.00"), D("3000.00"))
    assert my_part(D("1000"), D("5"), 4) == D("50.00")
    assert my_part(D("1000"), D("0"), 4) == D("250.00")
    assert my_part(D("1000"), D("0"), 0) == 0
