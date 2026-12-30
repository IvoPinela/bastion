"""Web Mercator arithmetic for a small map made of OpenStreetMap tiles. Pure."""

import math

TILE = 256
MIN_ZOOM, MAX_ZOOM = 6, 18
ONE_PLACE_ZOOM = 15
TILE_URL = "https://tile.openstreetmap.org/{z}/{x}/{y}.png"


def project(lat: float, lon: float, zoom: int) -> tuple[float, float]:
    """Pixel position on the whole world map at this zoom."""
    size = TILE * 2**zoom
    sine = math.sin(math.radians(max(min(lat, 85.0), -85.0)))
    return (
        (lon + 180) / 360 * size,
        (0.5 - math.log((1 + sine) / (1 - sine)) / (4 * math.pi)) * size,
    )


def view(points, width: int, height: int, step: int = 0, margin: int = 40):
    """(zoom, left, top) of a window that shows every (lat, lon) point."""
    zoom = ONE_PLACE_ZOOM
    if len(points) > 1:
        for zoom in range(ONE_PLACE_ZOOM, MIN_ZOOM - 1, -1):
            xs, ys = zip(*(project(lat, lon, zoom) for lat, lon in points))
            if max(xs) - min(xs) <= width - margin and max(ys) - min(ys) <= height - margin:
                break
    zoom = max(MIN_ZOOM, min(MAX_ZOOM, zoom + step))
    xs, ys = zip(*(project(lat, lon, zoom) for lat, lon in points))
    # Zoomed in by hand, the window stays on the first point (the owner's house).
    centre_x, centre_y = (
        (xs[0], ys[0]) if step > 0 else ((min(xs) + max(xs)) / 2, (min(ys) + max(ys)) / 2)
    )
    return zoom, centre_x - width / 2, centre_y - height / 2


def tiles(zoom: int, left: float, top: float, width: int, height: int):
    """(address, x, y) of each tile that covers the window, in window pixels."""
    last = 2**zoom - 1
    for column in range(int(left // TILE), int((left + width) // TILE) + 1):
        for row in range(int(top // TILE), int((top + height) // TILE) + 1):
            if 0 <= column <= last and 0 <= row <= last:
                yield (
                    TILE_URL.format(z=zoom, x=column, y=row),
                    column * TILE - left,
                    row * TILE - top,
                )
