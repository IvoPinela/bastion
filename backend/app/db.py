"""Per-request Supabase client acting as the signed-in user, so RLS applies."""

from collections.abc import Iterator
from typing import Annotated

from fastapi import Depends
from supabase import Client, create_client
from supabase.lib.client_options import SyncClientOptions

from app.auth import CurrentUser, get_current_user
from app.config import Settings, get_settings


def create_user_client(settings: Settings, access_token: str) -> Client:
    """The anon key identifies the app; the user's JWT decides what is visible."""
    return create_client(
        settings.supabase_url,
        settings.supabase_anon_key.get_secret_value(),
        options=SyncClientOptions(
            headers={"Authorization": f"Bearer {access_token}"},
            auto_refresh_token=False,
            persist_session=False,
        ),
    )


def get_supabase(
    user: Annotated[CurrentUser, Depends(get_current_user)],
    settings: Annotated[Settings, Depends(get_settings)],
) -> Iterator[Client]:
    client = create_user_client(settings, user.access_token)
    try:
        yield client
    finally:
        client.postgrest.aclose()
        client.auth.close()
