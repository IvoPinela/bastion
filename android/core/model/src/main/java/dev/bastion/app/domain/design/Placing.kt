package dev.bastion.app.domain.design

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// From what was seen in the photo of a wall to a piece standing in the room, ported from
// the desktop's logic/placing.py.

private const val CLOSE = 0.25
/** Height in a photo (0 top, 1 bottom) where the far wall usually meets the floor. */
private const val WALL_FOOT = 0.6
/** Centimetres assumed from the wall in the photo to the camera side of the room. */
private const val ROOM_DEPTH = 350

/** What the model saw in a photo; the box is in fractions of the picture. */
data class SeenPiece(
    val wall: Wall,
    val kind: FurnitureKind,
    val color: String,
    val x1: Double,
    val y1: Double,
    val x2: Double,
    val y2: Double,
    /** Height where the wall meets the floor, when the model said it. */
    val floor: Double? = null,
)

/** A room the model saw on the plan. */
data class SeenRoom(val name: String, val x: Double, val y: Double, val w: Double, val h: Double) {
    val rect get() = PlanRect(x, y, w, h)
}

private fun between(value: Double, low: Double, high: Double) = min(max(value, low), high)

/**
 * The wall is the one the camera faces: its left is the left of the photo. Approximate,
 * with no camera model.
 */
fun pieceFromPhoto(roomId: String, seen: SeenPiece): Piece {
    val piece = newPiece(seen.kind, roomId)
    val across = between((seen.x1 + seen.x2) / 2, 0.05, 0.95)
    val foot = seen.floor ?: WALL_FOOT
    val front = (seen.y2 - foot) / (1 - foot) * 0.9
    val away = between(front - piece.depth.toDouble() / (2 * ROOM_DEPTH), 0.1, 0.85)
    val (x, y, rotation) = when (seen.wall) {
        Wall.NORTH -> Triple(across, away, 0)
        Wall.EAST -> Triple(1 - away, across, 90)
        Wall.SOUTH -> Triple(1 - across, 1 - away, 180)
        Wall.WEST -> Triple(away, 1 - across, 270)
    }
    val color = seen.color.uppercase()
    return piece.copy(
        x = round4(x), y = round4(y), rotation = rotation,
        color = if (isColor(color)) color else piece.color,
    )
}

/** Whether two rectangles of a plan cover mostly the same floor. */
fun sameRoom(a: PlanRect, b: PlanRect): Boolean {
    val width = min(a.x + a.w, b.x + b.w) - max(a.x, b.x)
    val height = min(a.y + a.h, b.y + b.h) - max(a.y, b.y)
    if (width <= 0 || height <= 0) return false
    return width * height > 0.5 * min(a.w * a.h, b.w * b.h)
}

/** One piece seen in two photos, or already placed, is suggested only once. */
fun withoutRepeats(found: List<Piece>, there: List<Piece>): List<Piece> {
    val kept = mutableListOf<Piece>()
    for (piece in found) {
        val known = (there + kept).any {
            it.kind == piece.kind &&
                abs(it.x - piece.x) <= CLOSE && abs(it.y - piece.y) <= CLOSE
        }
        if (!known) kept += piece
    }
    return kept
}

/** Rooms not yet on the plan. A plan without written names gives "Room": the place counts. */
fun newRooms(seen: List<SeenRoom>, there: List<PlanRoom>): List<SeenRoom> {
    val known = there.map { it.name.lowercase() }.toSet()
    return seen.filter { room ->
        room.name.lowercase() !in known && there.none { sameRoom(room.rect, it.rect) }
    }
}
