from decimal import Decimal as D

import pytest

from app.services.money import compute_vat, resolve_vat


@pytest.mark.parametrize(
    ("net", "rate", "expected"),
    [
        ("100", "23", "23.00"),
        ("10.00", "6", "0.60"),
        ("0.50", "23", "0.12"),  # 0.115 rounds up
        ("2.50", "13", "0.33"),  # 0.325: half up, not half even
        ("0.01", "23", "0.00"),
        ("19.99", "0", "0.00"),
        ("9999999999.99", "23", "2300000000.00"),
    ],
)
def test_compute_vat_rounds_half_up_to_cents(net, rate, expected):
    result = compute_vat(D(net), D(rate))
    assert result == D(expected)
    assert result.as_tuple().exponent == -2


def test_resolve_vat_computes_from_rate_by_default():
    assert resolve_vat(D("100"), D("23")) == D("23.00")


@pytest.mark.parametrize("override", ["22.99", "0"])
def test_resolve_vat_uses_the_override(override):
    assert resolve_vat(D("100"), D("23"), D(override)) == D(override)


@pytest.mark.parametrize(
    ("net", "rate", "override"),
    [
        ("0", "23", None),
        ("-1", "23", None),
        ("1", "-1", None),
        ("1", "23", "-0.01"),
        ("1.001", "23", None),
        ("1", "23.001", None),
        ("1", "23", "0.001"),
        ("10000000000", "23", None),
        ("1", "1000", None),
        ("NaN", "23", None),
        ("1", "Infinity", None),
    ],
)
def test_invalid_amounts_are_refused(net, rate, override):
    with pytest.raises(ValueError):
        resolve_vat(D(net), D(rate), None if override is None else D(override))


def test_floats_are_refused():
    with pytest.raises(TypeError):
        compute_vat(10.5, D("23"))
