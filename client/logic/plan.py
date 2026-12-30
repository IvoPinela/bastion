"""Geometry of the floor plan and its isometric view. No UI imports.

A room is a rectangle in fractions (0 to 1) of the plan image, so it stays in place
at any screen size. The view morphs from the flat plan (``t=0``) to an isometric
dollhouse (``t=1``): rotate 45 degrees, tilt, and raise the walls.
"""

import math
import struct
import zlib
from dataclasses import dataclass

MIN_SIZE = 0.02
"""Smallest side of a room, as a fraction of the plan."""
DEFAULT_ASPECT = 4 / 3
TILT = 0.55
"""Vertical squeeze of the ground in the isometric view."""
BACK_WALL = 0.13
FRONT_WALL = 0.035
"""Wall heights as a fraction of the longer side of the plan. Front walls are low
so the inside of every room stays visible."""
FIT = 0.94


@dataclass(frozen=True)
class Rect:
    x: float
    y: float
    w: float
    h: float

    def contains(self, x: float, y: float) -> bool:
        return self.x <= x <= self.x + self.w and self.y <= y <= self.y + self.h


def clamp_rect(x: float, y: float, w: float, h: float) -> Rect:
    """The closest rectangle inside the plan, rounded to four decimals."""
    w = round(min(max(w, MIN_SIZE), 1.0), 4)
    h = round(min(max(h, MIN_SIZE), 1.0), 4)
    x = round(min(max(x, 0.0), 1.0 - w), 4)
    y = round(min(max(y, 0.0), 1.0 - h), 4)
    return Rect(x, y, w, h)


def rect_from_taps(
    first: tuple[float, float], second: tuple[float, float], width: float, height: float
) -> Rect | None:
    """The room between two opposite corners, given in pixels of a ``width`` by
    ``height`` plan. None when the two taps are too close to make a room."""
    if width <= 0 or height <= 0:
        return None
    xs = sorted(min(max(p[0] / width, 0.0), 1.0) for p in (first, second))
    ys = sorted(min(max(p[1] / height, 0.0), 1.0) for p in (first, second))
    if xs[1] - xs[0] < MIN_SIZE or ys[1] - ys[0] < MIN_SIZE:
        return None
    return clamp_rect(xs[0], ys[0], xs[1] - xs[0], ys[1] - ys[0])


def room_at(rects: list[Rect], x: float, y: float) -> int | None:
    """Index of the room under a point, in fractions. The smallest one wins."""
    found = [i for i, r in enumerate(rects) if r.contains(x, y)]
    return min(found, key=lambda i: rects[i].w * rects[i].h) if found else None


def frame_size(aspect: float, max_width: float, max_height: float) -> tuple[int, int]:
    """Largest frame with this width/height ratio that fits."""
    width = min(max_width, max_height * aspect)
    return max(1, round(width)), max(1, round(width / aspect))


# Image size


def _exif_rotated(segment: bytes) -> bool:
    """True when the Exif orientation swaps width and height."""
    if not segment.startswith(b"Exif\x00\x00"):
        return False
    tiff = segment[6:]
    order = {b"II": "<", b"MM": ">"}.get(tiff[:2])
    if order is None:
        return False
    try:
        start = struct.unpack(order + "I", tiff[4:8])[0]
        for i in range(struct.unpack(order + "H", tiff[start:start + 2])[0]):
            entry = tiff[start + 2 + 12 * i:start + 14 + 12 * i]
            if struct.unpack(order + "H", entry[:2])[0] == 0x0112:
                return struct.unpack(order + "H", entry[8:10])[0] in (5, 6, 7, 8)
    except struct.error:
        return False
    return False


def _jpeg_size(data: bytes) -> tuple[int, int] | None:
    i, rotated = 2, False
    while i + 9 < len(data) and data[i] == 0xFF:
        marker = data[i + 1]
        if marker == 0xFF:
            i += 1
            continue
        length = struct.unpack(">H", data[i + 2:i + 4])[0]
        if marker == 0xE1:
            rotated = rotated or _exif_rotated(data[i + 4:i + 2 + length])
        if 0xC0 <= marker <= 0xCF and marker not in (0xC4, 0xC8, 0xCC):
            height, width = struct.unpack(">HH", data[i + 5:i + 9])
            return (height, width) if rotated else (width, height)
        i += 2 + length
    return None


def image_size(data: bytes) -> tuple[int, int] | None:
    """Width and height as displayed, for PNG, JPEG, GIF, BMP and WebP."""
    size = None
    if data.startswith(b"\x89PNG\r\n\x1a\n") and len(data) >= 24:
        size = struct.unpack(">II", data[16:24])
    elif data.startswith(b"\xff\xd8"):
        size = _jpeg_size(data)
    elif data[:6] in (b"GIF87a", b"GIF89a") and len(data) >= 10:
        size = struct.unpack("<HH", data[6:10])
    elif data.startswith(b"BM") and len(data) >= 26:
        width, height = struct.unpack("<ii", data[18:26])
        size = width, abs(height)
    elif data[:4] == b"RIFF" and data[8:12] == b"WEBP" and len(data) >= 30:
        kind = data[12:16]
        if kind == b"VP8 ":
            size = tuple(v & 0x3FFF for v in struct.unpack("<HH", data[26:30]))
        elif kind == b"VP8L":
            bits = struct.unpack("<I", data[21:25])[0]
            size = (bits & 0x3FFF) + 1, ((bits >> 14) & 0x3FFF) + 1
        elif kind == b"VP8X":
            size = tuple(int.from_bytes(data[i:i + 3], "little") + 1 for i in (24, 27))
    if not size or size[0] <= 0 or size[1] <= 0:
        return None
    return size[0], size[1]


# Isometric view


@dataclass(frozen=True)
class Face:
    room: int
    """Index of the room in the list given to ``scene``."""
    part: str
    """"floor", "north", "west", "south" or "east"."""
    points: tuple[tuple[float, float], ...]


@dataclass(frozen=True)
class Scene:
    faces: tuple[Face, ...]
    """In painting order: what comes later covers what came before."""
    labels: tuple[tuple[int, float, float], ...]
    """(room, x, y) of the centre of each floor."""


def draw_order(rects: list[Rect]) -> list[int]:
    """Rooms from the farthest to the nearest, seen from the bottom right corner."""
    eps = 1e-6

    def behind(a: Rect, b: Rect) -> bool:
        return a.x + a.w <= b.x + eps or a.y + a.h <= b.y + eps

    waiting = sorted(
        range(len(rects)),
        key=lambda i: rects[i].x + rects[i].w / 2 + rects[i].y + rects[i].h / 2,
    )
    order: list[int] = []
    while waiting:
        free = next(
            (i for i in waiting if not any(
                j != i and behind(rects[j], rects[i]) and not behind(rects[i], rects[j])
                for j in waiting
            )),
            waiting[0],  # overlapping rooms: fall back to depth
        )
        order.append(free)
        waiting.remove(free)
    return order


def scene(rects: list[Rect], width: float, height: float, t: float) -> Scene:
    """Everything to draw in a ``width`` by ``height`` frame at step ``t`` of the
    change from flat plan (0) to isometric view (1)."""
    t = min(max(t, 0.0), 1.0)
    angle = t * math.pi / 4
    squeeze = 1 - (1 - TILT) * t
    cos, sin = math.cos(angle), math.sin(angle)
    longer = max(width, height)

    def project(x: float, y: float, z: float = 0.0) -> tuple[float, float]:
        dx, dy = x * width - width / 2, y * height - height / 2
        return dx * cos - dy * sin, (dx * sin + dy * cos) * squeeze - z

    raw: list[tuple[int, str, list[tuple[float, float]]]] = []
    labels = []
    for index in draw_order(rects):
        r = rects[index]
        a, b = (r.x, r.y), (r.x + r.w, r.y)
        c, d = (r.x + r.w, r.y + r.h), (r.x, r.y + r.h)
        raw.append((index, "floor", [project(*p) for p in (a, b, c, d)]))
        if t > 0:
            for part, start, end, share in (
                ("north", a, b, BACK_WALL), ("west", d, a, BACK_WALL),
                ("east", b, c, FRONT_WALL), ("south", c, d, FRONT_WALL),
            ):
                z = share * longer * t
                raw.append((index, part, [
                    project(*start), project(*end), project(*end, z), project(*start, z),
                ]))
        labels.append((index, *project(r.x + r.w / 2, r.y + r.h / 2)))

    # At t=0 the frame is exactly the image; it then zooms onto the rooms.
    scale, centre_x, centre_y = 1.0, 0.0, 0.0
    points = [p for _, _, face in raw for p in face]
    if points and t > 0:
        xs, ys = [p[0] for p in points], [p[1] for p in points]
        span_x, span_y = max(xs) - min(xs), max(ys) - min(ys)
        fit = FIT * min(width / span_x, height / span_y)
        scale = 1 + (fit - 1) * t
        centre_x = (max(xs) + min(xs)) / 2 * t
        centre_y = (max(ys) + min(ys)) / 2 * t

    def place(x: float, y: float) -> tuple[float, float]:
        return (x - centre_x) * scale + width / 2, (y - centre_y) * scale + height / 2

    return Scene(
        tuple(Face(i, part, tuple(place(*p) for p in face)) for i, part, face in raw),
        tuple((i, *place(x, y)) for i, x, y in labels),
    )


def ease(t: float) -> float:
    """Slow start and end."""
    return t * t * (3 - 2 * t)


# Demo drawing


def demo_plan_png(rects: list[Rect], width: int = 600, height: int = 450) -> bytes:
    """A simple black and white plan with these rooms, as PNG, for the demo."""
    rows = [bytearray(b"\xfa" * width) for _ in range(height)]

    def fill(x0: int, y0: int, x1: int, y1: int, shade: int) -> None:
        x0, x1 = max(x0, 0), min(x1, width)
        for row in rows[max(y0, 0):min(y1, height)]:
            row[x0:x1] = bytes([shade]) * max(x1 - x0, 0)

    wall, door = 4, 36
    for r in rects:
        x0, y0 = round(r.x * width), round(r.y * height)
        x1, y1 = round((r.x + r.w) * width), round((r.y + r.h) * height)
        for box in ((x0, y0, x1, y0 + wall), (x0, y1 - wall, x1, y1),
                    (x0, y0, x0 + wall, y1), (x1 - wall, y0, x1, y1)):
            fill(*box, 0x33)
        middle = (x0 + x1) // 2
        fill(middle - door // 2, y1 - wall, middle + door // 2, y1, 0xFA)

    def chunk(kind: bytes, body: bytes) -> bytes:
        return struct.pack(">I", len(body)) + kind + body + struct.pack(
            ">I", zlib.crc32(kind + body))

    pixels = b"".join(b"\x00" + bytes(row) for row in rows)
    return (
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 0, 0, 0, 0))
        + chunk(b"IDAT", zlib.compress(pixels, 9))
        + chunk(b"IEND", b"")
    )
