import pytest

from bastion_scanner.guard import RangeError, validate_ranges


@pytest.mark.parametrize("text", ["10.0.0.0/24", "172.16.4.0/22", "172.31.255.0/24", "192.168.1.0/24", "192.168.1.7"])
def test_private_ranges_are_accepted(text):
    assert len(validate_ranges([text])) == 1


@pytest.mark.parametrize("text", [
    "8.8.8.0/24",            # public
    "172.32.0.0/24",         # just outside 172.16/12
    "172.15.255.0/24",
    "192.169.0.0/24",
    "127.0.0.0/24",          # loopback is not RFC 1918
    "169.254.0.0/24",        # link local
    "100.64.0.0/24",         # carrier grade NAT
    "0.0.0.0/0",
    "10.0.0.0/8",            # private but oversized
    "192.168.0.0/21",
    "192.168.1.5/24",        # host bits set
    "fd00::/120",
    "192.168.1.1-50",
    "192.168.1.*",
    "router.lan",
    "192.168.1.0/24 8.8.8.8",
    "-iL",
    "",
])
def test_everything_else_is_rejected(text):
    with pytest.raises(RangeError):
        validate_ranges([text])


def test_one_bad_range_rejects_the_whole_list():
    with pytest.raises(RangeError):
        validate_ranges(["192.168.1.0/24", "8.8.8.8"])


def test_empty_list_is_rejected():
    with pytest.raises(RangeError):
        validate_ranges([])


def test_combined_size_is_limited():
    with pytest.raises(RangeError):
        validate_ranges([f"10.0.{i * 4}.0/22" for i in range(5)])


def test_overlapping_ranges_are_collapsed():
    assert [str(n) for n in validate_ranges(["192.168.1.0/24", "192.168.1.7"])] == ["192.168.1.0/24"]


def test_validated_ranges_stay_valid_when_checked_again():
    first = validate_ranges(["10.0.0.0/22", "10.0.4.0/22"])
    assert validate_ranges([str(n) for n in first]) == first
