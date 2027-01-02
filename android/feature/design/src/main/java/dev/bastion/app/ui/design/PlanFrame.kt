package dev.bastion.app.ui.design

import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.bastion.app.domain.design.Handle
import dev.bastion.app.domain.design.PlanDevice
import dev.bastion.app.domain.design.PlanRect
import dev.bastion.app.domain.design.PlanRoom
import dev.bastion.app.domain.design.Pt
import dev.bastion.app.domain.design.Viewport
import dev.bastion.app.domain.design.devicesByRoom
import dev.bastion.app.domain.design.dragRoom
import dev.bastion.app.domain.design.floorAt
import dev.bastion.app.domain.design.handleAt
import dev.bastion.app.domain.design.roomAt
import dev.bastion.app.domain.design.scene
import dev.bastion.app.domain.design.solidsOf
import dev.bastion.app.usecase.design.Design
import dev.bastion.feature.design.R
import kotlin.math.roundToInt

private const val MAX_SPIN = 7.0

/** Finds the drawing in screen tests. */
internal const val PLAN_TAG = "floor-plan"

/** Radians turned by each dp dragged. */
internal const val DRAG_TURN = 0.012

private const val MAX_CHIPS = 3
private val DEVICE = Color(0xFF00796B)
private val DEVICE_ALERT = Color(0xFFC62828)
private val EQUIPMENT = Color(0xFFEF6C00)

private fun solidsByRoom(design: Design, rooms: List<PlanRoom>, aspect: Double) =
    rooms.withIndex().associate { (index, room) ->
        index to design.pieces.filter { it.roomId == room.id }.withIndex()
            .flatMap { (n, piece) ->
                solidsOf(piece, room.rect, aspect, room.widthCm).map { it.copy(tag = n) }
            }
    }.filterValues { it.isNotEmpty() }

/** The drawing with its gestures. Geometry is in dp; [width] and [height] are the frame. */
@Composable
internal fun PlanFrame(
    design: Design,
    picture: Picture?,
    width: Int,
    height: Int,
    t: Float,
    threeD: Boolean,
    yaw: Double,
    marking: Boolean,
    first: Pt?,
    selectedId: String?,
    moving: Boolean,
    onTurn: (Double) -> Unit,
    /** The finger left while turning, at this many radians a second. */
    onRelease: (Double) -> Unit,
    onSelect: (String?) -> Unit,
    onMove: (PlanRoom, PlanRect) -> Unit,
    onEnter: (String) -> Unit,
    onMark: (Pt) -> Unit,
) {
    val density = LocalDensity.current.density
    val measurer = rememberTextMeasurer()
    var viewport by remember(width, height) { mutableStateOf(Viewport()) }
    var dragged by remember { mutableStateOf<Pair<String, PlanRect>?>(null) }
    val rooms = design.plan.rooms.map { room ->
        dragged?.takeIf { it.first == room.id }?.let { room.at(it.second) } ?: room
    }
    val aspect = width.toDouble() / height
    val solids = remember(design.pieces, rooms) { solidsByRoom(design, rooms, aspect) }
    val drawn = remember(rooms, solids, width, height, t, yaw) {
        scene(rooms.map { it.rect }, width.toDouble(), height.toDouble(), t.toDouble(), solids,
            yaw = yaw, steady = true)
    }
    val devices = remember(design) {
        devicesByRoom(design.plan.rooms, design.houseRooms, design.devices)
    }
    val equipment = design.plan.items.filter { it.roomId != null }
        .groupBy { it.roomId!! }
        .mapValues { (_, items) ->
            items.map { stringResource(itemName(it.kind)).substringBefore(" (") }
        }

    // The gesture runs longer than a composition: it reads the latest values.
    val latestTap by rememberUpdatedState { content: Pt ->
        val x = content.x / width
        val y = content.y / height
        when {
            threeD -> if (t == 1f) {
                floorAt(drawn, content.x, content.y)?.let { rooms[it].id }?.let(onEnter)
            }
            t != 0f -> Unit
            marking -> onMark(content)
            else -> onSelect(roomAt(rooms.map { it.rect }, x, y)?.let { rooms[it].id })
        }
    }
    val latestGrab by rememberUpdatedState { content: Pt, zoom: Double ->
        val room = design.plan.rooms.firstOrNull { it.id == selectedId }
        if (room == null || threeD || marking || t != 0f) null
        else handleAt(room.rect, content.x, content.y, width.toDouble(), height.toDouble(),
            24.0 / zoom)?.let { room to it }
    }
    val latestThreeD by rememberUpdatedState(threeD)
    val latestTurn by rememberUpdatedState(onTurn)
    val latestRelease by rememberUpdatedState(onRelease)
    val latestTurnable by rememberUpdatedState(threeD && t == 1f)
    val latestMove by rememberUpdatedState(onMove)

    val description = stringResource(R.string.design_plan_description, rooms.size)
    Box(Modifier.size(width.dp, height.dp)) {
        Canvas(
            Modifier.fillMaxSize().clipToBounds().testTag(PLAN_TAG)
                .semantics { contentDescription = description }
                .pointerInput(width, height) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val start = Pt(down.position.x / density.toDouble(),
                            down.position.y / density.toDouble())
                        var held: Pair<PlanRoom, Handle>? =
                            latestGrab(viewport.toContent(start.x, start.y), viewport.zoom)
                        var total = Offset.Zero
                        var moved = false
                        var pinched = false
                        var turned = false
                        val speed = VelocityTracker()
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break
                            if (pressed.size > 1) {
                                pinched = true
                                held = null
                                dragged = null
                                val centre = event.calculateCentroid()
                                val pan = event.calculatePan()
                                viewport = viewport.transformed(
                                    centre.x / density.toDouble(), centre.y / density.toDouble(),
                                    pan.x / density.toDouble(), pan.y / density.toDouble(),
                                    event.calculateZoom().toDouble(),
                                    width.toDouble(), height.toDouble())
                            } else if (!pinched) {
                                val delta = pressed[0].positionChange()
                                total += delta
                                if (!moved && total.getDistance() > viewConfiguration.touchSlop) {
                                    moved = true
                                }
                                val grip = held
                                if (moved && grip != null) {
                                    val (room, handle) = grip
                                    dragged = room.id!! to dragRoom(
                                        room.rect, handle,
                                        total.x / density / viewport.zoom / width,
                                        total.y / density / viewport.zoom / height)
                                } else if (moved && latestThreeD) {
                                    if (latestTurnable) {
                                        turned = true
                                        speed.addPosition(
                                            pressed[0].uptimeMillis, pressed[0].position)
                                        latestTurn(delta.x / density * DRAG_TURN)
                                    }
                                } else if (moved) {
                                    viewport = viewport.transformed(
                                        0.0, 0.0, delta.x / density.toDouble(),
                                        delta.y / density.toDouble(), 1.0,
                                        width.toDouble(), height.toDouble())
                                }
                            }
                            event.changes.forEach { it.consume() }
                        }
                        if (turned) {
                            val swipe = speed.calculateVelocity().x / density * DRAG_TURN
                            latestRelease(swipe.coerceIn(-MAX_SPIN, MAX_SPIN))
                        }
                        val result = dragged
                        if (!pinched && !moved) {
                            latestTap(viewport.toContent(start.x, start.y))
                        } else if (result != null) {
                            held?.let { (room, _) ->
                                if (result.second != room.rect) latestMove(room, result.second)
                            }
                        }
                        dragged = null
                    }
                },
        ) {
            fun map(p: Pt) = Offset(
                ((p.x * viewport.zoom + viewport.offsetX) * density).toFloat(),
                ((p.y * viewport.zoom + viewport.offsetY) * density).toFloat(),
            )
            drawRect(Color(0xFFE6E9EB))
            if (picture != null && t < 1f) {
                val corner = map(Pt(0.0, 0.0))
                val far = map(Pt(width.toDouble(), height.toDouble()))
                drawImage(
                    picture.bitmap,
                    dstOffset = IntOffset(corner.x.roundToInt(), corner.y.roundToInt()),
                    dstSize = IntSize((far.x - corner.x).roundToInt(), (far.y - corner.y).roundToInt()),
                    alpha = 1f - t,
                )
            }
            val floorOpacity = if (picture != null) 0.35f + 0.65f * t else 1f
            paintScene(drawn, rooms, t, floorOpacity, moving, ::map)

            val tags = Tags(this, measurer)
            drawn.labels.forEach { label ->
                val room = rooms[label.room]
                val here = devices[room.id].orEmpty().map { device: PlanDevice ->
                    device.label to if (device.alerted) DEVICE_ALERT else DEVICE
                } + equipment[room.id].orEmpty().map { it to EQUIPMENT }
                val count = design.plan.items.count { it.roomId == room.id }
                val name = if (count > 0) "${room.name} ($count)" else room.name
                val at = map(Pt(label.x, label.y))
                if (t > 0f && label.room in solids) {
                    // Only dots beside the name: texts would cover the furniture.
                    val placed = tags.draw(at, name, bold = true)
                    val shown = here.take(MAX_CHIPS)
                    shown.forEachIndexed { i, (_, color) ->
                        drawCircle(color, 5.dp.toPx(), Offset(
                            placed.x + (16 * i - 8 * (shown.size - 1)).dp.toPx(),
                            placed.y + 16.dp.toPx()))
                    }
                } else {
                    val shown = here.take(MAX_CHIPS)
                    val top = at.y - (10 * shown.size).dp.toPx()
                    val placed = tags.draw(Offset(at.x, top), name, bold = true)
                    shown.forEachIndexed { i, (text, color) ->
                        val more = if (i + 1 == MAX_CHIPS && here.size > MAX_CHIPS)
                            " +${here.size - MAX_CHIPS}" else ""
                        tags.draw(
                            Offset(placed.x, placed.y + (20 * (i + 1)).dp.toPx()),
                            text.take(18) + more, dot = color)
                    }
                }
            }
            val selected = rooms.firstOrNull { it.id == selectedId }
            if (selected != null && t == 0f && !marking) {
                val r = selected.rect
                val a = map(Pt(r.x * width, r.y * height))
                val b = map(Pt((r.x + r.w) * width, (r.y + r.h) * height))
                val accent = Color(0xFF00695C)
                drawRect(accent, a, Size(b.x - a.x, b.y - a.y),
                    style = Stroke(3.dp.toPx()))
                listOf(a, b, Offset(a.x, b.y), Offset(b.x, a.y)).forEach {
                    drawCircle(Color.White, 9.dp.toPx(), it)
                    drawCircle(accent, 7.dp.toPx(), it)
                }
            }
            if (first != null && marking) {
                drawCircle(Color(0xFFD32F2F), 8.dp.toPx(), map(first))
            }
        }
        if (viewport.zoom > 1.0) {
            FilledTonalButton(
                onClick = { viewport = Viewport() },
                modifier = Modifier.align(Alignment.TopEnd),
            ) { Text(stringResource(R.string.design_zoom_reset)) }
        }
    }
}
