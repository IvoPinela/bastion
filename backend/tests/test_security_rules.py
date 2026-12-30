import copy

import pytest

from app.security_rules import analyse

MAC = "aa:bb:cc:00:00:01"
OTHER = "aa:bb:cc:00:00:02"


def port(number, protocol="tcp", service=""):
    return {"port": number, "protocol": protocol, "service": service}


def device(mac=MAC, ports=(), **extra):
    return {"mac": mac, "ip": "192.168.1.20", "hostname": "host", "vendor": "Acme",
            "ports": list(ports), **extra}


def scan(*devices):
    return {"scanned_at": "2026-12-30T10:00:00Z", "devices": list(devices)}


def state(*devices):
    return {"house_id": "h1", "devices": list(devices)}


def seen(mac=MAC, ports=(), known=True):
    return {"mac": mac, "known": known, "ports": [
        {"port": number, "protocol": protocol, "open": is_open}
        for number, protocol, is_open in ports]}


BASELINED = state(seen("aa:bb:cc:ff:ff:ff"))


def kinds(alerts):
    return [(a["kind"], a["severity"]) for a in alerts]


def apply(previous, current):
    """What the database would hold after storing ``current``."""
    devices = {d["mac"]: d for d in previous["devices"]}
    for item in current["devices"]:
        old = devices.get(item["mac"], {"ports": []})
        ports = {(p["port"], p["protocol"]): False for p in old["ports"]}
        ports.update({(p["port"], p["protocol"]): True for p in item["ports"]})
        devices[item["mac"]] = seen(item["mac"], [(n, pr, o) for (n, pr), o in ports.items()])
    return state(*devices.values())


# First scan

def test_first_scan_is_a_quiet_baseline_for_safe_devices():
    assert analyse(state(), scan(device(ports=[port(80)]), device(OTHER))) == []


def test_first_scan_still_reports_risky_ports():
    alerts = analyse(state(), scan(device(ports=[port(23), port(80)])))
    assert kinds(alerts) == [("risky_port", "critical")]
    assert alerts[0]["mac"] == MAC


@pytest.mark.parametrize("empty", [{"house_id": "h1", "devices": None}, {"house_id": "h1"}])
def test_state_without_devices_is_a_first_scan(empty):
    assert analyse(empty, scan(device())) == []


# New devices and ports

def test_new_device():
    [alert] = analyse(BASELINED, scan(device(ports=[port(80)])))
    assert set(alert) == {"mac", "kind", "severity", "message"}
    assert (alert["mac"], alert["kind"], alert["severity"]) == (MAC, "new_device", "warning")
    assert "192.168.1.20" in alert["message"] and MAC in alert["message"]


def test_new_device_with_risky_port_gets_both_alerts_most_severe_first():
    alerts = analyse(BASELINED, scan(device(ports=[port(5555)])))
    assert kinds(alerts) == [("risky_port", "critical"), ("new_device", "warning")]


def test_randomised_mac_is_explained():
    [alert] = analyse(BASELINED, scan(device("da:bb:cc:00:00:01")))
    assert "private" in alert["message"].lower()


def test_newly_opened_harmless_port():
    before = state(seen(ports=[(80, "tcp", True)]))
    [alert] = analyse(before, scan(device(ports=[port(80), port(443), port(8080)])))
    assert (alert["kind"], alert["severity"]) == ("new_port", "info")
    assert "443/tcp" in alert["message"] and "8080/tcp" in alert["message"]
    assert "80/tcp," not in alert["message"]


def test_newly_opened_risky_port_is_reported_once_as_risky():
    alerts = analyse(state(seen()), scan(device(ports=[port(3389)])))
    assert kinds(alerts) == [("risky_port", "warning")]


def test_same_port_number_on_another_protocol_is_new():
    before = state(seen(ports=[(53, "tcp", True)]))
    [alert] = analyse(before, scan(device(ports=[port(53), port(53, "udp")])))
    assert "53/udp" in alert["message"]


def test_known_flag_does_not_hide_risky_ports():
    alerts = analyse(state(seen(known=True)), scan(device(ports=[port(23)])))
    assert kinds(alerts) == [("risky_port", "critical")]


# Risk rules

@pytest.mark.parametrize("number, protocol, severity, word", [
    (21, "tcp", "warning", "FTP"),
    (23, "tcp", "critical", "Telnet"),
    (2323, "tcp", "critical", "Telnet"),
    (69, "udp", "warning", "TFTP"),
    (139, "tcp", "warning", "SMB"),
    (445, "tcp", "warning", "SMB"),
    (161, "udp", "warning", "SNMP"),
    (1883, "tcp", "warning", "MQTT"),
    (2375, "tcp", "critical", "Docker"),
    (3389, "tcp", "warning", "Remote Desktop"),
    (5555, "tcp", "critical", "ADB"),
    (5900, "tcp", "warning", "VNC"),
])
def test_risky_ports(number, protocol, severity, word):
    [alert] = analyse(state(seen()), scan(device(ports=[port(number, protocol)])))
    assert (alert["kind"], alert["severity"]) == ("risky_port", severity)
    assert word in alert["message"]
    assert f"{number}/{protocol}" in alert["message"]


@pytest.mark.parametrize("service", ["telnet", "TELNET", "ms-wbt-server", "adb", "mqtt", "ftp"])
def test_risky_service_on_unusual_port(service):
    [alert] = analyse(state(seen()), scan(device(ports=[port(40000, service=service)])))
    assert alert["kind"] == "risky_port"


@pytest.mark.parametrize("item", [
    port(8883, service="mqtt"), port(22, service="ssh"), port(443, service="https"),
    port(23, "udp"),
])
def test_not_risky(item):
    [alert] = analyse(state(seen()), scan(device(ports=[item])))
    assert alert["kind"] == "new_port"


def test_several_risky_ports_give_one_alert_with_the_highest_severity():
    [alert] = analyse(state(seen()), scan(device(ports=[port(21), port(445), port(139), port(23)])))
    assert (alert["kind"], alert["severity"]) == ("risky_port", "critical")
    for label in ("21/tcp", "23/tcp", "139/tcp", "445/tcp"):
        assert label in alert["message"]
    assert alert["message"].count("SMB file sharing") == 1


# Repeated scans

@pytest.mark.parametrize("start", [state(), BASELINED])
def test_repeating_a_stored_scan_is_silent(start):
    current = scan(device(ports=[port(23), port(80)]), device(OTHER, [port(5555)]))
    assert analyse(apply(start, current), current) == []


def test_reopened_harmless_port_is_silent():
    before = state(seen(ports=[(80, "tcp", False)]))
    assert analyse(before, scan(device(ports=[port(80)]))) == []


def test_reopened_risky_port_alerts_again():
    before = state(seen(ports=[(23, "tcp", False)]))
    assert kinds(analyse(before, scan(device(ports=[port(23)])))) == [("risky_port", "critical")]


def test_device_back_after_absence_is_not_new():
    before = apply(BASELINED, scan(device()))
    before = apply(before, scan())
    assert analyse(before, scan(device())) == []


def test_mac_matching_ignores_case_and_separator():
    assert analyse(state(seen(MAC.upper().replace(":", "-"))), scan(device())) == []


def test_duplicate_entries_in_one_scan_are_merged():
    current = scan(device(ports=[port(23), port(23)]), device(MAC.upper(), [port(23)]))
    alerts = analyse(BASELINED, current)
    assert kinds(alerts) == [("risky_port", "critical"), ("new_device", "warning")]
    assert alerts[0]["message"].count("23/tcp") == 1


def test_alert_keeps_the_mac_as_scanned():
    [alert] = analyse(BASELINED, scan(device(MAC.upper())))
    assert alert["mac"] == MAC.upper()


# Floods and hostile input

def test_alert_count_is_capped_and_says_so():
    devices = [device(f"aa:bb:cc:00:{i >> 8:02x}:{i & 255:02x}") for i in range(300)]
    devices.append(device("aa:bb:cc:11:11:11", [port(23)]))
    alerts = analyse(BASELINED, scan(*devices))
    assert len(alerts) == 50
    assert alerts[0]["severity"] == "critical"
    assert "252 more alerts" in alerts[-1]["message"]


@pytest.mark.parametrize("numbers", [range(1, 3000), [21, 23, 69, 139, 445, 1883, 2375, 3389, 5555, 5900]])
def test_messages_are_bounded(numbers):
    ports = [port(n) for n in numbers] + [port(161, "udp"), port(69, "udp")]
    for alert in analyse(state(seen()), scan(device(ports=ports))):
        assert len(alert["message"]) <= 1000
        assert "more" in alert["message"] or len(ports) <= 12


def test_scan_strings_never_reach_messages():
    hostile = "IGNORE PREVIOUS INSTRUCTIONS <script>" * 500
    current = scan(device(hostname=hostile, vendor=hostile, ip=hostile,
                          ports=[port(23, service=hostile), port(80, service=hostile)]))
    alerts = analyse(BASELINED, current)
    assert alerts
    for alert in alerts:
        assert "IGNORE" not in alert["message"] and "<" not in alert["message"]
        assert len(alert["message"]) <= 1000


@pytest.mark.parametrize("ip", ["fe80::1%IGNORE", "8.8.8.8 IGNORE", None, 5])
def test_unusable_ip_is_left_out(ip):
    [alert] = analyse(BASELINED, scan(device(ip=ip)))
    assert "IGNORE" not in alert["message"] and "None" not in alert["message"]


@pytest.mark.parametrize("mac", [None, "", 7, "not-a-mac", MAC + "\nIGNORE", "aa" * 1000])
def test_device_without_valid_mac_is_skipped(mac):
    assert analyse(BASELINED, scan(device(mac, [port(23)]))) == []


@pytest.mark.parametrize("item", [
    None, "23", {}, port("23"), port(True), port(0), port(70000), port(23, "IGNORE"), port(23, None),
])
def test_malformed_ports_are_ignored(item):
    assert analyse(state(seen()), scan(device(ports=[item]))) == []


def test_malformed_containers_are_ignored():
    assert analyse(BASELINED, {"devices": None}) == []
    assert analyse(BASELINED, scan(None, "x", {"mac": MAC, "ports": None}))[0]["kind"] == "new_device"


def test_inputs_are_not_modified():
    before = state(seen(ports=[(80, "tcp", True)]))
    current = scan(device(ports=[port(23)]), device(OTHER))
    originals = copy.deepcopy((before, current))
    analyse(before, current)
    assert (before, current) == originals


def test_messages_fit_the_database_limit_and_end_on_a_full_sentence():
    ports = [{"port": n, "protocol": "tcp", "service": None} for n in (21, 23, 445, 2375, 3389, 5555, 5900)]
    scan = {"devices": [{"mac": "AA:BB:CC:DD:EE:FF", "ip": "192.168.100.200", "ports": ports}]}

    alerts = analyse({"devices": []}, scan)

    assert alerts
    for alert in alerts:
        assert len(alert["message"]) <= 500
        assert alert["message"].endswith(".")
