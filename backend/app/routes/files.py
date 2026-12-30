"""Serves Gmail-kept files to holders of a signed link.

No sign-in here: like a Supabase signed URL, the link itself is the permission.
It is only issued after Row Level Security has shown the caller the record.
"""

from typing import Annotated

from fastapi import APIRouter, Depends, HTTPException, Response

from app.config import Settings, get_settings
from app.routes.common import database
from app.services.file_links import read_token
from app.services.files import detect_type, safe_name
from app.storage import gmail_store

router = APIRouter(tags=["files"])


@router.get("/files/{token}")
def download_file(token: str, settings: Annotated[Settings, Depends(get_settings)]) -> Response:
    path = read_token(token)
    store = gmail_store(settings)
    with database():
        data = store.download(path) if store and path else None
    mime_type = detect_type(data) if data else None
    if mime_type is None:
        raise HTTPException(404, "File not found")
    name = safe_name(path.rsplit("/", 1)[-1].partition("-")[2], mime_type)
    return Response(
        data,
        media_type=mime_type,
        headers={
            "Content-Disposition": f'inline; filename="{name}"',
            "Cache-Control": "no-store",
            "X-Content-Type-Options": "nosniff",
        },
    )
