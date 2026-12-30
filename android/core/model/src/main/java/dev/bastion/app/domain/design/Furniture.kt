package dev.bastion.app.domain.design

import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// Furniture of the rooms, ported from the desktop's logic/furniture.py. A piece stands in
// a room: x and y are its centre as fractions of the room, its sizes are centimetres, and
// rotation turns it clockwise by quarter turns, starting with its back to the top wall.

/** Centimetres drawn as tall as a wall. */
const val ROOM_HEIGHT = 230
/** Centimetres, for a room whose width was not given. */
const val DEFAULT_ROOM_WIDTH = 350
const val MIN_ROOM_WIDTH = 100
const val MAX_ROOM_WIDTH = 3000
const val MIN_SIDE = 10
const val MAX_SIDE = 600
const val MAX_TALL = 300
val ROTATIONS = listOf(0, 90, 180, 270)
private val COLOR = Regex("#[0-9A-Fa-f]{6}")

enum class FurnitureKind(
    val wire: String,
    val width: Int,
    val depth: Int,
    val height: Int,
    val color: String,
) {
    SOFA("sofa", 200, 90, 80, "#607D8B"),
    BED("bed", 150, 200, 95, "#5C6BC0"),
    TABLE("table", 140, 85, 75, "#A1794F"),
    CHAIR("chair", 45, 50, 90, "#A1794F"),
    WARDROBE("wardrobe", 150, 60, 210, "#D7CCC8"),
    COUNTER("counter", 180, 60, 90, "#FAF3E0"),
    FRIDGE("fridge", 60, 65, 185, "#CFD8DC"),
    OVEN("oven", 60, 60, 90, "#B0BEC5"),
    SINK("sink", 80, 55, 90, "#FAF3E0"),
    WASHER("washer", 60, 60, 85, "#ECEFF1"),
    TOILET("toilet", 40, 68, 78, "#FAFAFA"),
    BATHTUB("bathtub", 170, 72, 55, "#FAFAFA"),
    SHOWER("shower", 90, 90, 200, "#ECEFF1"),
    TV_UNIT("tv_unit", 160, 40, 120, "#6D4C41"),
    DESK("desk", 120, 60, 75, "#A1794F"),
    SHELF("shelf", 90, 30, 180, "#A1794F"),
    RUG("rug", 200, 140, 2, "#C62828"),
    PLANT("plant", 45, 45, 110, "#2E7D32"),
    BOX("box", 60, 60, 60, "#90A4AE");

    companion object {
        fun of(wire: String): FurnitureKind? = entries.firstOrNull { it.wire == wire }
    }
}

data class Piece(
    val id: String?,
    val roomId: String,
    val kind: FurnitureKind,
    val x: Double = 0.5,
    val y: Double = 0.5,
    val width: Int = 60,
    val depth: Int = 60,
    val height: Int = 60,
    val rotation: Int = 0,
    val color: String = "#90A4AE",
)

fun newPiece(kind: FurnitureKind, roomId: String) =
    Piece(null, roomId, kind, 0.5, 0.5, kind.width, kind.depth, kind.height, 0, kind.color)

fun isColor(text: String): Boolean = COLOR.matches(text)

fun validPiece(piece: Piece): Boolean =
    piece.x in 0.0..1.0 && piece.y in 0.0..1.0 &&
        piece.width in MIN_SIDE..MAX_SIDE && piece.depth in MIN_SIDE..MAX_SIDE &&
        piece.height in 1..MAX_TALL && piece.rotation in ROTATIONS && isColor(piece.color)

/** Width and depth of a room in centimetres. */
data class RoomSize(val width: Double, val depth: Double)

/** [aspect] is the width of the plan divided by its height. */
fun roomSize(room: PlanRect, aspect: Double, widthCm: Int = 0): RoomSize {
    val width = if (widthCm != 0) widthCm else DEFAULT_ROOM_WIDTH
    return RoomSize(width.toDouble(), width * room.h / (room.w * aspect))
}

/** Left, top, width and depth in centimetres inside a room. */
data class Footprint(val left: Double, val top: Double, val w: Double, val d: Double)

/** Turned, shrunk when too big and moved back inside the walls. */
fun footprint(piece: Piece, size: RoomSize): Footprint {
    val turned = piece.rotation == 90 || piece.rotation == 270
    var w = (if (turned) piece.depth else piece.width).toDouble()
    var d = (if (turned) piece.width else piece.depth).toDouble()
    val scale = minOf(1.0, size.width / w, size.depth / d)
    w *= scale
    d *= scale
    val left = min(max(piece.x * size.width - w / 2, 0.0), size.width - w)
    val top = min(max(piece.y * size.depth - d / 2, 0.0), size.depth - d)
    return Footprint(left, top, w, d)
}

/** The piece with its centre where it is really drawn. */
fun placed(piece: Piece, size: RoomSize): Piece {
    val f = footprint(piece, size)
    return piece.copy(
        x = round4((f.left + f.w / 2) / size.width).coerceIn(0.0, 1.0),
        y = round4((f.top + f.d / 2) / size.depth).coerceIn(0.0, 1.0),
    )
}

/**
 * The piece under a point given in fractions of the room. Pieces standing win over rugs,
 * and small ones over big ones.
 */
fun pieceAt(pieces: List<Piece>, size: RoomSize, x: Double, y: Double): Piece? =
    pieces.filter {
        val f = footprint(it, size)
        x * size.width >= f.left && x * size.width <= f.left + f.w &&
            y * size.depth >= f.top && y * size.depth <= f.top + f.d
    }.minWithOrNull(
        compareBy<Piece> { it.kind == FurnitureKind.RUG }
            .thenBy { footprint(it, size).let { f -> f.w * f.d } },
    )

// Shapes. u goes across the piece, v from its back to its front and z up, all from 0 to
// 1. An empty colour means the colour of the piece, made darker or lighter by the tone.

internal data class Block(
    val u0: Double, val v0: Double, val u1: Double, val v1: Double,
    val z0: Double, val z1: Double,
    val color: String, val tone: Double, val round: Boolean,
)

private fun part(
    u0: Number, v0: Number, u1: Number, v1: Number, z0: Number, z1: Number,
    color: String = "", tone: Double = 1.0, round: Boolean = false,
) = Block(
    u0.toDouble(), v0.toDouble(), u1.toDouble(), v1.toDouble(), z0.toDouble(), z1.toDouble(),
    color, tone, round,
)

private fun legs(top: Double, tone: Double = 0.7): List<Block> =
    listOf(0.02, 0.89).flatMap { u ->
        listOf(0.03, 0.86).map { v -> part(u, v, u + 0.09, v + 0.11, 0, top, tone = tone) }
    }

private val BOOKS = listOf("#C62828", "#1565C0", "#F9A825")

internal val PARTS: Map<FurnitureKind, List<Block>> = mapOf(
    FurnitureKind.SOFA to listOf(
        part(0, 0.22, 1, 1, 0, 0.45, tone = 0.82),
        part(0, 0, 1, 0.22, 0, 1),
        part(0, 0.22, 0.13, 1, 0.45, 0.72, tone = 0.95),
        part(0.87, 0.22, 1, 1, 0.45, 0.72, tone = 0.95),
        part(0.14, 0.24, 0.495, 0.97, 0.45, 0.58, tone = 1.18),
        part(0.505, 0.24, 0.86, 0.97, 0.45, 0.58, tone = 1.18),
    ),
    FurnitureKind.BED to listOf(
        part(0, 0.06, 1, 1, 0, 0.3, "#8D6E63"),
        part(0, 0, 1, 0.06, 0, 1, "#795548"),
        part(0.02, 0.07, 0.98, 0.99, 0.3, 0.5, "#F5F5F5"),
        part(0.01, 0.36, 0.99, 1, 0.5, 0.58),
        part(0.08, 0.1, 0.46, 0.27, 0.5, 0.64, "#FFFFFF"),
        part(0.54, 0.1, 0.92, 0.27, 0.5, 0.64, "#FFFFFF"),
    ),
    FurnitureKind.TABLE to legs(0.9) + part(0, 0, 1, 1, 0.9, 1),
    FurnitureKind.CHAIR to legs(0.47) + listOf(
        part(0, 0, 1, 1, 0.47, 0.54),
        part(0.02, 0, 0.98, 0.14, 0.54, 1, tone = 0.9),
    ),
    FurnitureKind.WARDROBE to listOf(
        part(0, 0, 1, 0.94, 0, 1),
        part(0.02, 0.94, 0.49, 1, 0.03, 0.97, tone = 1.12),
        part(0.51, 0.94, 0.98, 1, 0.03, 0.97, tone = 1.12),
    ),
    FurnitureKind.COUNTER to listOf(
        part(0, 0, 1, 0.94, 0, 0.93),
        part(0, 0, 1, 1, 0.93, 1, "#8D8D8D"),
    ),
    FurnitureKind.FRIDGE to listOf(
        part(0, 0, 1, 0.93, 0, 1),
        part(0.02, 0.93, 0.98, 1, 0.02, 0.38, tone = 1.14),
        part(0.02, 0.93, 0.98, 1, 0.41, 0.98, tone = 1.14),
    ),
    FurnitureKind.OVEN to listOf(
        part(0, 0, 1, 0.94, 0, 0.95),
        part(0.1, 0.94, 0.9, 1, 0.18, 0.68, "#263238"),
        part(0, 0, 1, 0.94, 0.95, 1, "#303030"),
    ) + listOf(0.12, 0.56).flatMap { u ->
        listOf(0.1, 0.52).map { v ->
            part(u, v, u + 0.32, v + 0.32, 1, 1.02, "#757575", round = true)
        }
    },
    FurnitureKind.SINK to listOf(
        part(0, 0, 1, 1, 0, 0.91),
        part(0, 0, 1, 1, 0.91, 0.97, "#ECEFF1"),
        part(0.18, 0.28, 0.82, 0.86, 0.97, 0.98, "#90A4AE"),
        part(0.45, 0.08, 0.55, 0.22, 0.97, 1.22, "#78909C"),
    ),
    FurnitureKind.WASHER to listOf(
        part(0, 0, 1, 0.94, 0, 1),
        part(0.22, 0.94, 0.78, 1, 0.18, 0.68, "#455A64"),
        part(0.06, 0.94, 0.94, 0.98, 0.78, 0.95, "#90A4AE"),
    ),
    FurnitureKind.TOILET to listOf(
        part(0.22, 0.02, 0.78, 0.28, 0, 0.45, tone = 0.95),
        part(0.04, 0, 0.96, 0.28, 0.45, 1),
        part(0.1, 0.29, 0.9, 1, 0, 0.53, round = true),
        part(0.14, 0.33, 0.86, 0.96, 0.53, 0.57, "#CFD8DC", round = true),
    ),
    FurnitureKind.BATHTUB to listOf(
        part(0, 0, 1, 1, 0, 0.92),
        part(0.07, 0.12, 0.93, 0.88, 0.92, 0.94, "#81D4FA"),
        part(0.02, 0.4, 0.06, 0.6, 0.92, 1.2, "#78909C"),
    ),
    FurnitureKind.SHOWER to listOf(
        part(0, 0, 1, 1, 0, 0.05),
        part(0.3, 0.35, 0.7, 0.75, 0.05, 0.06, "#B3E5FC", round = true),
        part(0.46, 0, 0.54, 0.07, 0.05, 1, "#90A4AE"),
        part(0.38, 0.07, 0.62, 0.28, 0.93, 0.98, "#78909C", round = true),
    ),
    FurnitureKind.TV_UNIT to listOf(
        part(0, 0, 1, 1, 0, 0.38),
        part(0.44, 0.34, 0.56, 0.5, 0.38, 0.46, "#424242"),
        part(0.12, 0.34, 0.88, 0.46, 0.46, 1, "#151515"),
    ),
    FurnitureKind.DESK to listOf(
        part(0, 0, 0.06, 1, 0, 0.93, tone = 0.8),
        part(0.94, 0, 1, 1, 0, 0.93, tone = 0.8),
        part(0, 0, 1, 1, 0.93, 1),
        part(0.34, 0.34, 0.66, 0.4, 1, 1.32, "#263238"),
        part(0.34, 0.42, 0.66, 0.74, 1, 1.03, "#546E7A"),
    ),
    FurnitureKind.SHELF to listOf(
        part(0, 0, 0.05, 1, 0, 1),
        part(0.95, 0, 1, 1, 0, 1),
    ) + listOf(0.02, 0.34, 0.66, 0.97).map { z -> part(0.05, 0, 0.95, 1, z, z + 0.03) } +
        listOf(0.05, 0.37, 0.69).flatMapIndexed { i, z ->
            listOf(0.1, 0.34).mapIndexed { j, u ->
                part(u, 0.15, u + 0.22, 0.85, z, z + 0.2, BOOKS[(i + j) % 3])
            }
        },
    FurnitureKind.RUG to listOf(
        part(0, 0, 1, 1, 0, 0.7),
        part(0.1, 0.12, 0.9, 0.88, 0.7, 1, tone = 1.35),
    ),
    FurnitureKind.PLANT to listOf(
        part(0.22, 0.22, 0.78, 0.78, 0, 0.3, "#A1664A", round = true),
        part(0.45, 0.45, 0.55, 0.55, 0.3, 0.45, "#5D4037"),
        part(0, 0, 1, 1, 0.45, 0.78, round = true),
        part(0.18, 0.18, 0.82, 0.82, 0.78, 1, tone = 1.2, round = true),
    ),
    FurnitureKind.BOX to listOf(part(0, 0, 1, 1, 0, 1)),
)

private fun turned(u: Double, v: Double, rotation: Int): Pt = when (rotation) {
    90 -> Pt(1 - v, u)
    180 -> Pt(1 - u, 1 - v)
    270 -> Pt(v, 1 - u)
    else -> Pt(u, v)
}

/** The solids of a piece, in plan fractions, ready for [scene]. */
fun solidsOf(piece: Piece, room: PlanRect, aspect: Double, widthCm: Int = 0): List<Solid> {
    val size = roomSize(room, aspect, widthCm)
    val f = footprint(piece, size)
    val tall = piece.height.toDouble() / ROOM_HEIGHT
    return PARTS.getValue(piece.kind).map { p ->
        val base = if (p.round) {
            (0 until 360 step 45).map { a ->
                val radians = Math.toRadians(a.toDouble())
                Pt(
                    (p.u0 + p.u1) / 2 + (p.u1 - p.u0) / 2 * cos(radians),
                    (p.v0 + p.v1) / 2 + (p.v1 - p.v0) / 2 * sin(radians),
                )
            }
        } else {
            listOf(Pt(p.u0, p.v0), Pt(p.u1, p.v0), Pt(p.u1, p.v1), Pt(p.u0, p.v1))
        }
        val points = base.map {
            val at = turned(it.x, it.y, piece.rotation)
            Pt(
                room.x + (f.left + at.x * f.w) / size.width * room.w,
                room.y + (f.top + at.y * f.d) / size.depth * room.h,
            )
        }
        Solid(
            points, p.z0 * tall, p.z1 * tall,
            shade(p.color.ifEmpty { piece.color }, p.tone), piece.kind == FurnitureKind.RUG,
        )
    }
}

private val WHOLE = PlanRect(0.0, 0.0, 1.0, 1.0)

/**
 * One room alone, in a frame with the proportions of the room. The tag of a solid face is
 * the position of its piece in [pieces].
 */
fun roomScene(
    widthCm: Int,
    pieces: List<Piece>,
    width: Double,
    height: Double,
    t: Double,
    yaw: Double = 0.0,
): Scene {
    val roomWidth = if (widthCm != 0) widthCm.toDouble() else roomSize(WHOLE, 1.0).width
    val aspect = width / height
    val inside = pieces.flatMapIndexed { i, piece ->
        solidsOf(piece, WHOLE, aspect, roomWidth.toInt()).map { it.copy(tag = i) }
    }
    // The same proportion between heights and floor as in the whole plan.
    val walls = 0.58 * ROOM_HEIGHT * width / (roomWidth * BACK_WALL * max(width, height))
    return scene(listOf(WHOLE), width, height, t, mapOf(0 to inside), min(walls, 3.0), yaw)
}
