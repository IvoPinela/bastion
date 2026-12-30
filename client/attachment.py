"""Pure logic for invoice attachments. No UI imports, so it is easy to test."""

from dataclasses import dataclass
from enum import Enum
from pathlib import PurePath

# File bytes travel in one websocket message, which the web server caps at 16 MiB.
# Above that cap the session resets before this limit can be checked.
MAX_FILE_BYTES = 10 * 1024 * 1024

# Formats the Flet image control can display.
_PREVIEWABLE = {".jpg", ".jpeg", ".png", ".gif", ".webp", ".bmp"}
# Accepted photo formats without a preview (common on phone cameras).
_NOT_PREVIEWABLE = {".heic", ".heif"}

ALLOWED_EXTENSIONS = sorted(
    ext.lstrip(".") for ext in _PREVIEWABLE | _NOT_PREVIEWABLE | {".pdf"}
)


class Kind(Enum):
    IMAGE = "Image"
    PDF = "PDF document"


class AttachmentError(ValueError):
    """The selected file cannot be used. The message is safe to show to the user."""


@dataclass(frozen=True)
class Attachment:
    name: str
    size: int
    kind: Kind
    preview: bytes | None = None

    @property
    def size_label(self) -> str:
        return format_size(self.size)


def format_size(size: int) -> str:
    """Format a byte count using binary units, for example 1536 -> '1.5 KB'."""
    if size < 0:
        raise ValueError("size cannot be negative")
    if size < 1024:
        return f"{size} B"
    value = size / 1024
    for unit in ("KB", "MB"):
        # Compare the rounded value so that "1024.0 KB" is shown as "1.0 MB".
        if round(value, 1) < 1024:
            return f"{value:.1f} {unit}"
        value /= 1024
    return f"{value:.1f} GB"


def make_attachment(name: str, size: int, data: bytes | None) -> Attachment:
    """Validate a picked file and describe it.

    Raises AttachmentError for unsupported, empty or oversized files.
    """
    suffix = PurePath(name).suffix.lower()
    if suffix == ".pdf":
        kind = Kind.PDF
    elif suffix in _PREVIEWABLE | _NOT_PREVIEWABLE:
        kind = Kind.IMAGE
    else:
        raise AttachmentError("Unsupported file type. Choose a photo or a PDF.")

    if size <= 0:
        raise AttachmentError("The file is empty.")
    if size > MAX_FILE_BYTES:
        raise AttachmentError(
            f"The file is {format_size(size)}. "
            f"The limit is {format_size(MAX_FILE_BYTES)}."
        )

    preview = data if data and suffix in _PREVIEWABLE else None
    return Attachment(name=name, size=size, kind=kind, preview=preview)
