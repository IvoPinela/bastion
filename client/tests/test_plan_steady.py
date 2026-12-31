from logic.plan import Rect, Solid, piece_order, scene


def test_turning_by_hand_keeps_the_house_in_place():
    rects = [Rect(0.0, 0.0, 0.6, 1.0), Rect(0.59, 0.0, 0.41, 1.0)]
    middles = []
    for step in range(36):
        drawn = scene(rects, 400, 300, 1.0, yaw=step * 0.175, steady=True)
        points = [p for f in drawn.faces if f.part == "floor" for p in f.points]
        assert all(0 <= x <= 400 and 0 <= y <= 300 for f in drawn.faces for x, y in f.points)
        middles.append(tuple((max(v) + min(v)) / 2 for v in zip(*points)))
    assert all(abs(x - 200) < 1 and abs(y - middles[0][1]) < 1 for x, y in middles)


def test_the_parts_of_a_piece_are_painted_together():
    def box(x, y, tag):
        base = ((x, y), (x + 0.3, y), (x + 0.3, y + 0.3), (x, y + 0.3))
        return Solid(base, 0.0, 0.5, "#888888", tag=tag)

    solids = [box(0.1, 0.1, 0), box(0.25, 0.25, 1), box(0.3, 0.1, 0), box(0.1, 0.3, 1)]
    tags = [solids[i].tag for i in piece_order(solids)]
    assert tags in ([0, 0, 1, 1], [1, 1, 0, 0])
