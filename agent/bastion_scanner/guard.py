"""Range guard: only small RFC 1918 IPv4 ranges may ever be scanned."""

from collections.abc import Iterable
from ipaddress import IPv4Network, ip_network

PRIVATE_NETWORKS = tuple(map(IPv4Network, ("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16")))
MIN_PREFIX = 22  # at most 1024 addresses per range
MAX_TOTAL_ADDRESSES = 4096


class RangeError(ValueError):
    pass


def validate_ranges(ranges: Iterable[str]) -> list[IPv4Network]:
    """Return the ranges without duplicates, or raise if any one of them is not allowed."""
    networks = []
    for text in ranges:
        try:
            network = ip_network(text)  # strict: host bits must be zero
        except ValueError:
            raise RangeError(f"Not a valid network in CIDR form: {text!r}") from None
        if network.version != 4 or not any(network.subnet_of(p) for p in PRIVATE_NETWORKS):
            raise RangeError(f"Not a private (RFC 1918) range: {network}")
        if network.prefixlen < MIN_PREFIX:
            raise RangeError(f"Range too large: {network} (smallest allowed prefix is /{MIN_PREFIX})")
        networks.append(network)
    if not networks:
        raise RangeError("No ranges configured")
    # Drop ranges contained in others. Neighbours are not merged: that could exceed the per range limit.
    unique = sorted(set(networks))
    kept = [n for n in unique if not any(n != other and n.subnet_of(other) for other in unique)]
    if sum(n.num_addresses for n in kept) > MAX_TOTAL_ADDRESSES:
        raise RangeError(f"Ranges cover more than {MAX_TOTAL_ADDRESSES} addresses in total")
    return kept
