"""Short-lived signed links, for files the API serves itself.

The key lives only in this process, so restarting the API voids every link.
"""

import base64
import hashlib
import hmac
import json
import secrets
import time

_KEY = secrets.token_bytes(32)


def _sign(body: str) -> str:
    return hmac.new(_KEY, body.encode(), hashlib.sha256).hexdigest()


def make_token(path: str, seconds: int) -> str:
    payload = json.dumps([path, int(time.time()) + seconds]).encode()
    body = base64.urlsafe_b64encode(payload).decode()
    return f"{body}.{_sign(body)}"


def read_token(token: str) -> str | None:
    """The path the token was made for, or None if it is forged or expired."""
    body, _, signature = token.partition(".")
    if not token.isascii() or not hmac.compare_digest(signature, _sign(body)):
        return None
    path, expires = json.loads(base64.urlsafe_b64decode(body))
    return path if time.time() < expires else None
