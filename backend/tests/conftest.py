import json
import time
from uuid import uuid4

import jwt
import pytest
from cryptography.hazmat.primitives.asymmetric import ec, rsa
from jwt import PyJWKClient
from jwt.algorithms import ECAlgorithm, RSAAlgorithm

from app.auth import TokenVerifier
from app.config import Settings

SUPABASE_URL = "https://unit-test.supabase.co"
ANON_KEY = "sb_publishable_unit_test"


@pytest.fixture
def settings():
    return Settings(_env_file=None, supabase_url=SUPABASE_URL, supabase_anon_key=ANON_KEY)


@pytest.fixture(scope="session")
def keys():
    return {
        "ES256": ec.generate_private_key(ec.SECP256R1()),
        "RS256": rsa.generate_private_key(public_exponent=65537, key_size=2048),
    }


@pytest.fixture
def jwks(keys, monkeypatch):
    """Serve the public keys in place of the real JWKS endpoint (no network)."""
    published = []
    for alg, algorithm in (("ES256", ECAlgorithm), ("RS256", RSAAlgorithm)):
        jwk = json.loads(algorithm.to_jwk(keys[alg].public_key()))
        published.append({**jwk, "kid": alg, "alg": alg, "use": "sig"})
    payload = {"keys": published}
    monkeypatch.setattr(PyJWKClient, "fetch_data", lambda self: payload)
    return payload


@pytest.fixture
def make_token(keys):
    def _make(alg="ES256", key=None, kid=None, drop=(), **overrides):
        claims = {
            "sub": str(uuid4()),
            "aud": "authenticated",
            "iss": f"{SUPABASE_URL}/auth/v1",
            "exp": int(time.time()) + 600,
            "role": "authenticated",
            "email": "owner@example.com",
            **overrides,
        }
        for name in drop:
            claims.pop(name)
        return jwt.encode(
            claims, key or keys[alg], algorithm=alg, headers={"kid": kid or alg})

    return _make


@pytest.fixture
def verifier(settings, jwks):
    return TokenVerifier(settings)


@pytest.fixture(autouse=True)
def _no_real_gmail(monkeypatch):
    """Tests must never reach the mailbox configured in ``.env``."""
    monkeypatch.setenv("GMAIL_ADDRESS", "")
    monkeypatch.setenv("GMAIL_APP_PASSWORD", "")
