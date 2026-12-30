"""The few Home Assistant REST calls Bastion needs.

https://developers.home-assistant.io/docs/api/rest/

The long-lived token stays here: no exception raised by this module carries the
request, the headers or Home Assistant's answer. Everything Home Assistant sends
(names, states, areas) is untrusted text.
"""

import json
import re
from urllib.parse import urlsplit

import httpx

CONTROLLABLE = ("light", "switch", "fan", "input_boolean")
READ_ONLY = ("sensor", "binary_sensor")
ENTITY_ID = re.compile(r"[a-z0-9_]+\.[a-z0-9_]+")
MAX_TEXT = 100
MAX_BYTES = 10 * 1024 * 1024
TIMEOUT = httpx.Timeout(5.0, connect=3.0)
# A service call answers only when the action has finished.
ACTION_TIMEOUT = httpx.Timeout(10.0, connect=3.0)

# /api/template needs an administrator's token. It is a fixed text: nothing from a
# caller is ever put into a template.
AREAS_TEMPLATE = (
    "[{% for a in areas() %}{{ [area_name(a), area_entities(a)] | to_json }}"
    "{{ ',' if not loop.last }}{% endfor %}]"
)


class HomeAssistantError(Exception):
    """Home Assistant could not be reached or did not answer as expected."""


class TokenRefused(HomeAssistantError):
    """Home Assistant did not accept the token."""


def _valid_url(url: str) -> bool:
    try:
        parts = urlsplit(url)
        parts.port  # noqa: B018 - raises on an impossible port
    except ValueError:
        return False
    return (
        parts.scheme in ("http", "https")
        and bool(parts.hostname)
        and not (parts.username or parts.password or parts.query or parts.fragment)
    )


def _text(value) -> str | None:
    return value[:MAX_TEXT] if isinstance(value, str) and value else None


def device(row, areas: dict[str, str]) -> dict | None:
    """A state object as Bastion shows it, or None if Bastion does not show it."""
    if not isinstance(row, dict):
        return None
    entity_id = row.get("entity_id")
    if not isinstance(entity_id, str) or not ENTITY_ID.fullmatch(entity_id):
        return None
    domain, _, object_id = entity_id.partition(".")
    if domain not in CONTROLLABLE + READ_ONLY:
        return None
    attributes = row.get("attributes")
    if not isinstance(attributes, dict):
        attributes = {}
    state = _text(row.get("state")) or "unknown"
    return {
        "entity_id": entity_id,
        "name": _text(attributes.get("friendly_name")) or object_id.replace("_", " "),
        "kind": domain,
        "state": state,
        "unit": _text(attributes.get("unit_of_measurement")),
        "device_class": _text(attributes.get("device_class")),
        "area": areas.get(entity_id),
        "available": state not in ("unavailable", "unknown"),
        "controllable": domain in CONTROLLABLE,
    }


class HomeAssistant:
    def __init__(self, url: str, token: str, transport: httpx.BaseTransport | None = None):
        self._url = url
        self._token = token
        self._transport = transport

    @classmethod
    def configure(
        cls, url: str, token: str, transport: httpx.BaseTransport | None = None
    ) -> "HomeAssistant | None":
        """None unless both settings are usable."""
        url, token = url.strip().rstrip("/"), token.strip()
        # Anything else could end up inside an encoding error, and so in a log.
        if not _valid_url(url) or not re.fullmatch(r"[\x21-\x7e]+", token):
            return None
        return cls(url, token, transport)

    def __repr__(self) -> str:
        return "HomeAssistant()"

    def _request(self, method: str, path: str, timeout=TIMEOUT, **kwargs) -> bytes | None:
        """The body of a successful answer, or None for "not found"."""
        try:
            # No redirects and no environment proxies: the token goes to HA_URL only.
            with httpx.Client(
                timeout=timeout, transport=self._transport,
                follow_redirects=False, trust_env=False,
            ) as client, client.stream(
                method, f"{self._url}/api/{path}",
                headers={"Authorization": f"Bearer {self._token}"}, **kwargs,
            ) as response:
                if response.status_code in (401, 403):
                    raise TokenRefused
                if response.status_code == 404:
                    return None
                if not response.is_success:
                    raise HomeAssistantError
                body = bytearray()
                for chunk in response.iter_bytes():
                    body += chunk
                    if len(body) > MAX_BYTES:
                        raise HomeAssistantError
                return bytes(body)
        except (httpx.HTTPError, httpx.InvalidURL, ValueError):
            raise HomeAssistantError from None

    def _json(self, method: str, path: str, **kwargs):
        body = self._request(method, path, **kwargs)
        if body is None:
            return None
        try:
            return json.loads(body)
        except (ValueError, RecursionError):
            raise HomeAssistantError from None

    def states(self) -> list:
        rows = self._json("GET", "states")
        if not isinstance(rows, list):
            raise HomeAssistantError
        return rows

    def state(self, entity_id: str) -> dict | None:
        return self._json("GET", f"states/{entity_id}")

    def switch(self, entity_id: str, on: bool) -> list:
        """The states that changed while the action ran."""
        domain = entity_id.partition(".")[0]
        if domain not in CONTROLLABLE or not ENTITY_ID.fullmatch(entity_id):
            raise ValueError("not a controllable entity")
        service = "turn_on" if on else "turn_off"
        changed = self._json(
            "POST", f"services/{domain}/{service}",
            json={"entity_id": entity_id}, timeout=ACTION_TIMEOUT,
        )
        if not isinstance(changed, list):
            raise HomeAssistantError
        return changed

    def areas(self) -> dict[str, str] | None:
        """Entity id to area name; None if this token may not ask, or it failed."""
        try:
            pairs = self._json("POST", "template", json={"template": AREAS_TEMPLATE})
            return {
                entity: name[:MAX_TEXT]
                for name, entities in pairs
                for entity in entities
                if isinstance(name, str) and isinstance(entity, str)
            }
        except (HomeAssistantError, TypeError, ValueError):
            return None
