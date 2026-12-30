"""Shared pieces of the data routes.

Every query runs with the caller's JWT, so Row Level Security decides what is
visible and writable. The checks here only turn its refusals into clear answers.
"""

from collections.abc import Callable, Iterator
from contextlib import contextmanager
from typing import Annotated
from uuid import UUID

import httpx
from fastapi import Depends, HTTPException, status
from postgrest import APIError
from storage3.exceptions import StorageApiError
from supabase import Client

from app.auth import CurrentUser, get_current_user
from app.db import get_supabase
from app.services.gmail_files import GmailError

UserDb = Annotated[Client, Depends(get_supabase)]
User = Annotated[CurrentUser, Depends(get_current_user)]

PAGE_SIZE = 1000  # PostgREST's default row limit
FORBIDDEN = "Not allowed for this house"
UNAVAILABLE = "The database is unavailable"

CONSTRAINT_ERRORS = {
    "23505": (409, "That name already exists"),
    "23503": (422, "The room or material does not belong to this house"),
}


def _translate(error: APIError, known: dict[str, tuple[int, str]]) -> HTTPException:
    """The database's own message is never passed on to the caller."""
    code = error.code or ""
    if code in known:
        return HTTPException(*known[code])
    if code == "42501":
        return HTTPException(status.HTTP_403_FORBIDDEN, FORBIDDEN)
    if code.startswith(("22", "23")):  # data exception, constraint violation
        return HTTPException(422, "The data was rejected")
    return HTTPException(status.HTTP_503_SERVICE_UNAVAILABLE, UNAVAILABLE)


@contextmanager
def database(known: dict[str, tuple[int, str]] | None = None) -> Iterator[None]:
    try:
        yield
    except APIError as error:
        raise _translate(error, {**CONSTRAINT_ERRORS, **(known or {})}) from None
    except StorageApiError as error:
        if str(error.status) == "403":
            raise HTTPException(status.HTTP_403_FORBIDDEN, FORBIDDEN) from None
        raise HTTPException(503, "File storage is unavailable") from None
    except GmailError as error:
        raise HTTPException(503, str(error)) from None
    except httpx.HTTPError:
        raise HTTPException(status.HTTP_503_SERVICE_UNAVAILABLE, UNAVAILABLE) from None


def one(rows: list[dict], what: str) -> dict:
    """RLS hides rows rather than refusing, so no row means not found or not allowed."""
    if not rows:
        raise HTTPException(status.HTTP_404_NOT_FOUND, f"{what} not found")
    return rows[0]


def every(query: Callable) -> list[dict]:
    """All rows of a query, fetched page by page. ``query`` builds a new request."""
    rows: list[dict] = []
    while True:
        page = query().range(len(rows), len(rows) + PAGE_SIZE - 1).execute().data
        rows += page
        if len(page) < PAGE_SIZE:
            return rows


def require_role(db: Client, house_id: UUID, user: CurrentUser, *roles: str) -> None:
    """Used before removing stored files, which cannot be undone."""
    rows = (
        db.table("house_members")
        .select("role")
        .eq("house_id", str(house_id))
        .eq("user_id", str(user.id))
        .execute()
        .data
    )
    if one(rows, "House")["role"] not in roles:
        raise HTTPException(status.HTTP_403_FORBIDDEN, FORBIDDEN)
