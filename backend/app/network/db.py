"""Supabase client for scanners, which have no user session."""

from collections.abc import Iterator
from typing import Annotated

from fastapi import Depends
from supabase import Client, create_client
from supabase.lib.client_options import SyncClientOptions

from app.config import Settings, get_settings


def get_anon_client(
    settings: Annotated[Settings, Depends(get_settings)],
) -> Iterator[Client]:
    """Anon key only. It can do nothing beyond the token-checked scanner functions."""
    client = create_client(
        settings.supabase_url,
        settings.supabase_anon_key.get_secret_value(),
        options=SyncClientOptions(auto_refresh_token=False, persist_session=False),
    )
    try:
        yield client
    finally:
        client.postgrest.aclose()
        client.auth.close()
