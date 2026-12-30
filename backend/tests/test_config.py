import jwt
import pytest
from pydantic import ValidationError

from app.config import Settings


def test_reads_env_file(tmp_path, monkeypatch):
    monkeypatch.delenv("SUPABASE_URL", raising=False)
    monkeypatch.delenv("SUPABASE_ANON_KEY", raising=False)
    env = tmp_path / ".env"
    env.write_text("SUPABASE_URL=https://abc.supabase.co/\nSUPABASE_ANON_KEY=anon\n")
    settings = Settings(_env_file=env)
    assert settings.supabase_anon_key.get_secret_value() == "anon"
    assert settings.issuer == "https://abc.supabase.co/auth/v1"
    assert settings.jwks_url == "https://abc.supabase.co/auth/v1/.well-known/jwks.json"


def build(url="https://abc.supabase.co", key="anon"):
    return Settings(_env_file=None, supabase_url=url, supabase_anon_key=key)


@pytest.mark.parametrize("key", [
    "sb_secret_abc",
    jwt.encode({"role": "service_role"}, "x" * 32, algorithm="HS256"),
    "",
])
def test_privileged_or_empty_keys_are_refused(key):
    with pytest.raises(ValidationError) as error:
        build(key=key)
    if key:
        assert key not in str(error.value)


def test_legacy_anon_key_is_accepted():
    build(key=jwt.encode({"role": "anon"}, "x" * 32, algorithm="HS256"))


@pytest.mark.parametrize("url", ["http://abc.supabase.co", "ftp://abc", "not-a-url"])
def test_insecure_urls_are_refused(url):
    with pytest.raises(ValidationError):
        build(url=url)


def test_http_is_allowed_for_a_local_supabase():
    assert build(url="http://127.0.0.1:54321").issuer == "http://127.0.0.1:54321/auth/v1"
