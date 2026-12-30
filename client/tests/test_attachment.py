import pytest

from attachment import (
    ALLOWED_EXTENSIONS,
    MAX_FILE_BYTES,
    AttachmentError,
    Kind,
    format_size,
    make_attachment,
)


@pytest.mark.parametrize(
    ("size", "expected"),
    [
        (0, "0 B"),
        (1023, "1023 B"),
        (1024, "1.0 KB"),
        (1536, "1.5 KB"),
        (1024 * 1024 - 1, "1.0 MB"),
        (5 * 1024 * 1024, "5.0 MB"),
        (2 * 1024**3, "2.0 GB"),
    ],
)
def test_format_size(size, expected):
    assert format_size(size) == expected


def test_format_size_rejects_negative():
    with pytest.raises(ValueError):
        format_size(-1)


def test_image_has_preview():
    attachment = make_attachment("Photo.JPG", 3, b"abc")
    assert attachment.kind is Kind.IMAGE
    assert attachment.preview == b"abc"
    assert attachment.size_label == "3 B"


@pytest.mark.parametrize("name", ["invoice.pdf", "photo.heic"])
def test_no_preview_for_pdf_and_heic(name):
    assert make_attachment(name, 3, b"abc").preview is None


def test_image_without_data_has_no_preview():
    assert make_attachment("a.png", 3, None).preview is None


@pytest.mark.parametrize("name", ["notes.txt", "noextension", "photo.jpg.exe"])
def test_unsupported_type(name):
    with pytest.raises(AttachmentError, match="Unsupported"):
        make_attachment(name, 3, b"abc")


def test_empty_file():
    with pytest.raises(AttachmentError, match="empty"):
        make_attachment("a.pdf", 0, b"")


def test_size_limit():
    assert make_attachment("a.pdf", MAX_FILE_BYTES, None).size == MAX_FILE_BYTES
    with pytest.raises(AttachmentError, match="limit"):
        make_attachment("a.pdf", MAX_FILE_BYTES + 1, None)


def test_allowed_extensions_are_all_accepted():
    for extension in ALLOWED_EXTENSIONS:
        make_attachment(f"file.{extension}", 1, None)
