package dev.bastion.app.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.bastion.app.domain.design.FIRST_YEAR
import dev.bastion.app.domain.design.HouseRoom
import dev.bastion.app.domain.design.ItemKind
import dev.bastion.app.domain.design.ItemStatus
import dev.bastion.app.domain.design.LAST_YEAR
import dev.bastion.app.domain.design.MAX_DETAIL
import dev.bastion.app.domain.design.MAX_ROOM_NAME
import dev.bastion.app.domain.design.PlanItem
import dev.bastion.app.domain.design.PlanRect
import dev.bastion.app.domain.design.PlanRoom
import dev.bastion.app.domain.design.clampRect
import dev.bastion.feature.design.R
import kotlin.math.roundToInt

@Composable
internal fun RoomDialog(
    room: PlanRoom?,
    rect: PlanRect,
    houseRooms: List<HouseRoom>,
    onSave: (PlanRoom) -> Unit,
    onDelete: (PlanRoom) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(room?.name.orEmpty()) }
    val original = listOf(rect.x, rect.y, rect.w, rect.h)
    var sliders by remember { mutableStateOf(original.map { (it * 100).toFloat() }) }
    // Untouched sliders keep the exact values.
    val untouched = sliders.indices.all {
        sliders[it].roundToInt() == (original[it] * 100).roundToInt()
    }
    val current = if (untouched) clampRect(rect.x, rect.y, rect.w, rect.h)
    else sliders.map { it.roundToInt() / 100.0 }.let { clampRect(it[0], it[1], it[2], it[3]) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(
                if (room == null) R.string.design_room_new else R.string.design_room_edit))
        },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(MAX_ROOM_NAME) },
                    label = { Text(stringResource(R.string.design_name)) },
                    singleLine = true,
                )
                if (houseRooms.isNotEmpty()) {
                    Choice(
                        label = stringResource(R.string.design_room_pick),
                        options = houseRooms,
                        name = { it.name },
                        onPick = { name = it.name },
                    )
                }
                val side = 200
                Box(
                    Modifier.size(side.dp, (side * 3 / 4).dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Box(
                        Modifier
                            .offset((current.x * side).dp, (current.y * side * 0.75).dp)
                            .size((current.w * side).dp, (current.h * side * 0.75).dp)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
                            .border(2.dp, MaterialTheme.colorScheme.primary),
                    )
                }
                listOf(
                    R.string.design_from_left, R.string.design_from_top,
                    R.string.design_width, R.string.design_height,
                ).forEachIndexed { i, label ->
                    Text(stringResource(R.string.design_percent,
                        stringResource(label), sliders[i].roundToInt()))
                    Slider(
                        value = sliders[i],
                        onValueChange = { value ->
                            sliders = sliders.mapIndexed { j, old -> if (j == i) value else old }
                        },
                        valueRange = 0f..100f,
                    )
                }
                if (room != null) {
                    TextButton(onClick = { onDelete(room) }) {
                        Text(stringResource(R.string.design_room_delete),
                            color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = {
                    val base = room ?: PlanRoom(null, "", 0.0, 0.0, 1.0, 1.0)
                    onSave(base.copy(name = name.trim()).at(current))
                },
            ) { Text(stringResource(R.string.design_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.design_cancel)) }
        },
    )
}

@Composable
internal fun RecordDialog(open: Editing.Record, onSave: (PlanItem) -> Unit, onDismiss: () -> Unit) {
    val item = open.item
    val kinds = ItemKind.entries.filter { it.group == open.group }
    var kind by remember { mutableStateOf(item?.kind ?: kinds.first()) }
    var detail by remember { mutableStateOf(item?.detail.orEmpty()) }
    var year by remember {
        mutableStateOf(item?.year?.takeIf { it != 0 }?.toString().orEmpty())
    }
    var status by remember { mutableStateOf(item?.status ?: ItemStatus.NOT_SET) }
    val typed = year.trim()
    val number = if (typed.isEmpty()) 0 else typed.toIntOrNull()
    val valid = number != null && (typed.isEmpty() || number in FIRST_YEAR..LAST_YEAR)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(
                if (item == null) R.string.design_record_add else R.string.design_record_edit))
        },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Choice(
                    label = stringResource(itemName(kind)),
                    options = kinds,
                    name = { stringResource(itemName(it)) },
                    onPick = { kind = it },
                )
                OutlinedTextField(
                    value = detail,
                    onValueChange = { detail = it.take(MAX_DETAIL) },
                    label = { Text(stringResource(R.string.design_detail)) },
                )
                OutlinedTextField(
                    value = year,
                    onValueChange = { year = it.take(4) },
                    label = { Text(stringResource(R.string.design_year)) },
                    isError = !valid,
                    supportingText = if (valid) null else {
                        { Text(stringResource(R.string.design_error_year)) }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
                Choice(
                    label = stringResource(statusName(status)),
                    options = ItemStatus.entries,
                    name = { stringResource(statusName(it)) },
                    onPick = { status = it },
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    onSave(PlanItem(
                        item?.id, kind, if (item != null) item.roomId else open.roomId,
                        detail.trim(), number ?: 0, status))
                },
            ) { Text(stringResource(R.string.design_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.design_cancel)) }
        },
    )
}

/** What the model saw: only what stays ticked is saved. */
@Composable
internal fun SuggestionsDialog(
    title: String,
    labels: List<String>,
    onConfirm: (Set<Int>) -> Unit,
    onDismiss: () -> Unit,
) {
    var kept by remember(labels) { mutableStateOf(labels.indices.toSet()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.design_ai_check))
                labels.forEachIndexed { i, label ->
                    Row(
                        Modifier.fillMaxWidth().toggleable(
                            value = i in kept,
                            onValueChange = { kept = if (it) kept + i else kept - i },
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = i in kept, onCheckedChange = null,
                            modifier = Modifier.size(48.dp))
                        Text(label)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(kept) }, enabled = kept.isNotEmpty()) {
                Text(stringResource(R.string.design_ai_add))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.design_cancel)) }
        },
    )
}
