"""Email and password sign-in with Supabase Auth, using the publishable key.

Passwords and tokens are kept in memory only and never logged.
"""

import logging
import time
from dataclasses import dataclass, field

import httpx

from config import Config
from data.repository import RepositoryError, SignedOutError
from i18n import tr

TIMEOUT = 15.0
RENEW_MARGIN = 60  # seconds before expiry

# httpx logs every URL at INFO, and signed file links carry a token.
logging.getLogger("httpx").setLevel(logging.WARNING)


@dataclass
class Session:
    access_token: str = field(repr=False)
    refresh_token: str = field(repr=False)
    expires_at: float

    @property
    def expiring(self) -> bool:
        return time.time() > self.expires_at - RENEW_MARGIN


class SupabaseAuth:
    def __init__(self, config: Config, transport: httpx.BaseTransport | None = None):
        self._client = httpx.Client(
            base_url=f"{config.supabase_url}/auth/v1",
            headers={"apikey": config.supabase_key},
            timeout=TIMEOUT,
            transport=transport,
        )

    def _post(self, path: str, **kwargs) -> httpx.Response:
        try:
            return self._client.post(path, **kwargs)
        except httpx.HTTPError:
            raise RepositoryError(
                tr("Cannot reach the sign-in service. Check the internet connection.")
            ) from None

    def _token(self, grant: str, body: dict, refused: RepositoryError) -> Session:
        response = self._post("/token", params={"grant_type": grant}, json=body)
        if response.status_code == 429:
            raise RepositoryError(tr("Too many attempts. Wait a moment and try again."))
        if response.status_code in (400, 401, 403, 422):
            raise refused
        try:
            response.raise_for_status()
            data = response.json()
            return Session(
                data["access_token"],
                data["refresh_token"],
                time.time() + float(data["expires_in"]),
            )
        except (httpx.HTTPError, KeyError, TypeError, ValueError):
            raise RepositoryError(tr("The sign-in service had a problem. Try again.")) from None

    def sign_in(self, email: str, password: str) -> Session:
        return self._token(
            "password",
            {"email": email, "password": password},
            RepositoryError(tr("Wrong email or password, or the account is not confirmed.")),
        )

    def refresh(self, session: Session) -> Session:
        return self._token(
            "refresh_token",
            {"refresh_token": session.refresh_token},
            SignedOutError(tr("Your session has ended. Sign in again.")),
        )

    def sign_out(self, session: Session) -> None:
        """Best effort: the tokens are forgotten either way."""
        try:
            self._post(
                "/logout",
                params={"scope": "local"},
                headers={"Authorization": f"Bearer {session.access_token}"},
            )
        except RepositoryError:
            pass
