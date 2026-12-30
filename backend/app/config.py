"""Settings, read from the environment and the repository's ``.env`` file."""

from functools import lru_cache
from pathlib import Path

import jwt
from pydantic import Field, SecretStr, field_validator
from pydantic_settings import BaseSettings, SettingsConfigDict

ENV_FILE = Path(__file__).resolve().parents[2] / ".env"
LOCAL_HOSTS = ("http://localhost", "http://127.0.0.1")


class Settings(BaseSettings):
    model_config = SettingsConfigDict(
        env_file=ENV_FILE,
        env_file_encoding="utf-8-sig",  # PowerShell 5.1 may write a BOM
        extra="ignore",
        hide_input_in_errors=True,
    )

    supabase_url: str
    supabase_anon_key: SecretStr
    # Both set: invoice files go to this mailbox instead of Supabase Storage.
    gmail_address: str = ""
    gmail_app_password: SecretStr = SecretStr("")
    # Home Assistant for one house (specification 008). The token stays here.
    # A folder synced with a drive, for a tidy second copy of tenant files.
    drive_folder: str = Field("", validation_alias="BASTION_DRIVE_FOLDER")
    ha_url: str = ""
    ha_token: SecretStr = SecretStr("")
    ha_house_id: str = ""

    # Idealista's official Search API (developers.idealista.com), optional.
    idealista_api_key: SecretStr = SecretStr("")
    idealista_api_secret: SecretStr = SecretStr("")
    idealista_monthly_limit: int = 100

    @field_validator("gmail_app_password")
    @classmethod
    def _drop_spaces(cls, value: SecretStr) -> SecretStr:
        return SecretStr("".join(value.get_secret_value().split()))  # Google shows groups

    @property
    def uses_gmail(self) -> bool:
        return bool(self.gmail_address.strip() and self.gmail_app_password.get_secret_value())

    @field_validator("supabase_url")
    @classmethod
    def _require_https(cls, value: str) -> str:
        value = value.strip().rstrip("/")
        local = any(value == host or value.startswith(f"{host}:") for host in LOCAL_HOSTS)
        if not (value.startswith("https://") or local):
            raise ValueError("SUPABASE_URL must use https (http only for localhost)")
        return value

    @field_validator("supabase_anon_key")
    @classmethod
    def _refuse_privileged_key(cls, value: SecretStr) -> SecretStr:
        key = value.get_secret_value()
        if not key:
            raise ValueError("SUPABASE_ANON_KEY is empty")
        role = None
        if key.startswith("eyJ"):  # legacy JWT-style key
            try:
                role = jwt.decode(key, options={"verify_signature": False}).get("role")
            except jwt.PyJWTError:
                raise ValueError("SUPABASE_ANON_KEY is not a valid key") from None
        if key.startswith("sb_secret_") or role == "service_role":
            raise ValueError("a secret/service_role key bypasses RLS; use the anon key")
        return value

    @property
    def issuer(self) -> str:
        return f"{self.supabase_url}/auth/v1"

    @property
    def jwks_url(self) -> str:
        return f"{self.issuer}/.well-known/jwks.json"


@lru_cache
def get_settings() -> Settings:
    return Settings()
