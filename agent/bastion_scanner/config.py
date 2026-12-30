"""Configuration from environment variables, falling back to agent/.env."""

import re
from collections.abc import Mapping
from dataclasses import dataclass, field
from ipaddress import IPv4Network
from pathlib import Path
from urllib.parse import urlsplit

from dotenv import dotenv_values

from .guard import validate_ranges

LOCAL_HOSTS = {"localhost", "127.0.0.1", "::1"}
TOKEN_PATTERN = re.compile(r"[!-~]{16,512}")  # printable ASCII without spaces


class ConfigError(ValueError):
    pass


@dataclass(frozen=True)
class Config:
    ranges: list[IPv4Network]
    api_url: str = ""
    token: str = field(default="", repr=False)
    nmap_path: str | None = None


def _check_url(url: str) -> str:
    try:
        parts = urlsplit(url)
        host = parts.hostname
        parts.port  # raises on an invalid port
    except ValueError:
        raise ConfigError("BASTION_API_URL is not a valid URL") from None
    if not host or parts.username is not None or parts.password is not None or parts.query or parts.fragment:
        raise ConfigError("BASTION_API_URL must be a plain base URL")
    if not (parts.scheme == "https" or (parts.scheme == "http" and host in LOCAL_HOSTS)):
        raise ConfigError("BASTION_API_URL must use HTTPS (plain HTTP is allowed only for localhost)")
    return url.rstrip("/")


def load(environ: Mapping[str, str], env_file: Path, need_upload: bool = True) -> Config:
    values = {k: v for k, v in dotenv_values(env_file, interpolate=False).items() if v is not None}
    values.update(environ)
    ranges = validate_ranges(r.strip() for r in values.get("BASTION_RANGES", "").split(",") if r.strip())
    nmap_path = values.get("BASTION_NMAP_PATH") or None
    if not need_upload:
        return Config(ranges, nmap_path=nmap_path)
    token = values.get("BASTION_SCANNER_TOKEN", "")
    if not TOKEN_PATTERN.fullmatch(token):
        raise ConfigError("BASTION_SCANNER_TOKEN is missing or malformed")
    return Config(ranges, _check_url(values.get("BASTION_API_URL", "")), token, nmap_path)
