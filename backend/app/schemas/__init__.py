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
    LineKind,
)
from app.schemas.houses import (
    HouseCreate,
    HouseRead,
    MaterialCreate,
    MaterialRead,
    MemberRead,
    MemberRole,
    RoomCreate,
    RoomRead,
)
from app.schemas.summary import SummaryRead

__all__ = [
    "AttachmentRead",
    "ExpenseCreate",
    "ExpenseLineCreate",
    "ExpenseLineRead",
    "ExpenseRead",
    "HouseCreate",
    "HouseRead",
    "LineKind",
    "MaterialCreate",
    "MaterialRead",
    "MemberRead",
    "MemberRole",
    "RoomCreate",
    "RoomRead",
    "SummaryRead",
]
