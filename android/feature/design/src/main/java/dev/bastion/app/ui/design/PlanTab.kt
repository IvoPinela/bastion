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
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.bastion.app.domain.design.DEFAULT_ASPECT
import dev.bastion.app.domain.design.ItemGroup
import dev.bastion.app.domain.design.PlanRect
import dev.bastion.app.domain.design.Pt
import dev.bastion.app.domain.design.ease
import dev.bastion.app.domain.design.frameSize
import dev.bastion.app.domain.design.rectFromTaps
import dev.bastion.app.domain.design.wrapAngle
import dev.bastion.app.usecase.design.Design
import dev.bastion.feature.design.R
import kotlin.math.PI

internal const val TURN_STEP = PI / 8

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
