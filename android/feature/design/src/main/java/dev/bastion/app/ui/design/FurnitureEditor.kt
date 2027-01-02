package dev.bastion.app.ui.design

import dev.bastion.app.ui.FloatCard
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bastion.app.domain.design.DEFAULT_ASPECT
import dev.bastion.app.domain.design.FurnitureKind
import dev.bastion.app.domain.design.MAX_ROOM_WIDTH
import dev.bastion.app.domain.design.MAX_SIDE
import dev.bastion.app.domain.design.MAX_TALL
import dev.bastion.app.domain.design.MIN_ROOM_WIDTH
import dev.bastion.app.domain.design.MIN_SIDE
import dev.bastion.app.domain.design.Piece
import dev.bastion.app.domain.design.PlanRoom
import dev.bastion.app.domain.design.Pt
import dev.bastion.app.domain.design.RoomSize
import dev.bastion.app.domain.design.ease
import dev.bastion.app.domain.design.footprint
import dev.bastion.app.domain.design.frameSize
import dev.bastion.app.domain.design.isColor
import dev.bastion.app.domain.design.newPiece
import dev.bastion.app.domain.design.pieceAt
import dev.bastion.app.domain.design.placed
import dev.bastion.app.domain.design.roomScene
import dev.bastion.app.domain.design.roomSize
import dev.bastion.app.domain.design.solidAt
import dev.bastion.app.domain.design.wrapAngle
import dev.bastion.app.usecase.design.Design
import dev.bastion.feature.design.R
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

/** Centimetres moved by one tap on an arrow. */
private const val NUDGE = 10
private val SELECTED = Color(0xFF00695C)

/** Nothing is rebuilt from the photos: the person adds the pieces seen in them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FurnitureEditor(
    model: DesignViewModel,
    state: DesignState,
    design: Design,
    room: PlanRoom,
) {
    val roomId = room.id ?: return
    val aspect = state.picture?.let { it.bitmap.width.toDouble() / it.bitmap.height }
        ?: DEFAULT_ASPECT
    val size = roomSize(room.rect, aspect, room.widthCm)
    val saved = design.pieces.filter { it.roomId == roomId }
    var selectedId by rememberSaveable(roomId) { mutableStateOf<String?>(null) }
    val selected = saved.firstOrNull { it.id == selectedId }
    // The piece being dragged or resized, before it is saved.
    var draft by remember(selected) { mutableStateOf(selected) }
    val pieces = saved.map { piece -> draft?.takeIf { it.id == piece.id } ?: piece }

    fun save(piece: Piece) = model.savePiece(piece, size) { selectedId = it.id }
    fun change(transform: (Piece) -> Piece) {
        selected?.let { save(transform(it)) }
    }

    FloatCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.design_furniture),
                style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.design_furniture_intro),
                style = MaterialTheme.typography.bodySmall)
            RoomModel(room, pieces, size) { selectedId = it }
            Choice(
                label = stringResource(R.string.design_furniture_add),
                options = FurnitureKind.entries,
                name = { stringResource(kindName(it)) },
                onPick = { save(newPiece(it, roomId)) },
            )
            if (saved.isEmpty()) {
                Text(stringResource(R.string.design_furniture_empty))
                return@Column
            }
            val counted = mutableMapOf<FurnitureKind, Int>()
            val names = saved.map { piece ->
                val number = (counted[piece.kind] ?: 0) + 1
                counted[piece.kind] = number
                val name = stringResource(kindName(piece.kind))
                piece.id to if (number > 1) "$name $number" else name
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                names.forEach { (id, name) ->
                    FilterChip(
                        selected = id == selectedId,
                        onClick = { selectedId = id },
                        label = { Text(name) },
                    )
                }
            }
            Text(stringResource(R.string.design_map_hint),
                style = MaterialTheme.typography.bodySmall)
            TopView(
                pieces = pieces,
                size = size,
                selectedId = selectedId,
                onSelect = { selectedId = it },
                onDrag = { draft = it },
                onSave = ::save,
            )
            val piece = draft ?: return@Column
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                fun move(dx: Int, dy: Int) = change {
                    it.copy(
                        x = (it.x + dx * NUDGE / size.width).coerceIn(0.0, 1.0),
                        y = (it.y + dy * NUDGE / size.depth).coerceIn(0.0, 1.0),
                    )
                }
                IconButton(onClick = { move(-1, 0) }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack,
                        stringResource(R.string.design_move_left))
                }
                IconButton(onClick = { move(0, -1) }) {
                    Icon(Icons.Filled.ArrowUpward, stringResource(R.string.design_move_up))
                }
                IconButton(onClick = { move(0, 1) }) {
                    Icon(Icons.Filled.ArrowDownward, stringResource(R.string.design_move_down))
                }
                IconButton(onClick = { move(1, 0) }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowForward,
                        stringResource(R.string.design_move_right))
                }
            }
            val name = stringResource(kindName(piece.kind))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { change { it.copy(rotation = (it.rotation + 90) % 360) } }) {
                    Text(stringResource(R.string.design_rotate))
                }
                OutlinedButton(onClick = {
                    change {
                        it.copy(id = null, x = min(it.x + 0.1, 1.0), y = min(it.y + 0.1, 1.0))
                    }
                }) { Text(stringResource(R.string.design_duplicate)) }
                OutlinedButton(onClick = {
                    selected?.let { model.deletePiece(it, name) }
                    selectedId = null
                }) { Text(stringResource(R.string.design_piece_remove)) }
            }
            SizeSlider(R.string.design_width, piece.width, MIN_SIDE, MAX_SIDE,
                onChange = { draft = piece.copy(width = it) }, onDone = { draft?.let(::save) })
            SizeSlider(R.string.design_depth, piece.depth, MIN_SIDE, MAX_SIDE,
                onChange = { draft = piece.copy(depth = it) }, onDone = { draft?.let(::save) })
            SizeSlider(R.string.design_height, piece.height, 1, MAX_TALL,
                onChange = { draft = piece.copy(height = it) }, onDone = { draft?.let(::save) })
            Text(stringResource(R.string.design_colour))
            Swatches(piece.color) { color -> change { it.copy(color = color) } }
            var code by remember(piece.id, piece.color) { mutableStateOf(piece.color) }
            val valid = isColor(code.trim())
            fun apply() {
                if (valid) change { it.copy(color = code.trim().uppercase()) }
            }
            OutlinedTextField(
                value = code,
                onValueChange = { code = it.take(7) },
                label = { Text(stringResource(R.string.design_colour_code)) },
                isError = !valid,
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { apply() }),
                trailingIcon = {
                    TextButton(onClick = ::apply, enabled = valid) {
                        Text(stringResource(R.string.design_apply))
                    }
                },
            )
        }
    }
    RoomStyle(model, room, size)
}

@Composable
private fun SizeSlider(
    label: Int,
    value: Int,
    low: Int,
    high: Int,
    onChange: (Int) -> Unit,
    onDone: () -> Unit,
) {
    val name = stringResource(label)
    Column {
        Text(stringResource(R.string.design_centimetres, name, value))
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.roundToInt()) },
            onValueChangeFinished = onDone,
            valueRange = low.toFloat()..high.toFloat(),
            modifier = Modifier.semantics { contentDescription = name },
        )
    }
}

/** The room alone in 3D. It rises on entering, turns with a drag; a tap picks a piece. */
@Composable
private fun RoomModel(
    room: PlanRoom,
    pieces: List<Piece>,
    size: RoomSize,
    onPick: (String?) -> Unit,
) {
    var yaw by rememberSaveable(room.id) { mutableStateOf(0.0) }
    val rising = remember(room.id) { Animatable(0f) }
    LaunchedEffect(room.id) { rising.animateTo(1f, tween(800, easing = LinearEasing)) }
    val t = ease(rising.value.toDouble())
    val density = LocalDensity.current.density
    val description = stringResource(R.string.design_model_description, room.name)

    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val (width, height) =
            frameSize(size.width / size.depth, maxWidth.value.toDouble(), 360.0)
        val drawn = remember(room.widthCm, pieces, width, height, t, yaw) {
            roomScene(room.widthCm, pieces, width.toDouble(), height.toDouble(), t, yaw)
        }
        val latestTap by rememberUpdatedState { x: Double, y: Double ->
            solidAt(drawn, x, y)?.let { onPick(pieces.getOrNull(it)?.id) }
        }
        Canvas(
            Modifier.size(width.dp, height.dp)
                .semantics { contentDescription = description }
                .pointerInput(Unit) {
                    detectTapGestures {
                        latestTap(it.x / density.toDouble(), it.y / density.toDouble())
                    }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures { change, amount ->
                        change.consume()
                        yaw = wrapAngle(yaw + amount / density * DRAG_TURN)
                    }
                },
        ) {
            paintScene(drawn, listOf(room), t.toFloat(), 1f) {
                Offset((it.x * density).toFloat(), (it.y * density).toFloat())
            }
        }
    }
    TurnButtons { yaw = if (it == null) 0.0 else wrapAngle(yaw + it) }
    Text(stringResource(R.string.design_model_hint), style = MaterialTheme.typography.bodySmall)
}

/**
 * The room seen from above. A tap chooses a piece; on empty floor or a rug it moves the
 * chosen one there, and the chosen one can also be dragged.
 */
@Composable
private fun TopView(
    pieces: List<Piece>,
    size: RoomSize,
    selectedId: String?,
    onSelect: (String?) -> Unit,
    onDrag: (Piece) -> Unit,
    onSave: (Piece) -> Unit,
) {
    val measurer = rememberTextMeasurer()
    val labels = pieces.associate { it.id to stringResource(kindName(it.kind)) }
    val latestPieces by rememberUpdatedState(pieces)
    val latestSize by rememberUpdatedState(size)
    val latestSelected by rememberUpdatedState(pieces.firstOrNull { it.id == selectedId })
    val latestSelect by rememberUpdatedState(onSelect)
    val latestDrag by rememberUpdatedState(onDrag)
    val latestSave by rememberUpdatedState(onSave)
    val description = stringResource(R.string.design_map_description)

    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val (width, height) =
            frameSize(size.width / size.depth, maxWidth.value.toDouble(), 320.0)
        Canvas(
            Modifier.size(width.dp, height.dp)
                .border(2.dp, MaterialTheme.colorScheme.outline)
                .clipToBounds()
                .semantics { contentDescription = description }
                .pointerInput(Unit) {
                    fun tap(at: Offset) {
                        val x = (at.x / this.size.width).toDouble()
                        val y = (at.y / this.size.height).toDouble()
                        val found = pieceAt(latestPieces, latestSize, x, y)
                        val current = latestSelected
                        if (found != null && (current == null || (found.id != current.id &&
                                found.kind != FurnitureKind.RUG))) {
                            latestSelect(found.id)
                        } else if (current != null) {
                            latestSave(current.copy(
                                x = x.coerceIn(0.0, 1.0), y = y.coerceIn(0.0, 1.0)))
                        }
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val current = latestSelected
                        val held = current != null && pieceAt(
                            listOf(current), latestSize,
                            (down.position.x / this.size.width).toDouble(),
                            (down.position.y / this.size.height).toDouble(),
                        ) != null
                        if (current == null || !held) {
                            // Left unconsumed, so that the page can still scroll.
                            val up = waitForUpOrCancellation()
                            if (up != null) tap(up.position)
                            return@awaitEachGesture
                        }
                        down.consume()
                        var total = Offset.Zero
                        var moved: Piece? = null
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            total += change.positionChange()
                            change.consume()
                            if (moved != null ||
                                total.getDistance() > viewConfiguration.touchSlop) {
                                val next = placed(current.copy(
                                    x = (current.x + total.x / this.size.width).coerceIn(0.0, 1.0),
                                    y = (current.y + total.y / this.size.height)
                                        .coerceIn(0.0, 1.0),
                                ), latestSize)
                                moved = next
                                latestDrag(next)
                            }
                        }
                        val result = moved
                        if (result != null) latestSave(result) else tap(down.position)
                    }
                },
        ) {
            val scale = (this.size.width / size.width).toFloat()
            pieces.sortedWith(
                compareBy<Piece> { it.kind != FurnitureKind.RUG }.thenBy { it.id == selectedId },
            ).forEach { piece ->
                val f = footprint(piece, size)
                val left = f.left.toFloat() * scale
                val top = f.top.toFloat() * scale
                val w = f.w.toFloat() * scale
                val d = f.d.toFloat() * scale
                val chosen = piece.id == selectedId
                drawRect(colorOf(piece.color), Offset(left, top), Size(w, d))
                drawRect(
                    if (chosen) SELECTED else Color(0xFF37474F), Offset(left, top), Size(w, d),
                    style = Stroke(if (chosen) 4.dp.toPx() else 1.dp.toPx()),
                )
                // The side that was the back when the piece was added.
                val (a, b) = when (piece.rotation) {
                    90 -> Pt(1.0, 0.0) to Pt(1.0, 1.0)
                    180 -> Pt(0.0, 1.0) to Pt(1.0, 1.0)
                    270 -> Pt(0.0, 0.0) to Pt(0.0, 1.0)
                    else -> Pt(0.0, 0.0) to Pt(1.0, 0.0)
                }
                drawLine(
                    INK,
                    Offset(left + w * a.x.toFloat(), top + d * a.y.toFloat()),
                    Offset(left + w * b.x.toFloat(), top + d * b.y.toFloat()),
                    5.dp.toPx(),
                )
                val layout = measurer.measure(
                    labels.getValue(piece.id), TextStyle(color = INK, fontSize = 11.sp),
                    overflow = TextOverflow.Ellipsis, maxLines = 1,
                    constraints = Constraints(maxWidth = w.coerceAtLeast(24.dp.toPx()).toInt()),
                )
                val corner = Offset(
                    left + w / 2 - layout.size.width / 2, top + d / 2 - layout.size.height / 2)
                drawRect(Color.White.copy(alpha = 0.85f), corner,
                    Size(layout.size.width.toFloat(), layout.size.height.toFloat()))
                drawText(layout, topLeft = corner)
            }
        }
    }
}

/** Walls, floor and the real width of the room. */
@Composable
private fun RoomStyle(model: DesignViewModel, room: PlanRoom, size: RoomSize) {
    var metres by remember(room.id, size.width) {
        mutableStateOf(String.format(Locale.getDefault(), "%.2f", size.width / 100))
    }
    val number = metres.trim().replace(',', '.').toDoubleOrNull()?.let { (it * 100).roundToInt() }
    val valid = number != null && number in MIN_ROOM_WIDTH..MAX_ROOM_WIDTH
    fun measured() {
        if (number != null && valid && number != size.width.roundToInt()) {
            model.saveStyle(room.copy(widthCm = number))
        }
    }
    FloatCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.design_style),
                style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.design_wall_colour))
            Swatches(room.wallColor) { model.saveStyle(room.copy(wallColor = it)) }
            Text(stringResource(R.string.design_floor_colour))
            Swatches(room.floorColor) { model.saveStyle(room.copy(floorColor = it)) }
            TextButton(onClick = { model.saveStyle(room.copy(wallColor = "", floorColor = "")) }) {
                Text(stringResource(R.string.design_standard_colours))
            }
            OutlinedTextField(
                value = metres,
                onValueChange = { metres = it.take(6) },
                label = { Text(stringResource(R.string.design_room_width)) },
                isError = !valid,
                supportingText = if (valid) null else {
                    {
                        Text(stringResource(R.string.design_error_width,
                            MIN_ROOM_WIDTH / 100, MAX_ROOM_WIDTH / 100))
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { measured() }),
                trailingIcon = {
                    TextButton(onClick = ::measured, enabled = valid) {
                        Text(stringResource(R.string.design_apply))
                    }
                },
            )
        }
    }
}
