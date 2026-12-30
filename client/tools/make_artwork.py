"""Draw the Bastion icon and splash images: a fortified house.

Original artwork drawn from rectangles and one triangle, standard library only.
Run from anywhere: python client/tools/make_artwork.py
"""

import struct
import zlib
from pathlib import Path

ASSETS = Path(__file__).resolve().parents[1] / "assets"
SIZE = 1024
SAMPLES = 4  # per axis, for smooth sloped edges

TEAL = (0, 105, 92)
WHITE = (255, 255, 255)
LIGHT_TEAL = (128, 203, 196)

# The glyph stays inside the central 60%, so adaptive icon masks and the
# Android 12 splash circle do not crop it. Rectangles are (x0, y0, x1, y1).
WALLS = [
    (262, 470, 762, 790),  # house
    (222, 320, 342, 790),  # left tower
    (682, 320, 802, 790),  # right tower
    # Merlons on both towers.
    (222, 262, 262, 320),
    (302, 262, 342, 320),
    (682, 262, 722, 320),
    (762, 262, 802, 320),
]
ROOF = ((342, 470), (512, 330), (682, 470))
DOOR = (452, 640, 572, 790)
ARCH = (512, 640, 60)  # centre x, centre y, radius


def _in_rect(x, y, rect):
    x0, y0, x1, y1 = rect
    return x0 <= x < x1 and y0 <= y < y1


def _in_triangle(x, y, points):
    signs = []
    for (ax, ay), (bx, by) in zip(points, points[1:] + points[:1]):
        signs.append((bx - ax) * (y - ay) - (by - ay) * (x - ax))
    return all(s >= 0 for s in signs) or all(s <= 0 for s in signs)


def inside_glyph(x, y):
    cx, cy, radius = ARCH
    if _in_rect(x, y, DOOR) or (y < cy and (x - cx) ** 2 + (y - cy) ** 2 < radius**2):
        return False
    return any(_in_rect(x, y, r) for r in WALLS) or _in_triangle(x, y, ROOF)


def _coverage():
    """Fraction of each pixel covered by the glyph, row by row."""
    offsets = [(i + 0.5) / SAMPLES for i in range(SAMPLES)]
    rows = []
    for py in range(SIZE):
        row = [0.0] * SIZE
        if 260 <= py < 792:
            for px in range(220, 804):
                hits = sum(inside_glyph(px + dx, py + dy) for dy in offsets for dx in offsets)
                row[px] = hits / SAMPLES**2
        rows.append(row)
    return rows


def _write_png(path, rows):
    """rows: lists of RGBA byte strings."""

    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))

    raw = b"".join(b"\x00" + b"".join(row) for row in rows)
    header = struct.pack(">IIBBBBB", SIZE, SIZE, 8, 6, 0, 0, 0)
    path.write_bytes(
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", header)
        + chunk(b"IDAT", zlib.compress(raw, 9))
        + chunk(b"IEND", b"")
    )


def main():
    ASSETS.mkdir(exist_ok=True)
    coverage = _coverage()
    # Opaque icon: white glyph on teal.
    icon = [
        [bytes([*(round(t + (w - t) * a) for t, w in zip(TEAL, WHITE)), 255]) for a in row]
        for row in coverage
    ]
    _write_png(ASSETS / "icon.png", icon)
    # Transparent splash glyphs, one per theme.
    for name, color in (("splash.png", TEAL), ("splash_dark.png", LIGHT_TEAL)):
        _write_png(ASSETS / name, [[bytes([*color, round(255 * a)]) for a in row] for row in coverage])


if __name__ == "__main__":
    main()
