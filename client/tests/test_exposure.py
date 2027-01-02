"""The score of a device and the kinds of open doors."""

from types import SimpleNamespace as N

from logic.security_plan import device_score, exposure, score_level
from screens.security import find_risk


def _port(number, service=None, open=True):
    return N(port=number, protocol="tcp", service=service, open=open)


def test_score_and_groups():
    camera = N(mac="a", known=True, ports=[_port(23, "telnet"), _port(554), _port(80)])
    stranger = N(mac="b", known=False, ports=[_port(22, open=False)])
    assert device_score(camera, find_risk) == 40 and score_level(40) == "danger"
    assert device_score(stranger, find_risk) == 75
    assert exposure([camera, stranger]) == [
        ("remote", 1, 1), ("smart", 1, 1), ("web", 1, 1)]
