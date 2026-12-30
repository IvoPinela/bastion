"""Where the API and sign-in service are. Only public values belong here.

Read from environment variables, then ``settings.env`` next to this file (packed
into the APK), then the project's ``.env`` when running from a checkout.
"""

import base64
import binascii
import ipaddress
import json
import os
from collections.abc import Iterable, Mapping
from dataclasses import dataclass, field
from pathlib import Path
from urllib.parse import urlsplit
from i18n import tr

DEFAULT_API_URL = "http://127.0.0.1:8000"
HERE = Path(__file__).resolve().parent
FILES = (HERE / "settings.env", HERE.parent / ".env")


class ConfigError(ValueError):
    """A setting that would be unsafe or cannot work. Safe to show to the user."""


@dataclass(frozen=True)
class Config:
    api_url: str = DEFAULT_API_URL
    supabase_url: str = ""
    supabase_key: str = field(default="", repr=False)

    @property
    def can_sign_in(self) -> bool:
        return bool(self.supabase_url and self.supabase_key)


def _is_home_host(host: str) -> bool:
    """This computer or a machine on a private network."""
    if host == "localhost" or host.endswith((".local", ".lan", ".home.arpa")) or "." not in host:
        return True
    try:
        return ipaddress.ip_address(host).is_private
    except ValueError:
        return False


def check_api_url(url: str) -> str:
    """Plain HTTP carries the access token unencrypted, so it stays at home."""
    url = url.strip().rstrip("/")
    parts = urlsplit(url)
    host = parts.hostname or ""
    if parts.scheme == "https" and host:
        return url
    if parts.scheme == "http" and host and _is_home_host(host):
        return url
    raise ConfigError(
        tr("Enter the API address, for example http://192.168.1.10:8000. "
        "Addresses outside your home network need https.")
    )


def _check_key(key: str) -> str:
    role = None
    if key.startswith("eyJ"):
        try:
            payload = key.split(".")[1]
            role = json.loads(base64.urlsafe_b64decode(payload + "=" * (-len(payload) % 4)))["role"]
        except (IndexError, KeyError, TypeError, ValueError, binascii.Error):
            raise ConfigError("SUPABASE_ANON_KEY is not a valid key.") from None
    if key.startswith("sb_secret_") or role == "service_role":
        raise ConfigError("SUPABASE_ANON_KEY must be the publishable key, never a secret one.")
    return key


def _read(path: Path) -> dict[str, str]:
    try:
        text = path.read_text(encoding="utf-8-sig")
    except OSError:
        return {}
    values = {}
    for line in text.splitlines():
        name, separator, value = line.strip().partition("=")
        if separator and not name.startswith("#"):
            values[name.strip()] = value.strip().strip("\"'")
    return values


def load_config(
    env: Mapping[str, str] | None = None, files: Iterable[Path] = FILES
) -> Config:
    env = os.environ if env is None else env
    values: dict[str, str] = {}
    for source in [env, *map(_read, files)]:
        for name in ("BASTION_API_URL", "SUPABASE_URL", "SUPABASE_ANON_KEY"):
            if source.get(name):
                values.setdefault(name, source[name].strip())
    url = values.get("SUPABASE_URL", "").rstrip("/")
    if url and not url.startswith("https://"):
        if urlsplit(url).hostname not in ("localhost", "127.0.0.1"):
            raise ConfigError("SUPABASE_URL must use https.")
    return Config(
        check_api_url(values.get("BASTION_API_URL", DEFAULT_API_URL)),
        url,
        _check_key(values.get("SUPABASE_ANON_KEY", "")),
    )
