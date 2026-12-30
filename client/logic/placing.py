"""From what was seen in the photo of a wall to a piece standing in the room."""

from dataclasses import replace
from uuid import UUID

from logic.furniture import Piece, is_color, new_piece

_CLOSE = 0.25
# Height in a photo (0 top, 1 bottom) where the far wall usually meets the floor.
_WALL_FOOT = 0.6
# Centimetres assumed from the wall in the photo to the camera side of the room.
_ROOM_DEPTH = 350


def _between(value: float, low: float, high: float) -> float:
    return min(max(value, low), high)


def piece_from_photo(room_id: UUID, wall: str, seen: dict) -> Piece:
    """``wall`` is the one the camera faces: its left is the left of the photo.

    Approximate, with no camera model: across the room is the middle of the box. The
    box ends at the front of the piece: the further below the line where the wall
    meets the floor, the further from the wall. Half its usual depth gives the centre.
    """
    piece = new_piece(seen["kind"], room_id)
    across = _between((seen["x1"] + seen["x2"]) / 2, 0.05, 0.95)
    foot = seen.get("floor", _WALL_FOOT)
    front = (seen["y2"] - foot) / (1 - foot) * 0.9
    away = _between(front - piece.depth / (2 * _ROOM_DEPTH), 0.1, 0.85)
    x, y, rotation = {
        "north": (across, away, 0),
        "east": (1 - away, across, 90),
        "south": (1 - across, 1 - away, 180),
        "west": (away, 1 - across, 270),
    }[wall]
    color = seen["color"].upper()
    return replace(piece, x=round(x, 4), y=round(y, 4), rotation=rotation,
                   color=color if is_color(color) else piece.color)


def same_room(a, b) -> bool:
    """Whether two rectangles of a plan (x, y, w, h) cover mostly the same floor."""
    width = min(a[0] + a[2], b[0] + b[2]) - max(a[0], b[0])
    height = min(a[1] + a[3], b[1] + b[3]) - max(a[1], b[1])
    if width <= 0 or height <= 0:
        return False
    return width * height > 0.5 * min(a[2] * a[3], b[2] * b[3])


def without_repeats(found: list[Piece], there: list[Piece]) -> list[Piece]:
    """One piece seen in two photos, or already placed, is suggested only once."""
    kept: list[Piece] = []
    for piece in found:
        if not any(
            other.kind == piece.kind
            and abs(other.x - piece.x) <= _CLOSE and abs(other.y - piece.y) <= _CLOSE
            for other in (*there, *kept)
        ):
            kept.append(piece)
    return kept
