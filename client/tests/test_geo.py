from logic.geo import TILE, project, tiles, view


def test_projection_and_window():
    assert project(0, 0, 0) == (TILE / 2, TILE / 2)
    zoom, left, top = view([(38.73, -9.14)], 300, 200)
    x, y = project(38.73, -9.14, zoom)
    assert zoom == 15 and (x - left, y - top) == (150, 100)
    far = [(38.7, -9.1), (41.1, -8.6)]  # Lisbon and Porto
    zoom, left, top = view(far, 300, 280)
    for point in far:
        x, y = project(*point, zoom)
        assert 0 <= x - left <= 300 and 0 <= y - top <= 280


def test_tiles_cover_the_window():
    zoom, left, top = view([(38.73, -9.14)], 300, 200)
    found = list(tiles(zoom, left, top, 300, 200))
    assert found and all(url.startswith("https://tile.openstreetmap.org/15/") for url, *_ in found)
    assert min(x for _, x, _ in found) <= 0 and max(x for _, x, _ in found) + TILE >= 300
