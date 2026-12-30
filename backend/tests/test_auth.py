import json
import time
from uuid import uuid4

import httpx
import jwt
import pytest
from cryptography.hazmat.primitives.asymmetric import ec
from fastapi import Depends
from fastapi.testclient import TestClient
from jwt import PyJWKClient
from jwt.exceptions import PyJWKClientConnectionError

from app.auth import (
    CurrentUser, InvalidTokenError, KeysUnavailableError, get_current_user, get_token_verifier)
from app.config import get_settings
from app.db import get_supabase
from app.main import create_app
from tests.conftest import ANON_KEY


@pytest.mark.parametrize("alg", ["ES256", "RS256"])
def test_valid_token(verifier, make_token, alg):
    user_id = uuid4()
    token = make_token(alg, sub=str(user_id))
    user = verifier.verify(token)
    assert (user.id, user.email, user.access_token) == (user_id, "owner@example.com", token)
    assert token not in repr(user)


@pytest.mark.parametrize("overrides", [
    {"exp": int(time.time()) - 3600},
    {"aud": "anon"},
    {"iss": "https://other.supabase.co/auth/v1"},
    {"sub": "not-a-uuid"},
    {"drop": ("exp",)},
    {"drop": ("aud",)},
    {"drop": ("iss",)},
    {"drop": ("sub",)},
    {"kid": "unknown"},
])
def test_bad_claims_are_rejected(verifier, make_token, overrides):
    with pytest.raises(InvalidTokenError):
        verifier.verify(make_token(**overrides))


def test_bad_signature_is_rejected(verifier, make_token):
    other = ec.generate_private_key(ec.SECP256R1())
    with pytest.raises(InvalidTokenError):
        verifier.verify(make_token(key=other))


@pytest.mark.parametrize("alg", ["HS256", "none"])
def test_disallowed_algorithms_are_rejected(verifier, make_token, alg):
    key = "x" * 32 if alg == "HS256" else None
    token = jwt.encode(
        jwt.decode(make_token(), options={"verify_signature": False}),
        key, algorithm=alg, headers={"kid": "ES256"})
    with pytest.raises(InvalidTokenError):
        verifier.verify(token)


def test_algorithm_must_match_the_published_key(verifier, make_token):
    with pytest.raises(InvalidTokenError):
        verifier.verify(make_token("RS256", kid="ES256"))


@pytest.mark.parametrize("token", ["", "garbage", "a.b.c"])
def test_malformed_tokens_are_rejected(verifier, token):
    with pytest.raises(InvalidTokenError):
        verifier.verify(token)


@pytest.mark.parametrize("failure", [PyJWKClientConnectionError("down"), json.JSONDecodeError("not json", "", 0)])
def test_unreachable_keys_are_not_reported_as_a_bad_token(
        verifier, make_token, monkeypatch, failure):
    def fail(self):
        raise failure

    monkeypatch.setattr(PyJWKClient, "fetch_data", fail)
    with pytest.raises(KeysUnavailableError):
        verifier.verify(make_token())


def test_project_without_asymmetric_keys(verifier, make_token, jwks):
    jwks["keys"] = []
    with pytest.raises(KeysUnavailableError):
        verifier.verify(make_token())


@pytest.fixture
def client(settings, verifier):
    app = create_app()

    @app.get("/probe")
    def probe(user: CurrentUser = Depends(get_current_user), db=Depends(get_supabase)):
        db.table("houses").select("*").execute()
        return {"id": str(user.id)}

    app.dependency_overrides[get_settings] = lambda: settings
    app.dependency_overrides[get_token_verifier] = lambda: verifier
    return TestClient(app)


@pytest.fixture
def outgoing(monkeypatch):
    """Capture database requests; the TestClient's own requests pass through."""
    requests = []
    real_send = httpx.Client.send

    def send(self, request, **kwargs):
        if request.url.host != "unit-test.supabase.co":
            return real_send(self, request, **kwargs)
        requests.append(request)
        return httpx.Response(200, json=[], request=request)

    monkeypatch.setattr(httpx.Client, "send", send)
    return requests


@pytest.mark.parametrize("headers", [
    {}, {"Authorization": "Basic abc"}, {"Authorization": "Bearer garbage"}])
def test_missing_or_bad_credentials_get_401(client, outgoing, headers):
    response = client.get("/probe", headers=headers)
    assert response.status_code == 401
    assert response.headers["WWW-Authenticate"] == "Bearer"
    assert outgoing == []


def test_database_requests_carry_the_users_jwt(client, outgoing, make_token):
    first, second = make_token(), make_token()
    for token in (first, second):
        assert client.get(
            "/probe", headers={"Authorization": f"Bearer {token}"}).status_code == 200
    assert [r.headers["Authorization"] for r in outgoing] == [
        f"Bearer {first}", f"Bearer {second}"]
    assert {r.headers["apikey"] for r in outgoing} == {ANON_KEY}
    assert outgoing[0].url.path == "/rest/v1/houses"


def test_unavailable_keys_get_503(client, make_token, monkeypatch):
    def fail(self):
        raise PyJWKClientConnectionError("down")

    monkeypatch.setattr(PyJWKClient, "fetch_data", fail)
    response = client.get("/probe", headers={"Authorization": f"Bearer {make_token()}"})
    assert response.status_code == 503


def test_health_needs_no_configuration():
    response = TestClient(create_app()).get("/health")
    assert (response.status_code, response.json()) == (200, {"status": "ok"})
