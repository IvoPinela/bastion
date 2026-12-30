"""Where invoice files go: Gmail when configured, else Supabase Storage."""

from typing import Annotated

from fastapi import Depends
from supabase import Client

from app.config import Settings, get_settings
from app.db import get_supabase
from app.services.file_links import make_token
from app.services.gmail_files import GmailFiles

BUCKET = "attachments"
REMOVE_BATCH = 100


class SupabaseFiles:
    def __init__(self, db: Client):
        self.db = db

    def upload(self, path: str, data: bytes, mime_type: str, title: str = "") -> None:
        self.db.storage.from_(BUCKET).upload(path, data, {"content-type": mime_type})

    def remove(self, paths: list[str]) -> None:
        for start in range(0, len(paths), REMOVE_BATCH):
            self.db.storage.from_(BUCKET).remove(paths[start : start + REMOVE_BATCH])

    def download(self, path: str) -> bytes | None:
        return self.db.storage.from_(BUCKET).download(path)

    def link(self, path: str, seconds: int) -> str:
        return self.db.storage.from_(BUCKET).create_signed_url(path, seconds)["signedURL"]


class GmailStore(GmailFiles):
    def link(self, path: str, seconds: int) -> str:
        """Relative to the API's address; see ``routes/files.py``."""
        return f"/files/{make_token(path, seconds)}"


def gmail_store(settings: Settings) -> GmailStore | None:
    if not settings.uses_gmail:
        return None
    return GmailStore(settings.gmail_address, settings.gmail_app_password.get_secret_value())


def get_files(
    db: Annotated[Client, Depends(get_supabase)],
    settings: Annotated[Settings, Depends(get_settings)],
) -> SupabaseFiles | GmailStore:
    return gmail_store(settings) or SupabaseFiles(db)


Files = Annotated[SupabaseFiles | GmailStore, Depends(get_files)]
