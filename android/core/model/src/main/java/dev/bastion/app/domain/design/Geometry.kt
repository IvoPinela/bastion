package dev.bastion.app.domain.design

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// Geometry of the floor plan and its isometric view, ported from the desktop's
// logic/plan.py. A room is a rectangle in fractions (0 to 1) of the plan image. The view
// morphs from the flat plan (t = 0) to an isometric dollhouse (t = 1).

/** Smallest side of a room, as a fraction of the plan. */
const val MIN_SIZE = 0.02
const val DEFAULT_ASPECT = 4.0 / 3.0
/** Vertical squeeze of the ground in the isometric view. */
const val TILT = 0.55
/** Wall heights as a fraction of the longer side of the plan. */
const val BACK_WALL = 0.15
const val FRONT_WALL = 0.035
const val FIT = 0.94
private const val EPS = 1e-6

data class Pt(val x: Double, val y: Double)

data class PlanRect(val x: Double, val y: Double, val w: Double, val h: Double) {
    fun contains(px: Double, py: Double): Boolean =
        px >= x && px <= x + w && py >= y && py <= y + h
}

/** Four decimals, rounded as Python does (on the exact binary value). */
fun round4(value: Double): Double =
    BigDecimal(value).setScale(4, RoundingMode.HALF_EVEN).toDouble()

/** The closest rectangle inside the plan, rounded to four decimals. */
fun clampRect(x: Double, y: Double, w: Double, h: Double): PlanRect {
    val cw = round4(min(max(w, MIN_SIZE), 1.0))
    val ch = round4(min(max(h, MIN_SIZE), 1.0))
    return PlanRect(round4(min(max(x, 0.0), 1.0 - cw)), round4(min(max(y, 0.0), 1.0 - ch)), cw, ch)
}

/** The room between two opposite corners, in units of a [width] by [height] plan. */
fun rectFromTaps(first: Pt, second: Pt, width: Double, height: Double): PlanRect? {
    if (width <= 0 || height <= 0) return null
    val xs = listOf(first, second).map { min(max(it.x / width, 0.0), 1.0) }.sorted()
    val ys = listOf(first, second).map { min(max(it.y / height, 0.0), 1.0) }.sorted()
    if (xs[1] - xs[0] < MIN_SIZE || ys[1] - ys[0] < MIN_SIZE) return null
    return clampRect(xs[0], ys[0], xs[1] - xs[0], ys[1] - ys[0])
}

/** Index of the room under a point, in fractions. The smallest one wins. */
fun roomAt(rects: List<PlanRect>, x: Double, y: Double): Int? =
    rects.indices.filter { rects[it].contains(x, y) }.minByOrNull { rects[it].w * rects[it].h }

/** Largest frame with this width/height ratio that fits. */
fun frameSize(aspect: Double, maxWidth: Double, maxHeight: Double): Pair<Int, Int> {
    val width = min(maxWidth, maxHeight * aspect)
    return max(1, Math.rint(width).toInt()) to max(1, Math.rint(width / aspect).toInt())
}

enum class Part { FLOOR, NORTH, WEST, SOUTH, EAST, SHADOW, SOLID }

data class Face(
    /** Index of the room in the list given to [scene]. */
    val room: Int,
    val part: Part,
    val points: List<Pt>,
    /** Already shaded colour of a [Part.SOLID] face. */
    val color: String = "",
    /** The tag of the solid, to know which piece was tapped. */
    val tag: Int = -1,
)

/** A prism standing in a room, such as a part of a piece of furniture. */
data class Solid(
    /** Corners seen from above, clockwise on the plan, in plan fractions. */
    val base: List<Pt>,
    /** Bottom and top, as fractions of the height of a room. */
    val z0: Double,
    val z1: Double,
    val color: String,
    /** Lies on the floor, like a rug: painted before everything standing on it. */
    val flat: Boolean = false,
    val tag: Int = -1,
)

data class Label(val room: Int, val x: Double, val y: Double)

/** [faces] are in painting order; [labels] sit at the centre of each floor. */
data class Scene(val faces: List<Face>, val labels: List<Label>)

/** `#RRGGBB` darker (factor below 1) or lighter (above 1). */
fun shade(color: String, factor: Double): String {
    val channels = listOf(1, 3, 5).map { color.substring(it, it + 2).toInt(16).toDouble() }
    val changed = if (factor <= 1) channels.map { it * max(factor, 0.0) }
    else channels.map { it + (255 - it) * min(factor - 1, 1.0) }
    return "#" + changed.joinToString("") {
        Math.rint(it).toInt().toString(16).uppercase().padStart(2, '0')
    }
}

private fun inside(points: List<Pt>, x: Double, y: Double): Boolean {
    var result = false
    for (i in points.indices) {
        val a = points[i]
        val b = points[(i + 1) % points.size]
        if ((a.y > y) != (b.y > y) && x < a.x + (y - a.y) * (b.x - a.x) / (b.y - a.y)) {
            result = !result
        }
    }
    return result
}

/** Index of the room whose floor or furniture is under a point of the drawing. */
fun floorAt(drawn: Scene, x: Double, y: Double): Int? = drawn.faces.lastOrNull {
    (it.part == Part.FLOOR || it.part == Part.SOLID) && inside(it.points, x, y)
}?.room

/** Tag of the solid seen at a point of the drawing. */
fun solidAt(drawn: Scene, x: Double, y: Double): Int? = drawn.faces.lastOrNull {
    it.part == Part.SOLID && it.tag >= 0 && inside(it.points, x, y)
}?.tag

/** Direction on the plan from the model to the eye: the bottom right corner. */
private val TOWARD = Pt(1.0, 1.0)

/** True when the span [a0]..[a1] is entirely farther from the eye than [b0]..[b1]. */
private fun farSide(a0: Double, a1: Double, b0: Double, b1: Double, toward: Double,
                    slack: Double = EPS): Boolean =
    when {
        toward > EPS -> a1 <= b0 + slack
        toward < -EPS -> a0 >= b1 - slack
        else -> false
    }

/**
 * Rooms marked by hand or suggested often overlap a little. Without this margin their
 * painting order would flip while the house turns.
 */
private const val ROOM_OVERLAP = 0.03

/** Rooms from the farthest to the nearest, seen from the [toward] direction. */
fun drawOrder(rects: List<PlanRect>, toward: Pt = TOWARD): List<Int> {
    fun behind(a: PlanRect, b: PlanRect) =
        farSide(a.x, a.x + a.w, b.x, b.x + b.w, toward.x, ROOM_OVERLAP) ||
            farSide(a.y, a.y + a.h, b.y, b.y + b.h, toward.y, ROOM_OVERLAP)

    val waiting = rects.indices.sortedBy {
        toward.x * (rects[it].x + rects[it].w / 2) + toward.y * (rects[it].y + rects[it].h / 2)
    }.toMutableList()
    val order = mutableListOf<Int>()
    while (waiting.isNotEmpty()) {
        val free = waiting.firstOrNull { i ->
            waiting.none { j ->
                j != i && behind(rects[j], rects[i]) && !behind(rects[i], rects[j])
            }
        } ?: waiting[0] // overlapping rooms: fall back to depth
        order += free
        waiting.remove(free)
    }
    return order
}

private class Box(s: Solid) {
    val x0 = s.base.minOf { it.x }
    val x1 = s.base.maxOf { it.x }
    val y0 = s.base.minOf { it.y }
    val y1 = s.base.maxOf { it.y }
    val z0 = s.z0
    val z1 = s.z1
}

/**
 * Painting order. A solid entirely on the far side of another one along x, y or height
 * is painted before it; flat ones always go first.
 */
fun solidOrder(solids: List<Solid>, toward: Pt = TOWARD): List<Int> {
    val boxes = solids.map { Box(it) }

    fun behind(a: Box, b: Box) =
        farSide(a.x0, a.x1, b.x0, b.x1, toward.x) ||
            farSide(a.y0, a.y1, b.y0, b.y1, toward.y) || a.z1 <= b.z0 + EPS

    val depth = Comparator<Int> { i, j ->
        fun across(k: Int) =
            toward.x * (boxes[k].x0 + boxes[k].x1) + toward.y * (boxes[k].y0 + boxes[k].y1)
        var found = (!solids[i].flat).compareTo(!solids[j].flat)
        if (found == 0) found = across(i).compareTo(across(j))
        if (found == 0) found = (solids[i].z0 + solids[i].z1).compareTo(solids[j].z0 + solids[j].z1)
        if (found == 0) found = i.compareTo(j)
        found
    }

    val count = solids.size
    val after = List(count) { mutableListOf<Int>() }
    val waits = IntArray(count)
    for (i in 0 until count) {
        for (j in 0 until count) {
            if (i == j) continue
            val first = if (solids[i].flat != solids[j].flat) solids[i].flat
            else behind(boxes[i], boxes[j]) && !behind(boxes[j], boxes[i])
            if (first) {
                after[i] += j
                waits[j]++
            }
        }
    }
    val left = (0 until count).toMutableSet()
    val order = mutableListOf<Int>()
    while (left.isNotEmpty()) {
        val free = left.filter { waits[it] == 0 }
        val chosen = free.ifEmpty { left.toList() }.minWith(depth) // no free one: a cycle
        order += chosen
        left -= chosen
        after[chosen].forEach { waits[it]-- }
    }
    return order
}

/**
 * Painting order piece by piece: the parts of one piece (same tag) stay together, so two
 * pieces that touch or overlap cannot interleave and flicker while turning.
 */
fun pieceOrder(solids: List<Solid>, toward: Pt = TOWARD): List<Int> {
    val pieces = solids.indices.groupBy { solids[it].tag }.values.toList()
    if (pieces.size < 2) return solidOrder(solids, toward)
    val boxes = pieces.map { parts ->
        val corners = parts.flatMap { solids[it].base }
        val x0 = corners.minOf { it.x }
        val x1 = corners.maxOf { it.x }
        val y0 = corners.minOf { it.y }
        val y1 = corners.maxOf { it.y }
        Solid(
            listOf(Pt(x0, y0), Pt(x1, y0), Pt(x1, y1), Pt(x0, y1)),
            parts.minOf { solids[it].z0 }, parts.maxOf { solids[it].z1 }, "#000000",
            flat = parts.all { solids[it].flat },
        )
    }
    return solidOrder(boxes, toward).flatMap { piece ->
        val parts = pieces[piece]
        solidOrder(parts.map { solids[it] }, toward).map { parts[it] }
    }
}

private fun outward(side: Part): Pt = when (side) {
    Part.NORTH -> Pt(0.0, -1.0)
    Part.WEST -> Pt(-1.0, 0.0)
    Part.EAST -> Pt(1.0, 0.0)
    else -> Pt(0.0, 1.0)
}

/** True when another room lies beyond that wall, so a tall wall there could hide it. */
fun wallHidden(rects: List<PlanRect>, index: Int, side: Part): Boolean {
    val eps = 0.011
    val room = rects[index]
    var covered = 0.0
    val across0 = max(0.0, room.x)
    val across1 = room.x + room.w
    val down0 = room.y
    val down1 = room.y + room.h
    val level = side == Part.NORTH || side == Part.SOUTH
    rects.forEachIndexed { i, other ->
        if (i == index) return@forEachIndexed
        val gap = when (side) {
            Part.NORTH -> abs(other.y + other.h - room.y)
            Part.SOUTH -> abs(room.y + room.h - other.y)
            Part.WEST -> abs(other.x + other.w - room.x)
            else -> abs(room.x + room.w - other.x)
        }
        if (gap > eps) return@forEachIndexed
        covered += if (level) max(0.0, min(across1, other.x + other.w) - max(across0, other.x))
        else max(0.0, min(down1, other.y + other.h) - max(down0, other.y))
    }
    return covered > (if (level) room.w else room.h) / 2
}

/** From 0 to 1, going a little past the end before settling. */
fun backOut(t: Double): Double {
    val v = min(max(t, 0.0), 1.0)
    if (v == 0.0 || v == 1.0) return v
    val u = v - 1
    return 1 + 2.2 * u * u * u + 1.2 * u * u
}

/** Slow start and end. */
fun ease(t: Double): Double = t * t * t * (t * (6 * t - 15) + 10)

/** An angle brought to -PI..PI. */
fun wrapAngle(angle: Double): Double = Math.IEEEremainder(angle, 2 * PI)

/**
 * Everything to draw in a [width] by [height] frame at step [t] of the change from flat
 * plan (0) to isometric view (1). [solids] maps the index of a room to what stands in it;
 * [walls] makes all heights taller or lower; [yaw] turns the model, in radians.
 */
fun scene(
    rects: List<PlanRect>,
    width: Double,
    height: Double,
    t: Double,
    solids: Map<Int, List<Solid>> = emptyMap(),
    walls: Double = 1.0,
    yaw: Double = 0.0,
    /** Keeps the size and the centre fixed, so that the house turns without wobbling. */
    steady: Boolean = false,
): Scene {
    val step = min(max(t, 0.0), 1.0)
    // The extra turn unwinds as the view goes back to the flat plan.
    val turn = wrapAngle(yaw)
    val angle = step * (PI / 4 + turn)
    val squeeze = 1 - (1 - TILT) * step
    val cos = cos(angle)
    val sin = sin(angle)
    val longer = max(width, height)
    val ceiling = BACK_WALL * longer * walls

    fun project(x: Double, y: Double, z: Double = 0.0): Pt {
        val dx = x * width - width / 2
        val dy = y * height - height / 2
        return Pt(dx * cos - dy * sin, (dx * sin + dy * cos) * squeeze - z)
    }

    /** The visible sides and the top, with their colours. */
    fun prism(solid: Solid, grow: Double): List<Pair<List<Pt>, String>> {
        val low = solid.z0 * ceiling * grow
        val high = solid.z1 * ceiling * grow
        val corners = solid.base.map { Pt(it.x * width, it.y * height) }
        val faces = mutableListOf<Pair<List<Pt>, String>>()
        for (i in corners.indices) {
            val from = corners[i]
            val to = corners[(i + 1) % corners.size]
            val length = hypot(to.x - from.x, to.y - from.y).let { if (it == 0.0) 1.0 else it }
            val nx = (to.y - from.y) / length // pointing outwards
            val ny = (from.x - to.x) / length
            if (nx * sin + ny * cos <= 1e-9) continue
            val a = solid.base[i]
            val b = solid.base[(i + 1) % solid.base.size]
            faces += listOf(
                project(a.x, a.y, low), project(b.x, b.y, low),
                project(b.x, b.y, high), project(a.x, a.y, high),
            ) to shade(solid.color, 0.73 + 0.12 * ny - 0.1 * nx)
        }
        faces += solid.base.map { project(it.x, it.y, high) } to shade(solid.color, 1.04)
        return faces
    }

    val raw = mutableListOf<Face>()
    val framed = mutableListOf<Pt>()
    val labels = mutableListOf<Label>()
    val toward = Pt(sin, cos)
    val order = drawOrder(rects, toward)
    order.forEachIndexed { rank, index ->
        val r = rects[index]
        val a = Pt(r.x, r.y)
        val b = Pt(r.x + r.w, r.y)
        val c = Pt(r.x + r.w, r.y + r.h)
        val d = Pt(r.x, r.y + r.h)
        val floor = listOf(a, b, c, d).map { project(it.x, it.y) }
        raw += Face(index, Part.FLOOR, floor)
        framed += floor
        if (step > 0) {
            val ends = listOf(
                Triple(Part.NORTH, a, b), Triple(Part.WEST, d, a),
                Triple(Part.EAST, b, c), Triple(Part.SOUTH, c, d),
            )
            val far = mutableListOf<Pair<Double, Face>>()
            val near = mutableListOf<Face>()
            for ((part, start, end) in ends) {
                // Above zero the wall is between the eye and the room.
                val facing = outward(part).x * sin + outward(part).y * cos
                var share = FRONT_WALL
                if (facing < 0 && !wallHidden(rects, index, part)) {
                    // It grows gently as it turns away, instead of jumping.
                    share += (BACK_WALL - FRONT_WALL) * min(-facing / 0.3, 1.0)
                }
                val z = share * longer * walls * backOut(step)
                val points = listOf(
                    project(start.x, start.y), project(end.x, end.y),
                    project(end.x, end.y, z), project(start.x, start.y, z),
                )
                framed += points
                val face = Face(index, part, points)
                if (facing > 1e-9) near += face else far += round6(facing) to face
            }
            // The back wall first, the ones seen from the side over its ends.
            raw += far.sortedBy { it.first }.map { it.second }
            val inside = solids[index].orEmpty()
            // Furniture pops up once the walls are on their way, far rooms first.
            val delay = 0.3 + 0.3 * rank / order.size
            val grow = backOut((step - delay) / (1 - delay))
            if (inside.isNotEmpty() && grow > 0) {
                for (solid in inside) {
                    if (!solid.flat && solid.z0 < 0.02) { // a soft shadow on the floor
                        val dx = 3.0 * grow / width
                        val dy = 4.0 * grow / height
                        raw += Face(index, Part.SHADOW, solid.base.map {
                            project(
                                min(max(it.x + dx, r.x), r.x + r.w),
                                min(max(it.y + dy, r.y), r.y + r.h),
                            )
                        })
                    }
                }
                for (i in pieceOrder(inside, toward)) {
                    raw += prism(inside[i], grow).map { (points, color) ->
                        Face(index, Part.SOLID, points, color, inside[i].tag)
                    }
                }
            }
            raw += near
        }
        // Turned, the name moves to the front of the room, away from the furniture.
        val lower = if (solids[index].isNullOrEmpty()) 0.0 else 0.36 * step
        val front = if (angle == 0.0) Pt(0.0, 1.0)
        else Pt(sin(angle) * sqrt(2.0), cos(angle) * sqrt(2.0))
        val at = project(
            r.x + r.w * (0.5 + lower * front.x * 0.7),
            r.y + r.h * (0.5 + lower * front.y * 0.7),
        )
        labels += Label(index, at.x, at.y)
    }

    // At t = 0 the frame is exactly the image; it then zooms onto the rooms.
    var scale = 1.0
    var centreX = 0.0
    var centreY = 0.0
    if (framed.isNotEmpty() && step > 0) {
        val maxX = framed.maxOf { it.x }
        val minX = framed.minOf { it.x }
        val maxY = framed.maxOf { it.y }
        val minY = framed.minOf { it.y }
        var spanX = maxX - minX
        var spanY = maxY - minY
        // Once turned by hand the size stays put: measured on the circle the plan
        // sweeps, not on its outline, which changes with every degree.
        val still = if (steady) 1.0 else min(abs(turn) / 0.35, 1.0)
        var axis: Pt? = null
        if (still > 0) {
            val ground = rects.flatMap { r ->
                listOf(r.x, r.x + r.w).flatMap { x ->
                    listOf(r.y, r.y + r.h).map { y -> Pt(x * width, y * height) }
                }
            }
            val middleX = (ground.maxOf { it.x } + ground.minOf { it.x }) / 2
            val middleY = (ground.maxOf { it.y } + ground.minOf { it.y }) / 2
            val across = 2 * ground.maxOf { hypot(it.x - middleX, it.y - middleY) }
            if (steady) {
                spanX = across
                spanY = across * squeeze + ceiling
                val dx = middleX - width / 2
                val dy = middleY - height / 2
                axis = Pt(dx * cos - dy * sin, (dx * sin + dy * cos) * squeeze - ceiling / 2)
            } else {
                spanX += max(across - spanX, 0.0) * still
                spanY += max(across * squeeze + ceiling - spanY, 0.0) * still
            }
        }
        val fit = FIT * min(width / spanX, height / spanY)
        scale = 1 + (fit - 1) * step
        centreX = (axis?.x ?: ((maxX + minX) / 2)) * step
        centreY = (axis?.y ?: ((maxY + minY) / 2)) * step
    }

    fun place(p: Pt) =
        Pt((p.x - centreX) * scale + width / 2, (p.y - centreY) * scale + height / 2)

    return Scene(
        raw.map { face -> face.copy(points = face.points.map(::place)) },
        labels.map {
            val p = place(Pt(it.x, it.y))
            Label(it.room, p.x, p.y)
        },
    )
}

private fun round6(value: Double): Double =
    BigDecimal(value).setScale(6, RoundingMode.HALF_EVEN).toDouble()
