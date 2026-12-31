"""Geometry of the floor plan and its isometric view. No UI imports.

A room is a rectangle in fractions (0 to 1) of the plan image, so it stays in place
at any screen size. The view morphs from the flat plan (``t=0``) to an isometric
dollhouse (``t=1``): rotate 45 degrees, tilt, raise the walls, and then let the
furniture grow in each room.

At first the camera looks from the bottom right corner of the plan. ``yaw`` turns the
model further, so which walls and sides are near the eye follows from the angle.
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
BACK_WALL = 0.15
FRONT_WALL = 0.035
"""Wall heights as a fraction of the longer side of the plan. Front walls, and walls
with another room behind them, are low so the inside of every room stays visible."""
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
    """"floor", "north", "west", "south", "east", "shadow" or "solid"."""
    points: tuple[tuple[float, float], ...]
    color: str = ""
    """Already shaded colour of a "solid" face."""
    tag: int = -1
    """The ``tag`` of the solid, to know which piece was tapped."""


@dataclass(frozen=True)
class Solid:
    """A prism standing in a room, such as a part of a piece of furniture."""

    base: tuple[tuple[float, float], ...]
    """Corners seen from above, clockwise on the plan, in plan fractions."""
    z0: float
    z1: float
    """Bottom and top, as fractions of the height of a room."""
    color: str
    flat: bool = False
    """Lies on the floor, like a rug: painted before everything standing on it."""
    tag: int = -1


def shade(color: str, factor: float) -> str:
    """``#RRGGBB`` darker (factor below 1) or lighter (above 1)."""
    channels = [int(color[i:i + 2], 16) for i in (1, 3, 5)]
    if factor <= 1:
        channels = [c * max(factor, 0) for c in channels]
    else:
        channels = [c + (255 - c) * min(factor - 1, 1) for c in channels]
    return "#" + "".join(f"{round(c):02X}" for c in channels)


@dataclass(frozen=True)
class Scene:
    faces: tuple[Face, ...]
    """In painting order: what comes later covers what came before."""
    labels: tuple[tuple[int, float, float], ...]
    """(room, x, y) of the centre of each floor."""


def _inside(points, x: float, y: float) -> bool:
    inside = False
    for (ax, ay), (bx, by) in zip(points, points[1:] + points[:1]):
        if (ay > y) != (by > y) and x < ax + (y - ay) * (bx - ax) / (by - ay):
            inside = not inside
    return inside


def floor_at(drawn: "Scene", x: float, y: float) -> int | None:
    """Index of the room whose floor or furniture is under a point of the drawing."""
    for face in reversed(drawn.faces):
        if face.part in ("floor", "solid") and _inside(face.points, x, y):
            return face.room
    return None


def solid_at(drawn: "Scene", x: float, y: float) -> int | None:
    """Tag of the solid seen at a point of the drawing."""
    for face in reversed(drawn.faces):
        if face.part == "solid" and face.tag >= 0 and _inside(face.points, x, y):
            return face.tag
    return None


_TOWARD = (1.0, 1.0)
"""Direction on the plan from the model to the eye: the bottom right corner."""


def _far_side(a: tuple[float, float], b: tuple[float, float], toward: float) -> bool:
    """True when the span ``a`` is entirely farther from the eye than ``b``."""
    eps = 1e-6
    if toward > eps:
        return a[1] <= b[0] + eps
    if toward < -eps:
        return a[0] >= b[1] - eps
    return False


# Rooms marked by hand or suggested often overlap a little. Without this margin their
# painting order would flip while the house turns.
_ROOM_OVERLAP = 0.03


def draw_order(rects: list[Rect], toward: tuple[float, float] = _TOWARD) -> list[int]:
    """Rooms from the farthest to the nearest, seen from the ``toward`` direction."""

    def behind(a: Rect, b: Rect) -> bool:
        # Shrinking the farther room gives the margin to the comparison.
        return (_far_side((a.x, a.x + a.w - _ROOM_OVERLAP), (b.x, b.x + b.w), toward[0])
                if toward[0] > 0 else
                _far_side((a.x + _ROOM_OVERLAP, a.x + a.w), (b.x, b.x + b.w), toward[0])) or (
                _far_side((a.y, a.y + a.h - _ROOM_OVERLAP), (b.y, b.y + b.h), toward[1])
                if toward[1] > 0 else
                _far_side((a.y + _ROOM_OVERLAP, a.y + a.h), (b.y, b.y + b.h), toward[1]))

    waiting = sorted(
        range(len(rects)),
        key=lambda i: (toward[0] * (rects[i].x + rects[i].w / 2)
                       + toward[1] * (rects[i].y + rects[i].h / 2)),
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


def _bounds(solid: Solid) -> tuple[tuple[float, float], ...]:
    xs, ys = [p[0] for p in solid.base], [p[1] for p in solid.base]
    return (min(xs), max(xs)), (min(ys), max(ys)), (solid.z0, solid.z1)


def solid_order(solids: list[Solid], toward: tuple[float, float] = _TOWARD) -> list[int]:
    """Painting order. A solid entirely on the far side of another one along x, y or
    height is painted before it; flat ones always go first."""
    eps = 1e-6
    boxes = [_bounds(s) for s in solids]

    def behind(a: int, b: int) -> bool:
        return (_far_side(boxes[a][0], boxes[b][0], toward[0])
                or _far_side(boxes[a][1], boxes[b][1], toward[1])
                or boxes[a][2][1] <= boxes[b][2][0] + eps)

    def depth(i: int) -> tuple:
        return (not solids[i].flat, sum(toward[k] * sum(boxes[i][k]) for k in range(2)),
                solids[i].z0 + solids[i].z1)

    count = len(solids)
    after: list[list[int]] = [[] for _ in range(count)]
    waits = [0] * count
    for i in range(count):
        for j in range(count):
            if i == j:
                continue
            if solids[i].flat != solids[j].flat:
                first = solids[i].flat
            else:
                first = behind(i, j) and not behind(j, i)
            if first:
                after[i].append(j)
                waits[j] += 1
    left = set(range(count))
    order: list[int] = []
    while left:
        free = [i for i in left if not waits[i]]
        chosen = min(free or left, key=lambda i: (depth(i), i))  # "left": a cycle
        order.append(chosen)
        left.remove(chosen)
        for j in after[chosen]:
            waits[j] -= 1
    return order


def piece_order(solids: list[Solid], toward: tuple[float, float] = _TOWARD) -> list[int]:
    """Painting order piece by piece: the parts of one piece (same tag) stay together,
    so two pieces that touch or overlap cannot interleave and flicker while turning."""
    pieces: dict[int, list[int]] = {}
    for i, solid in enumerate(solids):
        pieces.setdefault(solid.tag, []).append(i)
    groups = list(pieces.values())
    if len(groups) < 2:
        return solid_order(solids, toward)
    boxes = []
    for parts in groups:
        xs = [p[0] for i in parts for p in solids[i].base]
        ys = [p[1] for i in parts for p in solids[i].base]
        boxes.append(Solid(
            ((min(xs), min(ys)), (max(xs), min(ys)), (max(xs), max(ys)), (min(xs), max(ys))),
            min(solids[i].z0 for i in parts), max(solids[i].z1 for i in parts), "#000000",
            flat=all(solids[i].flat for i in parts)))
    order: list[int] = []
    for group in solid_order(boxes, toward):
        parts = groups[group]
        order += [parts[i] for i in solid_order([solids[p] for p in parts], toward)]
    return order


_OUTWARD = {"north": (0, -1), "west": (-1, 0), "east": (1, 0), "south": (0, 1)}


def wall_hidden(rects: list[Rect], index: int, side: str) -> bool:
    """True when another room lies beyond that wall, so a tall wall there could
    hide it."""
    eps = 0.011
    room = rects[index]
    covered = 0.0
    across = max(0.0, room.x), room.x + room.w
    down = room.y, room.y + room.h
    for i, other in enumerate(rects):
        if i == index:
            continue
        touching = {
            "north": abs(other.y + other.h - room.y),
            "south": abs(room.y + room.h - other.y),
            "west": abs(other.x + other.w - room.x),
            "east": abs(room.x + room.w - other.x),
        }[side] <= eps
        if not touching:
            continue
        if side in ("north", "south"):
            covered += max(0.0, min(across[1], other.x + other.w) - max(across[0], other.x))
        else:
            covered += max(0.0, min(down[1], other.y + other.h) - max(down[0], other.y))
    return covered > (room.w if side in ("north", "south") else room.h) / 2


def back_out(t: float) -> float:
    """From 0 to 1, going a little past the end before settling."""
    t = min(max(t, 0.0), 1.0)
    if t in (0.0, 1.0):
        return t
    u = t - 1
    return 1 + 2.2 * u ** 3 + 1.2 * u ** 2


def scene(rects: list[Rect], width: float, height: float, t: float,
          solids: dict[int, list[Solid]] | None = None, walls: float = 1.0,
          yaw: float = 0.0, steady: bool = False) -> Scene:
    """Everything to draw in a ``width`` by ``height`` frame at step ``t`` of the
    change from flat plan (0) to isometric view (1). ``solids`` maps the index of a
    room to what stands in it; ``walls`` makes all heights taller or lower; ``yaw``
    turns the model, in radians. ``steady`` keeps the size and the centre fixed, so
    that the house turns without wobbling."""
    t = min(max(t, 0.0), 1.0)
    # The extra turn unwinds as the view goes back to the flat plan.
    yaw = math.remainder(yaw, math.tau)
    angle = t * (math.pi / 4 + yaw)
    squeeze = 1 - (1 - TILT) * t
    cos, sin = math.cos(angle), math.sin(angle)
    longer = max(width, height)
    ceiling = BACK_WALL * longer * walls

    def project(x: float, y: float, z: float = 0.0) -> tuple[float, float]:
        dx, dy = x * width - width / 2, y * height - height / 2
        return dx * cos - dy * sin, (dx * sin + dy * cos) * squeeze - z

    def prism(solid: Solid, grow: float) -> list[tuple[list, str]]:
        """The visible sides and the top, with their colours."""
        low, high = solid.z0 * ceiling * grow, solid.z1 * ceiling * grow
        corners = [(x * width, y * height) for x, y in solid.base]
        faces = []
        for i, (ax, ay) in enumerate(corners):
            bx, by = corners[(i + 1) % len(corners)]
            length = math.hypot(bx - ax, by - ay) or 1.0
            nx, ny = (by - ay) / length, (ax - bx) / length  # pointing outwards
            if nx * sin + ny * cos <= 1e-9:
                continue
            a, b = solid.base[i], solid.base[(i + 1) % len(solid.base)]
            faces.append((
                [project(*a, low), project(*b, low), project(*b, high), project(*a, high)],
                shade(solid.color, 0.73 + 0.12 * ny - 0.1 * nx),
            ))
        faces.append(([project(*p, high) for p in solid.base], shade(solid.color, 1.04)))
        return faces

    raw: list[tuple[int, str, list[tuple[float, float]], str, int]] = []
    framed: list[tuple[float, float]] = []
    labels = []
    toward = (sin, cos)
    order = draw_order(rects, toward)
    for rank, index in enumerate(order):
        r = rects[index]
        a, b = (r.x, r.y), (r.x + r.w, r.y)
        c, d = (r.x + r.w, r.y + r.h), (r.x, r.y + r.h)
        floor = [project(*p) for p in (a, b, c, d)]
        raw.append((index, "floor", floor, "", -1))
        framed += floor
        if t > 0:
            ends = {"north": (a, b), "west": (d, a), "east": (b, c), "south": (c, d)}
            far, near = [], []
            for part, (start, end) in ends.items():
                # Above zero the wall is between the eye and the room.
                facing = _OUTWARD[part][0] * sin + _OUTWARD[part][1] * cos
                share = FRONT_WALL
                if facing < 0 and not wall_hidden(rects, index, part):
                    # It grows gently as it turns away, instead of jumping.
                    share += (BACK_WALL - FRONT_WALL) * min(-facing / 0.3, 1.0)
                z = share * longer * walls * back_out(t)
                points = [project(*start), project(*end),
                          project(*end, z), project(*start, z)]
                framed.extend(points)
                face = (index, part, points, "", -1)
                if facing > 1e-9:
                    near.append(face)
                else:
                    far.append((round(facing, 6), face))
            # The back wall first, the ones seen from the side over its ends.
            raw += [face for _, face in sorted(far, key=lambda item: item[0])]
            inside = (solids or {}).get(index, [])
            # Furniture pops up once the walls are on their way, far rooms first.
            delay = 0.3 + 0.3 * rank / len(order)
            grow = back_out((t - delay) / (1 - delay))
            if inside and grow > 0:
                for solid in inside:
                    if not solid.flat and solid.z0 < 0.02:  # a soft shadow on the floor
                        dx, dy = 3.0 * grow / width, 4.0 * grow / height
                        raw.append((index, "shadow", [
                            project(min(max(x + dx, r.x), r.x + r.w),
                                    min(max(y + dy, r.y), r.y + r.h))
                            for x, y in solid.base], "", -1))
                for i in piece_order(inside, toward):
                    raw += [(index, "solid", points, color, inside[i].tag)
                            for points, color in prism(inside[i], grow)]
            raw += near
        # Turned, the name moves to the front of the room, away from the furniture.
        lower = 0.36 * t if solids and solids.get(index) else 0.0
        front = (math.sin(angle) * math.sqrt(2), math.cos(angle) * math.sqrt(2))
        if not angle:
            front = (0.0, 1.0)
        labels.append((index, *project(
            r.x + r.w * (0.5 + lower * front[0] * 0.7),
            r.y + r.h * (0.5 + lower * front[1] * 0.7))))

    # At t=0 the frame is exactly the image; it then zooms onto the rooms.
    scale, centre_x, centre_y = 1.0, 0.0, 0.0
    if framed and t > 0:
        xs, ys = [p[0] for p in framed], [p[1] for p in framed]
        span_x, span_y = max(xs) - min(xs), max(ys) - min(ys)
        # Once turned by hand the size stays put: measured on the circle the plan
        # sweeps, not on its outline, which changes with every degree.
        still = 1.0 if steady else min(abs(yaw) / 0.35, 1.0)
        axis = None
        if still:
            ground = [(x * width, y * height) for r in rects
                      for x in (r.x, r.x + r.w) for y in (r.y, r.y + r.h)]
            middle = tuple((max(v) + min(v)) / 2 for v in zip(*ground))
            across = 2 * max(math.dist(middle, p) for p in ground)
            if steady:
                span_x, span_y = across, across * squeeze + ceiling
                dx, dy = middle[0] - width / 2, middle[1] - height / 2
                axis = (dx * cos - dy * sin, (dx * sin + dy * cos) * squeeze - ceiling / 2)
            else:
                span_x += max(across - span_x, 0.0) * still
                span_y += max(across * squeeze + ceiling - span_y, 0.0) * still
        fit = FIT * min(width / span_x, height / span_y)
        scale = 1 + (fit - 1) * t
        centre_x = (axis[0] if axis else (max(xs) + min(xs)) / 2) * t
        centre_y = (axis[1] if axis else (max(ys) + min(ys)) / 2) * t

    def place(x: float, y: float) -> tuple[float, float]:
        return (x - centre_x) * scale + width / 2, (y - centre_y) * scale + height / 2

    return Scene(
        tuple(Face(i, part, tuple(place(*p) for p in face), color, tag)
              for i, part, face, color, tag in raw),
        tuple((i, *place(x, y)) for i, x, y in labels),
    )


def ease(t: float) -> float:
    """Slow start and end."""
    return t * t * t * (t * (6 * t - 15) + 10)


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
