import json
from pathlib import Path

import httpx
import pytest

from bastion_scanner import __main__ as cli
from bastion_scanner.config import ConfigError, load
from bastion_scanner.upload import UploadError, upload

TOKEN = "tok-0123456789abcdef"
XML = (Path(__file__).parent / "fixtures" / "scan.xml").read_bytes()
ENV = {
    "BASTION_API_URL": "https://bastion.example",
    "BASTION_SCANNER_TOKEN": TOKEN,
    "BASTION_RANGES": "192.168.1.0/24",
}


def env_file(tmp_path, values: dict) -> Path:
    path = tmp_path / ".env"
    path.write_text("".join(f"{k}={v}\n" for k, v in values.items()), encoding="utf-8")
    return path


def test_loads_from_env_file_and_environment_wins(tmp_path):
    config = load({"BASTION_RANGES": "10.0.0.0/24, 192.168.5.0/24"}, env_file(tmp_path, ENV))
    assert config.token == TOKEN
    assert [str(n) for n in config.ranges] == ["10.0.0.0/24", "192.168.5.0/24"]
    assert TOKEN not in repr(config)


@pytest.mark.parametrize("url", [
    "https://bastion.example/", "http://localhost:8000", "http://127.0.0.1:8000", "http://[::1]:8000",
])
def test_accepted_urls(tmp_path, url):
    load({}, env_file(tmp_path, ENV | {"BASTION_API_URL": url}))


@pytest.mark.parametrize("url", [
    "http://bastion.example", "http://192.168.1.2:8000", "http://localhost.evil.example",
    "http://localhost@evil.example", "https://user:pw@bastion.example", "ftp://localhost",
    "https://bastion.example?x=1", "https://", "", "http://[::1",
])
def test_rejected_urls(tmp_path, url):
    with pytest.raises(ConfigError):
        load({}, env_file(tmp_path, ENV | {"BASTION_API_URL": url}))


@pytest.mark.parametrize("token", ["", "short", "has space 0123456789", "line\nbreak0123456789", "é" * 20])
def test_bad_tokens_are_rejected_without_echoing_them(tmp_path, token):
    with pytest.raises(ConfigError) as error:
        load({"BASTION_SCANNER_TOKEN": token}, env_file(tmp_path, ENV | {"BASTION_SCANNER_TOKEN": ""}))
    if token:
        assert token not in str(error.value)


def test_dry_run_needs_only_ranges(tmp_path):
    config = load({}, env_file(tmp_path, {"BASTION_RANGES": "192.168.1.0/24"}), need_upload=False)
    assert config.token == ""


def test_upload_posts_the_scan_with_the_token_header():
    def handler(request):
        assert str(request.url) == "https://bastion.example/scans"
        assert request.headers["X-Scanner-Token"] == TOKEN
        assert json.loads(request.content) == {"devices": []}
        return httpx.Response(200, json={"devices": 0, "alerts": 0})

    result = upload("https://bastion.example", TOKEN, {"devices": []}, httpx.MockTransport(handler))
    assert result == {"devices": 0, "alerts": 0}


@pytest.mark.parametrize("response", [
    httpx.Response(401, text=TOKEN),
    httpx.Response(307, headers={"Location": "http://evil.example/scans"}),
    httpx.Response(200, text="not json " + TOKEN),
])
def test_upload_failures_never_expose_the_token(response):
    calls = []

    def handler(request):
        calls.append(request)
        return response

    with pytest.raises(UploadError) as error:
        upload("https://bastion.example", TOKEN, {}, httpx.MockTransport(handler))
    assert TOKEN not in str(error.value)
    assert len(calls) == 1


def test_network_failure_is_an_upload_error():
    def handler(request):
        raise httpx.ConnectError("boom")

    with pytest.raises(UploadError):
        upload("https://bastion.example", TOKEN, {}, httpx.MockTransport(handler))


@pytest.fixture
def fake_scan(monkeypatch, tmp_path):
    monkeypatch.setattr(cli, "ENV_FILE", env_file(tmp_path, ENV))
    for name in ENV:
        monkeypatch.delenv(name, raising=False)
    monkeypatch.setattr(cli.nmap, "find", lambda path: "nmap")
    monkeypatch.setattr(cli.nmap, "run", lambda exe, ranges: XML)
    sent = []
    monkeypatch.setattr(cli, "upload", lambda url, token, payload: sent.append(payload) or {"devices": 2, "alerts": 1})
    return sent


def test_cli_uploads_and_does_not_log_the_token(fake_scan, capsys, caplog):
    caplog.set_level("DEBUG")
    assert cli.main([]) == 0
    assert len(fake_scan[0]["devices"]) == 2
    output = capsys.readouterr()
    assert TOKEN not in output.out + output.err + caplog.text


def test_cli_dry_run_does_not_upload(fake_scan, capsys):
    assert cli.main(["--dry-run"]) == 0
    assert fake_scan == []
    assert json.loads(capsys.readouterr().out)["devices"][0]["hostname"] == "router.lan"


def test_cli_fails_when_no_device_has_a_mac(fake_scan, monkeypatch):
    xml = (b'<nmaprun><host><status state="up"/><address addr="192.168.1.9" addrtype="ipv4"/></host>'
           b'<runstats><finished time="1" exit="success"/></runstats></nmaprun>')
    monkeypatch.setattr(cli.nmap, "run", lambda exe, ranges: xml)
    assert cli.main([]) == 1
    assert fake_scan == []


def test_cli_rejects_a_public_range_before_running_anything(fake_scan, monkeypatch):
    monkeypatch.setenv("BASTION_RANGES", "8.8.8.0/24")
    monkeypatch.setattr(cli.nmap, "run", lambda *a: pytest.fail("must not scan"))
    assert cli.main([]) == 1
