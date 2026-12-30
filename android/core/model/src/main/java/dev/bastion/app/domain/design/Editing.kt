package dev.bastion.app.domain.design

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** What a finger holds when it drags a room. */
enum class Handle { MOVE, TOP_LEFT, TOP_RIGHT, BOTTOM_RIGHT, BOTTOM_LEFT }

/**
 * The handle of [rect] under a point. All values are in the units of a [width] by [height]
 * plan; [reach] is how far from a corner still counts. Null when the point misses.
 */
fun handleAt(rect: PlanRect, x: Double, y: Double, width: Double, height: Double,
             reach: Double): Handle? {
    val left = rect.x * width
    val top = rect.y * height
    val right = (rect.x + rect.w) * width
    val bottom = (rect.y + rect.h) * height
    // In a small room the corners must leave a middle to move it by.
    val rx = min(reach, (right - left) / 3)
    val ry = min(reach, (bottom - top) / 3)
    fun near(cx: Double, cy: Double, inX: Double, inY: Double): Boolean {
        val dx = x - cx
        val dy = y - cy
        val limitX = if (dx * inX > 0) rx else reach
        val limitY = if (dy * inY > 0) ry else reach
        return abs(dx) <= limitX && abs(dy) <= limitY
    }
    return when {
        near(right, bottom, -1.0, -1.0) -> Handle.BOTTOM_RIGHT
        near(left, top, 1.0, 1.0) -> Handle.TOP_LEFT
        near(right, top, -1.0, 1.0) -> Handle.TOP_RIGHT
        near(left, bottom, 1.0, -1.0) -> Handle.BOTTOM_LEFT
        x in left..right && y in top..bottom -> Handle.MOVE
        else -> null
    }
}

/** [rect] after dragging [handle] by ([dx], [dy]) plan fractions, kept inside the plan. */
fun dragRoom(rect: PlanRect, handle: Handle, dx: Double, dy: Double): PlanRect {
    if (handle == Handle.MOVE) return clampRect(rect.x + dx, rect.y + dy, rect.w, rect.h)
    var x0 = rect.x
    var y0 = rect.y
    var x1 = rect.x + rect.w
    var y1 = rect.y + rect.h
    if (handle == Handle.TOP_LEFT || handle == Handle.BOTTOM_LEFT) {
        x0 = max(0.0, min(x0 + dx, x1 - MIN_SIZE))
    } else {
        x1 = min(1.0, max(x1 + dx, x0 + MIN_SIZE))
    }
    if (handle == Handle.TOP_LEFT || handle == Handle.TOP_RIGHT) {
        y0 = max(0.0, min(y0 + dy, y1 - MIN_SIZE))
    } else {
        y1 = min(1.0, max(y1 + dy, y0 + MIN_SIZE))
    }
    return clampRect(x0, y0, x1 - x0, y1 - y0)
}

const val MAX_ZOOM = 6.0

/** The view of a frame: a point p of the content is shown at p * zoom + offset. */
data class Viewport(val zoom: Double = 1.0, val offsetX: Double = 0.0, val offsetY: Double = 0.0) {
    fun toContent(x: Double, y: Double) = Pt((x - offsetX) / zoom, (y - offsetY) / zoom)

    /**
     * Zooms by [factor] around the point ([cx], [cy]) of the screen and then pans. The
     * content never leaves a gap in the [width] by [height] frame.
     */
    fun transformed(cx: Double, cy: Double, panX: Double, panY: Double, factor: Double,
                    width: Double, height: Double): Viewport {
        val next = (zoom * factor).coerceIn(1.0, MAX_ZOOM)
        val x = cx - (cx - offsetX) * next / zoom + panX
        val y = cy - (cy - offsetY) * next / zoom + panY
        return Viewport(
            next,
            x.coerceIn(min(0.0, width * (1 - next)), 0.0),
            y.coerceIn(min(0.0, height * (1 - next)), 0.0),
        )
    }
}
