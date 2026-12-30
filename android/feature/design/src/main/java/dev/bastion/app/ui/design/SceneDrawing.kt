package dev.bastion.app.ui.design

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bastion.app.domain.design.Part
import dev.bastion.app.domain.design.PlanRoom
import dev.bastion.app.domain.design.Pt
import dev.bastion.app.domain.design.Scene
import dev.bastion.app.domain.design.shade
import kotlin.math.abs
import kotlin.math.max

private val FLOORS =
    listOf("#FFCC80", "#A5D6A7", "#90CAF9", "#F48FB1", "#CE93D8", "#80CBC4", "#FFF59D")
private const val WALL = "#ECEFF1"
private val OUTLINE = Color(0xFF37474F)
internal val INK = Color(0xFF1F2933)

internal fun colorOf(hex: String): Color = Color(0xFF000000 or hex.substring(1).toLong(16))

private fun wallLight(part: Part) = when (part) {
    Part.NORTH -> 1.0
    Part.WEST -> 0.9
    Part.EAST -> 0.72
    else -> 0.8
}

private fun pathOf(points: List<Offset>) = Path().apply {
    moveTo(points[0].x, points[0].y)
    for (i in 1 until points.size) lineTo(points[i].x, points[i].y)
    close()
}

/**
 * Rooms and furniture. [rooms] are in the order given to the scene and [map] turns a
 * point of the scene into pixels.
 */
internal fun DrawScope.paintScene(
    drawn: Scene,
    rooms: List<PlanRoom>,
    t: Float,
    floorOpacity: Float,
    map: (Pt) -> Offset,
) {
    if (t > 0) { // soft shadow under the house, in two steps
        for ((reach, strength) in listOf(1.0 to 0.18f, 0.5 to 0.16f)) {
            for (face in drawn.faces) {
                if (face.part != Part.FLOOR) continue
                val moved = face.points.map {
                    map(Pt(it.x + 14 * t * reach, it.y + 22 * t * reach))
                }
                drawPath(pathOf(moved), Color.Black.copy(alpha = strength * t))
            }
        }
    }
    val edge = OUTLINE.copy(alpha = 0.55f)
    for (face in drawn.faces) {
        val points = face.points.map(map)
        val path = pathOf(points)
        if (face.part == Part.SHADOW) {
            drawPath(path, Color.Black.copy(alpha = 0.22f))
            continue
        }
        if (face.part == Part.SOLID) {
            drawPath(path, colorOf(face.color))
            if (t == 1f) { // outlines only when still, to keep the turn smooth
                drawPath(path, Color.Black.copy(alpha = 0.35f), style = Stroke(0.7.dp.toPx()))
            }
            continue
        }
        val room = rooms[face.room]
        if (face.part == Part.FLOOR) {
            val base = room.floorColor.ifEmpty { FLOORS[face.room % FLOORS.size] }
            val colors = if (t > 0) { // darker far from the eye
                listOf(shade(base, 1 - 0.22 * t), shade(base, 1 + 0.2 * t))
            } else listOf(base, base)
            val top = if (t == 0f) points[0] else points.minBy { it.y }
            val bottom = if (t == 0f) points[2] else points.maxBy { it.y }
            drawPath(path, Brush.linearGradient(
                colors.map { colorOf(it).copy(alpha = floorOpacity) }, top, bottom))
        } else {
            val base = shade(room.wallColor.ifEmpty { WALL }, wallLight(face.part))
            drawPath(path, Brush.linearGradient(
                listOf(colorOf(shade(base, 0.74)), colorOf(shade(base, 1.06))),
                (points[0] + points[1]) / 2f, (points[3] + points[2]) / 2f))
        }
        drawPath(path, edge, style = Stroke(1.dp.toPx()))
        if (face.part != Part.FLOOR) { // the light top edge of the wall
            drawLine(Color.White, points[3], points[2], 3.dp.toPx())
        }
    }
}

/** Names on white tags, kept inside the frame and off the other tags. */
internal class Tags(private val scope: DrawScope, private val measurer: TextMeasurer) {
    private class Taken(val x: Float, val y: Float, val wide: Float)

    private val taken = mutableListOf<Taken>()

    /** Returns where the tag ended up. */
    fun draw(at: Offset, text: String, dot: Color? = null, bold: Boolean = false): Offset =
        with(scope) {
            val extra = 14.dp.toPx() + if (dot != null) 11.dp.toPx() else 0f
            val style = TextStyle(
                color = INK,
                fontSize = if (bold) 13.sp else 11.sp,
                fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
            )
            val layout = measurer.measure(
                text, style, overflow = TextOverflow.Ellipsis, maxLines = 1,
                constraints = Constraints(
                    maxWidth = max(size.width - extra - 4.dp.toPx(), 1f).toInt()),
            )
            val wide = layout.size.width + extra
            val tall = max(20.dp.toPx(), layout.size.height + 4.dp.toPx())
            val x = at.x.coerceIn(wide / 2, max(wide / 2, size.width - wide / 2))
            val low = tall / 2
            val high = max(low, size.height - tall / 2)
            val first = at.y.coerceIn(low, high)
            fun clear(y: Float) = taken.all {
                abs(y - it.y) >= tall || abs(x - it.x) >= (wide + it.wide) / 2
            }
            val y = listOf(0, 1, -1, 2, -2, 3, -3).map { first + it * tall }
                .firstOrNull { it in low..high && clear(it) } ?: first
            taken += Taken(x, y, wide)
            val corner = Offset(x - wide / 2, y - tall / 2)
            val box = Size(wide, tall)
            val radius = CornerRadius(tall / 2)
            drawRoundRect(Color.White.copy(alpha = 0.95f), corner, box, radius)
            drawRoundRect(
                INK.copy(alpha = 0.45f), corner, box, radius, style = Stroke(1.dp.toPx()))
            if (dot != null) {
                drawCircle(dot, 4.dp.toPx(), Offset(corner.x + 10.dp.toPx(), y))
            }
            val shift = if (dot != null) 5.5.dp.toPx() else 0f
            drawText(layout, topLeft = Offset(
                x + shift - layout.size.width / 2, y - layout.size.height / 2))
            Offset(x, y)
        }
}
