"""Furniture of the rooms: what can be added, where it may stand, and its shape as
simple solids. No UI imports.

A piece stands in a room. ``x`` and ``y`` are its centre, as fractions of the room.
Its sizes are centimetres, and ``rotation`` turns it clockwise by quarter turns,
starting with its back to the top wall of the plan.
"""

import math
import re
from dataclasses import dataclass, replace
from uuid import UUID

from logic.plan import Rect, Solid, shade

ROOM_HEIGHT = 230
"""Centimetres drawn as tall as a wall."""
DEFAULT_ROOM_WIDTH = 350
"""Centimetres, for a room whose width was not given."""
MIN_ROOM_WIDTH, MAX_ROOM_WIDTH = 100, 3000
MIN_SIDE, MAX_SIDE, MAX_TALL = 10, 600, 300
ROTATIONS = (0, 90, 180, 270)
_COLOR = re.compile(r"#[0-9A-Fa-f]{6}")


@dataclass(frozen=True)
class Kind:
    name: str
    width: int
    depth: int
    height: int
    color: str


KINDS = {
    "sofa": Kind("Sofa", 200, 90, 80, "#607D8B"),
    "bed": Kind("Bed", 150, 200, 95, "#5C6BC0"),
    "table": Kind("Table", 140, 85, 75, "#A1794F"),
    "chair": Kind("Chair", 45, 50, 90, "#A1794F"),
    "wardrobe": Kind("Wardrobe", 150, 60, 210, "#D7CCC8"),
    "counter": Kind("Kitchen counter", 180, 60, 90, "#FAF3E0"),
    "fridge": Kind("Fridge", 60, 65, 185, "#CFD8DC"),
    "oven": Kind("Oven and hob", 60, 60, 90, "#B0BEC5"),
    "sink": Kind("Sink", 80, 55, 90, "#FAF3E0"),
    "washer": Kind("Washing machine", 60, 60, 85, "#ECEFF1"),
    "toilet": Kind("Toilet", 40, 68, 78, "#FAFAFA"),
    "bathtub": Kind("Bathtub", 170, 72, 55, "#FAFAFA"),
    "shower": Kind("Shower", 90, 90, 200, "#ECEFF1"),
    "tv_unit": Kind("TV unit", 160, 40, 120, "#6D4C41"),
    "desk": Kind("Desk", 120, 60, 75, "#A1794F"),
    "shelf": Kind("Bookshelf", 90, 30, 180, "#A1794F"),
    "rug": Kind("Rug", 200, 140, 2, "#C62828"),
    "plant": Kind("Plant", 45, 45, 110, "#2E7D32"),
    "box": Kind("Other object", 60, 60, 60, "#90A4AE"),
}

COLORS = {
    "#FAFAFA": "White", "#FAF3E0": "Cream", "#D7CCC8": "Beige", "#C8A27A": "Light wood",
    "#6D4C41": "Dark wood", "#CFD8DC": "Silver grey", "#546E7A": "Dark grey",
    "#212121": "Black", "#C62828": "Red", "#BF6B4A": "Terracotta", "#F9C74F": "Yellow",
    "#8AAE7A": "Sage green", "#2E7D32": "Green", "#90CAF9": "Light blue",
    "#283593": "Navy blue", "#F48FB1": "Pink",
}


@dataclass(frozen=True)
class Piece:
    id: UUID | None
    room_id: UUID
    kind: str
    x: float = 0.5
    y: float = 0.5
    width: int = 60
    depth: int = 60
    height: int = 60
    rotation: int = 0
    color: str = "#90A4AE"


def new_piece(kind: str, room_id: UUID) -> Piece:
    k = KINDS[kind]
    return Piece(None, room_id, kind, 0.5, 0.5, k.width, k.depth, k.height, 0, k.color)


def is_color(text: str) -> bool:
    return bool(_COLOR.fullmatch(text))


def valid(piece: Piece) -> bool:
    return (
        piece.kind in KINDS
        and 0 <= piece.x <= 1 and 0 <= piece.y <= 1
        and MIN_SIDE <= piece.width <= MAX_SIDE and MIN_SIDE <= piece.depth <= MAX_SIDE
        and 1 <= piece.height <= MAX_TALL
        and piece.rotation in ROTATIONS
        and is_color(piece.color)
    )


def room_size(room: Rect, aspect: float, width_cm: int = 0) -> tuple[float, float]:
    """Width and depth of a room in centimetres. ``aspect`` is the width of the plan
    divided by its height, which gives the depth its proportion."""
    width = width_cm or DEFAULT_ROOM_WIDTH
    return float(width), width * room.h / (room.w * aspect)


def footprint(piece: Piece, size: tuple[float, float]) -> tuple[float, float, float, float]:
    """Left, top, width and depth in centimetres inside a room of ``size``, turned,
    shrunk when too big and moved back inside the walls."""
    room_w, room_d = size
    w, d = (piece.depth, piece.width) if piece.rotation in (90, 270) else (
        piece.width, piece.depth)
    scale = min(1.0, room_w / w, room_d / d)
    w, d = w * scale, d * scale
    left = min(max(piece.x * room_w - w / 2, 0.0), room_w - w)
    top = min(max(piece.y * room_d - d / 2, 0.0), room_d - d)
    return left, top, w, d


def placed(piece: Piece, size: tuple[float, float]) -> Piece:
    """The piece with its centre where it is really drawn."""
    left, top, w, d = footprint(piece, size)
    return replace(piece, x=round((left + w / 2) / size[0], 4),
                   y=round((top + d / 2) / size[1], 4))


def piece_at(pieces: list[Piece], size: tuple[float, float], x: float, y: float) -> Piece | None:
    """The piece under a point given in fractions of the room. Pieces standing win
    over rugs, and small ones over big ones."""
    found = []
    for piece in pieces:
        left, top, w, d = footprint(piece, size)
        if left <= x * size[0] <= left + w and top <= y * size[1] <= top + d:
            found.append((piece.kind == "rug", w * d, len(found), piece))
    return min(found)[3] if found else None


# Shapes. A part is (u0, v0, u1, v1, z0, z1, colour, tone, round): u goes across the
# piece, v from its back to its front and z up, all from 0 to 1. An empty colour
# means the colour of the piece, made darker or lighter by the tone.


def _part(u0, v0, u1, v1, z0, z1, color="", tone=1.0, round_=False):
    return u0, v0, u1, v1, z0, z1, color, tone, round_


def _legs(top: float, tone: float = 0.7) -> list:
    return [_part(u, v, u + 0.09, v + 0.11, 0, top, tone=tone)
            for u in (0.02, 0.89) for v in (0.03, 0.86)]


_BOOKS = ("#C62828", "#1565C0", "#F9A825")

PARTS = {
    "sofa": [
        _part(0, 0.22, 1, 1, 0, 0.45, tone=0.82),
        _part(0, 0, 1, 0.22, 0, 1),
        _part(0, 0.22, 0.13, 1, 0.45, 0.72, tone=0.95),
        _part(0.87, 0.22, 1, 1, 0.45, 0.72, tone=0.95),
        _part(0.14, 0.24, 0.495, 0.97, 0.45, 0.58, tone=1.18),
        _part(0.505, 0.24, 0.86, 0.97, 0.45, 0.58, tone=1.18),
    ],
    "bed": [
        _part(0, 0.06, 1, 1, 0, 0.3, "#8D6E63"),
        _part(0, 0, 1, 0.06, 0, 1, "#795548"),
        _part(0.02, 0.07, 0.98, 0.99, 0.3, 0.5, "#F5F5F5"),
        _part(0.01, 0.36, 0.99, 1, 0.5, 0.58),
        _part(0.08, 0.1, 0.46, 0.27, 0.5, 0.64, "#FFFFFF"),
        _part(0.54, 0.1, 0.92, 0.27, 0.5, 0.64, "#FFFFFF"),
    ],
    "table": [*_legs(0.9), _part(0, 0, 1, 1, 0.9, 1)],
    "chair": [*_legs(0.47), _part(0, 0, 1, 1, 0.47, 0.54),
              _part(0.02, 0, 0.98, 0.14, 0.54, 1, tone=0.9)],
    "wardrobe": [
        _part(0, 0, 1, 0.94, 0, 1),
        _part(0.02, 0.94, 0.49, 1, 0.03, 0.97, tone=1.12),
        _part(0.51, 0.94, 0.98, 1, 0.03, 0.97, tone=1.12),
    ],
    "counter": [_part(0, 0, 1, 0.94, 0, 0.93),
                _part(0, 0, 1, 1, 0.93, 1, "#8D8D8D")],
    "fridge": [
        _part(0, 0, 1, 0.93, 0, 1),
        _part(0.02, 0.93, 0.98, 1, 0.02, 0.38, tone=1.14),
        _part(0.02, 0.93, 0.98, 1, 0.41, 0.98, tone=1.14),
    ],
    "oven": [
        _part(0, 0, 1, 0.94, 0, 0.95),
        _part(0.1, 0.94, 0.9, 1, 0.18, 0.68, "#263238"),
        _part(0, 0, 1, 0.94, 0.95, 1, "#303030"),
        *[_part(u, v, u + 0.32, v + 0.32, 1, 1.02, "#757575", round_=True)
          for u in (0.12, 0.56) for v in (0.1, 0.52)],
    ],
    "sink": [
        _part(0, 0, 1, 1, 0, 0.91),
        _part(0, 0, 1, 1, 0.91, 0.97, "#ECEFF1"),
        _part(0.18, 0.28, 0.82, 0.86, 0.97, 0.98, "#90A4AE"),
        _part(0.45, 0.08, 0.55, 0.22, 0.97, 1.22, "#78909C"),
    ],
    "washer": [
        _part(0, 0, 1, 0.94, 0, 1),
        _part(0.22, 0.94, 0.78, 1, 0.18, 0.68, "#455A64"),
        _part(0.06, 0.94, 0.94, 0.98, 0.78, 0.95, "#90A4AE"),
    ],
    "toilet": [
        _part(0.22, 0.02, 0.78, 0.28, 0, 0.45, tone=0.95),
        _part(0.04, 0, 0.96, 0.28, 0.45, 1),
        _part(0.1, 0.29, 0.9, 1, 0, 0.53, round_=True),
        _part(0.14, 0.33, 0.86, 0.96, 0.53, 0.57, "#CFD8DC", round_=True),
    ],
    "bathtub": [
        _part(0, 0, 1, 1, 0, 0.92),
        _part(0.07, 0.12, 0.93, 0.88, 0.92, 0.94, "#81D4FA"),
        _part(0.02, 0.4, 0.06, 0.6, 0.92, 1.2, "#78909C"),
    ],
    "shower": [
        _part(0, 0, 1, 1, 0, 0.05),
        _part(0.3, 0.35, 0.7, 0.75, 0.05, 0.06, "#B3E5FC", round_=True),
        _part(0.46, 0, 0.54, 0.07, 0.05, 1, "#90A4AE"),
        _part(0.38, 0.07, 0.62, 0.28, 0.93, 0.98, "#78909C", round_=True),
    ],
    "tv_unit": [
        _part(0, 0, 1, 1, 0, 0.38),
        _part(0.44, 0.34, 0.56, 0.5, 0.38, 0.46, "#424242"),
        _part(0.12, 0.34, 0.88, 0.46, 0.46, 1, "#151515"),
    ],
    "desk": [
        _part(0, 0, 0.06, 1, 0, 0.93, tone=0.8),
        _part(0.94, 0, 1, 1, 0, 0.93, tone=0.8),
        _part(0, 0, 1, 1, 0.93, 1),
        _part(0.34, 0.34, 0.66, 0.4, 1, 1.32, "#263238"),
        _part(0.34, 0.42, 0.66, 0.74, 1, 1.03, "#546E7A"),
    ],
    "shelf": [
        _part(0, 0, 0.05, 1, 0, 1),
        _part(0.95, 0, 1, 1, 0, 1),
        *[_part(0.05, 0, 0.95, 1, z, z + 0.03) for z in (0.02, 0.34, 0.66, 0.97)],
        *[_part(u, 0.15, u + 0.22, 0.85, z, z + 0.2, _BOOKS[(i + j) % 3])
          for i, z in enumerate((0.05, 0.37, 0.69)) for j, u in enumerate((0.1, 0.34))],
    ],
    "rug": [_part(0, 0, 1, 1, 0, 0.7), _part(0.1, 0.12, 0.9, 0.88, 0.7, 1, tone=1.35)],
    "plant": [
        _part(0.22, 0.22, 0.78, 0.78, 0, 0.3, "#A1664A", round_=True),
        _part(0.45, 0.45, 0.55, 0.55, 0.3, 0.45, "#5D4037"),
        _part(0, 0, 1, 1, 0.45, 0.78, round_=True),
        _part(0.18, 0.18, 0.82, 0.82, 0.78, 1, tone=1.2, round_=True),
    ],
    "box": [_part(0, 0, 1, 1, 0, 1)],
}


def _turned(u: float, v: float, rotation: int) -> tuple[float, float]:
    return {0: (u, v), 90: (1 - v, u), 180: (1 - u, 1 - v), 270: (v, 1 - u)}[rotation]


def solids(piece: Piece, room: Rect, aspect: float, width_cm: int = 0) -> list[Solid]:
    """The solids of a piece, in plan fractions, ready for ``logic.plan.scene``."""
    size = room_size(room, aspect, width_cm)
    left, top, w, d = footprint(piece, size)
    result = []
    for u0, v0, u1, v1, z0, z1, color, tone, round_ in PARTS.get(piece.kind, PARTS["box"]):
        if round_:
            base = [
                ((u0 + u1) / 2 + (u1 - u0) / 2 * math.cos(math.radians(a)),
                 (v0 + v1) / 2 + (v1 - v0) / 2 * math.sin(math.radians(a)))
                for a in range(0, 360, 45)
            ]
        else:
            base = [(u0, v0), (u1, v0), (u1, v1), (u0, v1)]
        points = []
        for u, v in base:
            u, v = _turned(u, v, piece.rotation)
            points.append((room.x + (left + u * w) / size[0] * room.w,
                           room.y + (top + v * d) / size[1] * room.h))
        tall = piece.height / ROOM_HEIGHT
        result.append(Solid(
            tuple(points), z0 * tall, z1 * tall,
            shade(color or piece.color, tone), piece.kind == "rug",
        ))
    return result
