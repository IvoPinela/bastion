"""First page of a PDF as a PNG, so a floor plan in PDF can be drawn on and read.

Needs pypdfium2, which has no Android build: without it nothing is rendered.
The backend keeps a copy of this file.
"""

import struct
import threading
import zlib

try:
    import pypdfium2
except ImportError:  # the Android app
    pypdfium2 = None

MAX_SIDE = 2000
"""Pixels of the longest side."""
MAX_PNG = 10 * 1024 * 1024
"""The upload limit, which the storage also enforces."""
_LOCK = threading.Lock()  # PDFium is not thread safe


def _png(width: int, height: int, stride: int, channels: int, pixels: bytes) -> bytes:
    def chunk(name: bytes, data: bytes) -> bytes:
        return (struct.pack(">I", len(data)) + name + data
                + struct.pack(">I", zlib.crc32(name + data)))

    colour = {1: 0, 3: 2, 4: 6}[channels]
    rows = b"".join(
        b"\0" + pixels[y * stride:y * stride + width * channels] for y in range(height))
    return (b"\x89PNG\r\n\x1a\n"
            + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, colour, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(rows, 6)) + chunk(b"IEND", b""))


def first_page_png(data: bytes) -> bytes | None:
    """None when it cannot be rendered or the picture would be too big to store."""
    if pypdfium2 is None:
        return None
    with _LOCK:
        try:
            document = pypdfium2.PdfDocument(data)
            try:
                page = document[0]
                bitmap = page.render(scale=MAX_SIDE / max(page.get_size()), rev_byteorder=True)
                png = _png(bitmap.width, bitmap.height, bitmap.stride, bitmap.n_channels,
                           bytes(bitmap.buffer))
            finally:
                document.close()
        except Exception:  # a damaged or protected file
            return None
    return png if len(png) <= MAX_PNG else None
