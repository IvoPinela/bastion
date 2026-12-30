import subprocess
from ipaddress import ip_network
from pathlib import Path

import pytest

from bastion_scanner import nmap
from bastion_scanner.guard import RangeError

XML = (Path(__file__).parent / "fixtures" / "scan.xml").read_bytes()
LAN = [ip_network("192.168.1.0/24")]


def document(hosts: str, exit_status: str = "success") -> bytes:
    return (
        f'<?xml version="1.0"?><nmaprun>{hosts}'
        f'<runstats><finished time="1798630060" exit="{exit_status}"/></runstats></nmaprun>'
    ).encode()


def host(ip="192.168.1.9", mac="AA:BB:CC:00:00:09", extra="") -> str:
    return (
        f'<host><status state="up"/><address addr="{ip}" addrtype="ipv4"/>'
        f'<address addr="{mac}" addrtype="mac"/>{extra}</host>'
    )


def test_parses_recorded_output():
    result = nmap.parse(XML, LAN)
    assert result.payload == {
        "scanned_at": "2026-12-30T11:27:40+00:00",
        "devices": [
            {
                "mac": "AA:BB:CC:00:00:01", "ip": "192.168.1.1", "hostname": "router.lan",
                "vendor": "Example Networks",
                "ports": [
                    {"port": 23, "protocol": "tcp", "service": "telnet"},
                    {"port": 80, "protocol": "tcp", "service": "http"},
                ],
            },
            {"mac": "AA:BB:CC:00:00:02", "ip": "192.168.1.20", "hostname": None, "vendor": None, "ports": []},
        ],
    }
    assert result.without_mac == 1
    assert result.timed_out == 1


def test_hosts_outside_the_scanned_ranges_are_dropped():
    assert nmap.parse(document(host(ip="8.8.8.8")), LAN).payload["devices"] == []


def test_untrusted_text_is_cleaned_and_truncated():
    name = "evil&#10;&#9;&#x9b;31m&#x202e;" + "a" * 500
    extra = f'<hostnames><hostname name="{name}"/></hostnames>'
    hostname = nmap.parse(document(host(extra=extra)), LAN).payload["devices"][0]["hostname"]
    assert hostname.isprintable()
    assert hostname.startswith("evil31maaa")
    assert len(hostname) == 253


def test_invalid_mac_and_port_are_ignored():
    ports = '<ports><port protocol="tcp" portid="99999"><state state="open"/></port></ports>'
    assert nmap.parse(document(host(extra=ports)), LAN).payload["devices"][0]["ports"] == []
    assert nmap.parse(document(host(mac="nonsense")), LAN).payload["devices"] == []


def test_same_mac_twice_is_merged():
    def port(number):
        return f'<ports><port protocol="tcp" portid="{number}"><state state="open"/></port></ports>'

    xml = document(host(extra=port(22)) + host(ip="192.168.1.10", extra=port(80)))
    devices = nmap.parse(xml, LAN).payload["devices"]
    assert len(devices) == 1
    assert [p["port"] for p in devices[0]["ports"]] == [22, 80]


@pytest.mark.parametrize("xml", [
    b'<?xml version="1.0"?><!DOCTYPE nmaprun [<!ENTITY a "aaaa">]><nmaprun>&a;</nmaprun>',
    '<?xml version="1.0" encoding="UTF-16"?><!DOCTYPE nmaprun [<!ENTITY a "a">]><nmaprun/>'.encode("utf-16"),
    b"<nmaprun><host>",
    b'<nmaprun a="&#27;"/>',
    b"<other/>",
    b"",
    b"<nmaprun/>",
    document("", exit_status="error"),
])
def test_unsafe_or_incomplete_xml_is_rejected(xml):
    with pytest.raises(nmap.ScanError):
        nmap.parse(xml, LAN)


def test_oversized_output_is_rejected(monkeypatch):
    monkeypatch.setattr(nmap, "MAX_XML_BYTES", 10)
    with pytest.raises(nmap.ScanError):
        nmap.parse(XML, LAN)


def test_command_is_an_argument_list_limited_to_discovery_and_ports(monkeypatch):
    seen = {}

    def fake_run(command, **kwargs):
        seen.update(kwargs, command=command)
        return subprocess.CompletedProcess(command, 0, stdout=XML, stderr=b"")

    monkeypatch.setattr(subprocess, "run", fake_run)
    monkeypatch.setenv("BASTION_SCANNER_TOKEN", "secret-token")
    assert nmap.run("C:/nmap.exe", LAN) == XML
    command = seen["command"]
    assert command[0] == "C:/nmap.exe"
    assert command[-1] == "192.168.1.0/24"
    assert "-sT" in command and command[command.index("-oX") + 1] == "-"
    assert not {"-A", "-sC", "-sV", "-O", "--script"} & set(command)
    assert not seen.get("shell")
    assert seen["timeout"] > 0
    assert "BASTION_SCANNER_TOKEN" not in seen["env"]


def test_run_rechecks_the_ranges(monkeypatch):
    monkeypatch.setattr(subprocess, "run", lambda *a, **k: pytest.fail("must not execute"))
    with pytest.raises(RangeError):
        nmap.run("nmap", [ip_network("8.8.8.0/24")])


@pytest.mark.parametrize("error", [subprocess.TimeoutExpired("nmap", 1), OSError("missing")])
def test_execution_failures_become_scan_errors(monkeypatch, error):
    def fake_run(*args, **kwargs):
        raise error

    monkeypatch.setattr(subprocess, "run", fake_run)
    with pytest.raises(nmap.ScanError):
        nmap.run("nmap", LAN)


def test_non_zero_exit_is_a_scan_error(monkeypatch):
    monkeypatch.setattr(subprocess, "run", lambda c, **k: subprocess.CompletedProcess(c, 1, b"", b""))
    with pytest.raises(nmap.ScanError):
        nmap.run("nmap", LAN)


def test_nmap_is_not_picked_up_from_the_current_directory(monkeypatch, tmp_path):
    (tmp_path / "nmap.exe").write_bytes(b"")
    (tmp_path / "nmap").write_bytes(b"")
    monkeypatch.chdir(tmp_path)
    monkeypatch.setenv("PATH", ".")
    monkeypatch.setenv("ProgramFiles(x86)", str(tmp_path / "none"))
    monkeypatch.setenv("ProgramFiles", str(tmp_path / "none"))
    with pytest.raises(nmap.ScanError):
        nmap.find(None)


def test_configured_nmap_path_must_be_absolute_and_exist(tmp_path):
    exe = tmp_path / "nmap.exe"
    exe.write_bytes(b"")
    assert nmap.find(str(exe)) == str(exe)
    for bad in ["nmap.exe", str(tmp_path / "missing.exe")]:
        with pytest.raises(nmap.ScanError):
            nmap.find(bad)
