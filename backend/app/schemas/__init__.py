"""API schemas, mirroring specs/001-mvp-obra/data-model.md.

``*Create`` models are request bodies; ``*Read`` models are responses. The house
of a new record comes from the URL, never from the body. Money is returned as a
JSON string so that clients do not lose precision.
"""

from app.schemas.expenses import (
    AttachmentRead,
    ExpenseCreate,
    ExpenseLineCreate,
    ExpenseLineRead,
    ExpenseRead,
    ExpenseUpdate,
    LineKind,
    SignedUrlRead,
)
from app.schemas.houses import (
    HouseCreate,
    HouseRead,
    HouseUpdate,
    MaterialCreate,
    MaterialRead,
    MemberRead,
    MemberRole,
    RoomCreate,
    RoomRead,
    RoomUpdate,
)
from app.schemas.summary import SummaryRead

__all__ = [
    "AttachmentRead",
    "ExpenseCreate",
    "ExpenseLineCreate",
    "ExpenseLineRead",
    "ExpenseRead",
    "ExpenseUpdate",
    "HouseCreate",
    "HouseRead",
    "HouseUpdate",
    "LineKind",
    "MaterialCreate",
    "MaterialRead",
    "MemberRead",
    "MemberRole",
    "RoomCreate",
    "RoomRead",
    "RoomUpdate",
    "SignedUrlRead",
    "SummaryRead",
]
