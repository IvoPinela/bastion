package dev.bastion.app.ui.design

import dev.bastion.app.ui.FloatCard
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.bastion.app.domain.design.ItemGroup
import dev.bastion.app.domain.design.ItemKind
import dev.bastion.app.domain.design.ItemStatus
import dev.bastion.app.domain.design.PlanItem
import dev.bastion.app.usecase.design.Design
import dev.bastion.feature.design.R
import java.time.LocalDate

/** What is recorded in each room and for the whole house. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RecordsTab(
    model: DesignViewModel,
    design: Design,
    onEnter: (String) -> Unit,
    onEdit: (Editing) -> Unit,
) {
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(design.plan.rooms, key = { "room-${it.id}" }) { room ->
            Section(room.name) {
                val items = design.plan.inRoom(room.id!!)
                if (items.isEmpty()) Text(stringResource(R.string.design_records_room_empty))
                items.forEach { RecordRow(model, it, onEdit) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        onEdit(Editing.Record(null, room.id, ItemGroup.EQUIPMENT))
                    }) { Text(stringResource(R.string.design_record_add)) }
                    TextButton(onClick = { onEnter(room.id!!) }) {
                        Text(stringResource(R.string.design_room_inside))
                    }
                    TextButton(onClick = { onEdit(Editing.Room(room, room.rect)) }) {
                        Text(stringResource(R.string.design_room_edit))
                    }
                }
            }
        }
        items(ItemGroup.entries, key = { "group-${it.name}" }) { group ->
            Section(stringResource(groupName(group))) {
                val items = design.plan.ofHouse(group)
                if (items.isEmpty()) Text(stringResource(R.string.design_records_house_empty))
                items.forEach { RecordRow(model, it, onEdit) }
                TextButton(onClick = { onEdit(Editing.Record(null, null, group)) }) {
                    Text(stringResource(R.string.design_record_add))
                }
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    FloatCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun RecordRow(model: DesignViewModel, item: PlanItem, onEdit: (Editing) -> Unit) {
    val name = stringResource(itemName(item.kind))
    val facts = mutableListOf(item.detail)
    if (item.status != ItemStatus.NOT_SET) facts += stringResource(statusName(item.status))
    if (item.year != 0) {
        facts += item.year.toString()
        val age = LocalDate.now().year - item.year
        if (item.kind == ItemKind.PAINT && age >= 0) {
            facts += pluralStringResource(R.plurals.design_years, age, age)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(name)
            Text(
                facts.filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { "-" },
                style = MaterialTheme.typography.bodySmall,
            )
        }
        IconButton(onClick = { onEdit(Editing.Record(item, item.roomId, item.kind.group)) }) {
            Icon(Icons.Filled.Edit, stringResource(R.string.design_edit_named, name))
        }
        IconButton(onClick = { model.deleteItem(item, name) }) {
            Icon(Icons.Filled.Delete, stringResource(R.string.design_delete_named, name))
        }
    }
}
