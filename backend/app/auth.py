"""Verification of Supabase access tokens signed with asymmetric keys.

Public keys come from the project's JWKS endpoint and are cached. Projects still
on the legacy shared HS256 secret are not supported: switch the project to
asymmetric signing keys in the Supabase dashboard.
"""

import json
from dataclasses import dataclass, field
from functools import lru_cache
from typing import Annotated
from uuid import UUID

import jwt
from fastapi import Depends, HTTPException, status
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from jwt.exceptions import PyJWKClientConnectionError, PyJWKSetError

from app.config import Settings, get_settings

ALGORITHMS = ["ES256", "RS256"]
AUDIENCE = "authenticated"
LEEWAY_SECONDS = 10
JWKS_LIFESPAN_SECONDS = 600
JWKS_TIMEOUT_SECONDS = 5


class InvalidTokenError(Exception):
    """The token must not be trusted."""


class KeysUnavailableError(Exception):
    """The signing keys could not be obtained, so no token can be judged."""


@dataclass(frozen=True)
class CurrentUser:
    id: UUID
    email: str | None
    access_token: str = field(repr=False)


class TokenVerifier:
    def __init__(self, settings: Settings) -> None:
        self._issuer = settings.issuer
        self._jwks = jwt.PyJWKClient(
            settings.jwks_url,
            lifespan=JWKS_LIFESPAN_SECONDS,
            timeout=JWKS_TIMEOUT_SECONDS,
        )

    def verify(self, token: str) -> CurrentUser:
        try:
            # Checked first so that a forged header never triggers a key lookup.
            if jwt.get_unverified_header(token).get("alg") not in ALGORITHMS:
                raise InvalidTokenError("algorithm not allowed")
            key = self._jwks.get_signing_key_from_jwt(token)
            claims = jwt.decode(
                token,
                key,
                algorithms=ALGORITHMS,
                audience=AUDIENCE,
                issuer=self._issuer,
                leeway=LEEWAY_SECONDS,
                options={"require": ["exp", "aud", "iss", "sub"]},
            )
        except (PyJWKClientConnectionError, PyJWKSetError, json.JSONDecodeError) as error:
            raise KeysUnavailableError(str(error)) from error
        except jwt.PyJWTError as error:
            raise InvalidTokenError(str(error)) from error
        try:
            user_id = UUID(claims["sub"])
        except ValueError as error:
            raise InvalidTokenError("subject is not a user id") from error
        return CurrentUser(user_id, claims.get("email"), token)


@lru_cache
def _shared_verifier() -> TokenVerifier:
    return TokenVerifier(get_settings())


def get_token_verifier() -> TokenVerifier:
    """One verifier per process, so the key cache is shared between requests."""
    return _shared_verifier()


bearer = HTTPBearer(auto_error=False, description="Supabase access token")


def _unauthorised() -> HTTPException:
    return HTTPException(
        status.HTTP_401_UNAUTHORIZED,
        "Not authenticated",
        headers={"WWW-Authenticate": "Bearer"},
    )


def get_current_user(
    credentials: Annotated[HTTPAuthorizationCredentials | None, Depends(bearer)],
    verifier: Annotated[TokenVerifier, Depends(get_token_verifier)],
) -> CurrentUser:
    if credentials is None:
        raise _unauthorised()
    try:
        return verifier.verify(credentials.credentials)
    except InvalidTokenError:
        raise _unauthorised() from None
    except KeysUnavailableError:
        raise HTTPException(
            status.HTTP_503_SERVICE_UNAVAILABLE, "Authentication is unavailable"
        ) from None
