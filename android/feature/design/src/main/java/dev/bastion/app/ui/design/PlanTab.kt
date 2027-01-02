package dev.bastion.app.ui.design

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.animation.core.animate
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.bastion.app.domain.design.DEFAULT_ASPECT
import dev.bastion.app.domain.design.Handle
import dev.bastion.app.domain.design.ItemGroup
import dev.bastion.app.domain.design.PlanDevice
import dev.bastion.app.domain.design.PlanRect
import dev.bastion.app.domain.design.PlanRoom
import dev.bastion.app.domain.design.Pt
import dev.bastion.app.domain.design.Viewport
import dev.bastion.app.domain.design.devicesByRoom
import dev.bastion.app.domain.design.dragRoom
import dev.bastion.app.domain.design.ease
import dev.bastion.app.domain.design.floorAt
import dev.bastion.app.domain.design.frameSize
import dev.bastion.app.domain.design.handleAt
import dev.bastion.app.domain.design.rectFromTaps
import dev.bastion.app.domain.design.roomAt
import dev.bastion.app.domain.design.scene
import dev.bastion.app.domain.design.solidsOf
import dev.bastion.app.domain.design.wrapAngle
import dev.bastion.app.usecase.design.Design
import dev.bastion.feature.design.R
import kotlin.math.PI
import kotlin.math.roundToInt

internal const val TURN_STEP = PI / 8
private const val MAX_SPIN = 7.0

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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlanTab(
    model: DesignViewModel,
    state: DesignState,
    design: Design,
    onEnter: (String) -> Unit,
    onEdit: (Editing) -> Unit,
) {
    var threeD by rememberSaveable { mutableStateOf(false) }
    var marking by rememberSaveable { mutableStateOf(false) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var yaw by rememberSaveable { mutableStateOf(0.0) }
    val scope = rememberCoroutineScope()
    var spin by remember { mutableStateOf<Job?>(null) }
    var moving by remember { mutableStateOf(false) }
    var first by remember { mutableStateOf<Pt?>(null) }
    val turning = remember { Animatable(if (threeD) 1f else 0f) }
    val rooms = design.plan.rooms
    val selected = rooms.firstOrNull { it.id == selectedId }

    LaunchedEffect(rooms.isEmpty()) { if (rooms.isEmpty()) threeD = false }
    LaunchedEffect(threeD) {
        val target = if (threeD) 1f else 0f
        if (turning.value != target) turning.animateTo(target, tween(1200, easing = LinearEasing))
    }
    val t = if (turning.value == 0f || turning.value == 1f) turning.value
    else ease(turning.value.toDouble()).toFloat()

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) model.importPlan(it)
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val controlsHeight = maxHeight * 0.4f
        // A phone on its side is short: the buttons go beside the house, not under it.
        val sideways = maxWidth > maxHeight
        val house: @Composable (Modifier) -> Unit = { place ->
            BoxWithConstraints(
                place.padding(8.dp),
                contentAlignment = Alignment.Center,
            ) {
                val picture = state.picture
                val aspect = picture?.let {
                    it.bitmap.width.toDouble() / it.bitmap.height
                } ?: DEFAULT_ASPECT
                if (rooms.isEmpty() && picture == null) {
                    Text(stringResource(
                        if (state.pictureLoading) R.string.design_plan_loading
                        else R.string.design_plan_empty))
                } else {
                    val (width, height) =
                        frameSize(aspect, maxWidth.value.toDouble(), maxHeight.value.toDouble())
                    PlanFrame(
                        design = design,
                        picture = picture,
                        width = width,
                        height = height,
                        t = t,
                        threeD = threeD,
                        yaw = yaw,
                        marking = marking,
                        first = first,
                        selectedId = selectedId,
                        moving = moving,
                        onTurn = { spin?.cancel(); moving = true; yaw = wrapAngle(yaw + it) },
                        onRelease = { speed ->
                            // A flick keeps turning and slows down by itself.
                            spin = scope.launch {
                                var last = 0f
                                AnimationState(0f, speed.toFloat()).animateDecay(
                                    exponentialDecay(frictionMultiplier = 1.6f),
                                ) {
                                    yaw = wrapAngle(yaw + (value - last))
                                    last = value
                                }
                                moving = false
                            }
                        },
                        onSelect = { selectedId = it },
                        onMove = { room, rect -> model.saveRoom(room.at(rect)) },
                        onEnter = onEnter,
                        onMark = { point ->
                            val start = first
                            if (start == null) {
                                first = point
                            } else {
                                first = null
                                val rect = rectFromTaps(
                                    start, point, width.toDouble(), height.toDouble())
                                // Too close: the person taps the corners again.
                                if (rect != null) {
                                    marking = false
                                    onEdit(Editing.Room(null, rect))
                                }
                            }
                        },
                    )
                }
            }
        }
        val controls: @Composable (Modifier) -> Unit = { place ->
            Column(
                place.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (threeD) {
                    TurnButtons {
                        // The buttons turn the house smoothly, the short way round.
                        spin?.cancel()
                        val start = yaw
                        val change = it ?: wrapAngle(-start)
                        moving = true
                        spin = scope.launch {
                            animate(0f, change.toFloat(), animationSpec = tween(450)) { v, _ ->
                                yaw = wrapAngle(start + v)
                            }
                            moving = false
                        }
                    }
                }
                Text(
                    stringResource(
                        when {
                            threeD -> R.string.design_hint_3d
                            marking && first != null -> R.string.design_hint_second
                            marking -> R.string.design_hint_first
                            rooms.isEmpty() -> R.string.design_hint_no_rooms
                            selected != null -> R.string.design_hint_drag
                            else -> R.string.design_hint_select
                        }
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
                if (state.pictureProblem != 0) Text(stringResource(state.pictureProblem))
                if (selected != null && !threeD) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { onEnter(selected.id!!) }) {
                            Text(stringResource(R.string.design_room_inside))
                        }
                        FilledTonalButton(
                            onClick = { onEdit(Editing.Room(selected, selected.rect)) },
                        ) { Text(stringResource(R.string.design_room_edit)) }
                        TextButton(onClick = { onEdit(Editing.Record(null, selected.id, ItemGroup.EQUIPMENT)) }) {
                            Text(stringResource(R.string.design_record_add))
                        }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            threeD = !threeD
                            marking = false
                            first = null
                        },
                        enabled = rooms.isNotEmpty(),
                    ) {
                        Text(stringResource(
                            if (threeD) R.string.design_show_flat else R.string.design_show_3d))
                    }
                    if (!threeD) {
                        OutlinedButton(onClick = {
                            marking = !marking
                            first = null
                            selectedId = null
                        }) {
                            Text(stringResource(
                                if (marking) R.string.design_mark_cancel else R.string.design_mark))
                        }
                        OutlinedButton(onClick = {
                            onEdit(Editing.Room(null, PlanRect(0.3, 0.3, 0.4, 0.4)))
                        }) { Text(stringResource(R.string.design_room_add)) }
                    }
                    OutlinedButton(
                        onClick = { picker.launch(arrayOf("image/*", "application/pdf")) },
                        enabled = !state.busy,
                    ) { Text(stringResource(R.string.design_plan_import)) }
                    val documentId = state.picture?.documentId
                    if (documentId != null) {
                        OutlinedButton(
                            onClick = { model.suggestRooms(documentId) },
                            enabled = state.ai == null,
                        ) { Text(stringResource(R.string.design_ai_rooms)) }
                    }
                }
                // The rooms by name, to choose one without aiming at the drawing.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rooms.forEach { room ->
                        FilterChip(
                            selected = room.id == selectedId,
                            onClick = {
                                selectedId = if (room.id == selectedId) null else room.id
                            },
                            label = { Text(room.name) },
                        )
                    }
                }
            }
        }
        if (sideways) {
            Row(Modifier.fillMaxSize()) {
                house(Modifier.weight(1.5f).fillMaxHeight())
                controls(Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                house(Modifier.weight(1f).fillMaxWidth())
                controls(Modifier.fillMaxWidth().heightIn(max = controlsHeight))
            }
        }
    }
}

/** The drawing with its gestures. Geometry is in dp; [width] and [height] are the frame. */
@Composable
private fun PlanFrame(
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
            Modifier.fillMaxSize().clipToBounds()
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
